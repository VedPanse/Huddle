package com.kotlinfoundation.koko.data.repository

import com.kotlinfoundation.koko.data.source.nearby.NearbyFramer
import com.kotlinfoundation.koko.data.source.nearby.NearbyMessage
import com.kotlinfoundation.koko.data.source.nearby.NearbyProtocol
import com.kotlinfoundation.koko.data.source.nearby.NearbyTransport
import com.kotlinfoundation.koko.domain.model.PeerProfile
import com.kotlinfoundation.koko.domain.model.nearby.NearbyLimits
import com.kotlinfoundation.koko.domain.model.nearby.NearbyPerson
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.TimeSource

/**
 * Tracks public discovery and framed channels without granting activity admission.
 * The owning repository serializes access with its operation lock.
 *
 * Discovery and framing share the connected-endpoint identity directory.
 * One owner keeps discovery and channel state consistent.
 */
@Suppress("TooManyFunctions")
internal class NearbyPeerDirectory(
    private val transport: NearbyTransport,
    private val clock: () -> Long = discoveryClock(),
    private val outbound: NearbyOutboundScheduler? = null,
    private val publicCommandEffects: ((PublicConnectionEffects) -> Unit)? = null,
    private val frameProgress: (String) -> Unit = {},
) {
    private data class ConnectionAttempt(
        val count: Int = 0,
        val retryAt: Long,
        val pendingSince: Long? = null,
    )

    private val framer = NearbyFramer(clock)
    private val announcements = mutableMapOf<String, String>()
    private val visible = mutableSetOf<String>()
    private val connecting = mutableSetOf<String>()
    private val connected = mutableSetOf<String>()
    private val peers = linkedMapOf<String, NearbyPerson>()
    private val attempts = mutableMapOf<String, ConnectionAttempt>()
    private val publicProfiles = PublicProfileExchange(clock)
    private val nativeCommands = PublicConnectionCommands(clock)
    private val connectionIds = mutableMapOf<String, Long>()
    private var nextConnectionId = 0L

    val connectedEndpoints: List<String> get() = connected.toList()
    val people: List<NearbyPerson> get() = peers.values.toList()
    val hasPublicCommandDispatcher: Boolean get() = publicCommandEffects != null

    operator fun get(endpointId: String): NearbyPerson? = peers[endpointId]

    fun connectionId(endpointId: String): Long? = connectionIds[endpointId]

    fun connectionCurrent(
        endpointId: String,
        connectionId: Long,
    ): Boolean = connectionIds[endpointId] == connectionId

    fun publicWorkCurrent(work: PublicProfileWork): Boolean =
        connectionCurrent(work.endpointId, work.connectionId) && publicProfiles.workCurrent(work)

    fun beginPublicProfile(
        endpointId: String,
        ownProfile: PeerProfile,
    ): PublicProfileEffects =
        applyPublicEffects(
            publicProfiles.open(
                endpointId,
                requireNotNull(connectionIds[endpointId]),
                requireNotNull(announcements[endpointId]),
                ownProfile,
            ),
        )

    fun receivePublicProfile(
        endpointId: String,
        message: NearbyMessage,
        ownProfile: PeerProfile,
    ): PublicProfileEffects? = publicProfiles.receive(endpointId, message, ownProfile)?.let(::applyPublicEffects)

    fun completePublicWork(
        work: PublicProfileWork,
        error: Throwable? = null,
    ): PublicProfileEffects = applyPublicEffects(publicProfiles.complete(work, error))

    fun maintainPublicProfiles(ownProfile: PeerProfile): PublicProfileEffects = applyPublicEffects(publicProfiles.maintain(ownProfile))

    fun updatePublicProfile(ownProfile: PeerProfile): PublicProfileEffects = applyPublicEffects(publicProfiles.updateOwn(ownProfile))

    fun publicProgress(endpointId: String) = publicProfiles.progress(endpointId)

    fun publicCommandCurrent(work: PublicConnectionWork): Boolean = nativeCommands.current(work)

    /** Execute only after capturing/validating under repository ownership, then release that lock. */
    suspend fun executePublicCommand(work: PublicConnectionWork) {
        when (work.command) {
            PublicConnectionCommand.CONNECT -> transport.connect(work.endpointId, work.announcement())
            PublicConnectionCommand.APPROVE -> transport.approve(work.endpointId)
            PublicConnectionCommand.REJECT -> transport.reject(work.endpointId)
            PublicConnectionCommand.DISCONNECT -> transport.disconnect(work.endpointId)
        }
    }

    /** Late failure/success belongs only to this command's still-current native attempt. */
    fun completePublicCommand(
        work: PublicConnectionWork,
        error: Throwable? = null,
    ) {
        if (!nativeCommands.completed(work, error == null)) return
        if (error != null && (work.command == PublicConnectionCommand.CONNECT || work.command == PublicConnectionCommand.APPROVE)) {
            connecting.remove(work.endpointId)
            deferRetry(work.endpointId)
            publicCommandEffects?.invoke(nativeCommands.cleanup(work.endpointId))
            forgetUnseen(work.endpointId)
        }
    }

    /** Invalid or expired public channels close asynchronously; completed activity cleanup stays with the repository. */
    suspend fun disconnectPublic(endpointId: String) {
        val dispatch = publicCommandEffects
        if (dispatch == null) transport.disconnect(endpointId) else dispatch(nativeCommands.cleanup(endpointId))
    }

    fun announcedEndpoint(profileId: String): String? = announcements.entries.firstOrNull { it.value == profileId }?.key

    suspend fun found(
        endpointId: String,
        info: ByteArray,
        ownProfile: PeerProfile,
    ) {
        val profileId = NearbyProtocol.announcedProfileId(info)
        if (profileId == ownProfile.id) return
        require(endpointId.length in 1..MAX_ENDPOINT_LENGTH && endpointId.none { it < ' ' }) { "Invalid nearby endpoint." }
        if (!canRememberAnnouncement(endpointId, profileId)) return
        announcements[endpointId] = profileId
        visible += endpointId
        attempts.getOrPut(endpointId) {
            ConnectionAttempt(retryAt = clock() + if (ownProfile.id < profileId) 0 else FALLBACK_GRACE_MILLIS)
        }
        val needsConnection = endpointId !in connected && endpointId !in connecting
        if (needsConnection && ownProfile.id < profileId && isDue(endpointId)) {
            connect(endpointId, ownProfile)
        }
    }

    private fun canRememberAnnouncement(
        endpointId: String,
        profileId: String,
    ): Boolean {
        val known = announcements[endpointId]
        val withinCapacity = known != null || announcements.size < NearbyLimits.MAX_PEOPLE
        val bound = endpointId in connected || endpointId in connecting
        val changedIdentity = bound && known != null && known != profileId
        return withinCapacity && !changedIdentity
    }

    /** Native discovery may suppress duplicate Found callbacks after a failed public-profile connection. */
    suspend fun retryVisible(
        ownProfile: PeerProfile,
        reportError: (Throwable) -> Unit,
    ) {
        visible.toList().filterNot { it in connected || it in connecting }.forEach { endpoint ->
            val profileId = announcements[endpoint] ?: return@forEach
            runCatching { if (ownProfile.id < profileId) connect(endpoint, ownProfile) }
                .onFailure { error ->
                    if (error is CancellationException) throw error
                    reportError(error)
                }
        }
    }

    /**
     * Retries visible public-profile channels without depending on duplicate native Found events.
     * The lower profile ID normally dials first. A delayed reverse dial also handles one-sided
     * radio discovery; Nearby's native nonce tie-break resolves any overlapping handshakes.
     * The owner calls this only while discovery is enabled, under its operation lock.
     */
    suspend fun retryDiscovery(
        ownProfile: PeerProfile,
        reportError: (Throwable) -> Unit,
    ) {
        publicCommandEffects?.invoke(nativeCommands.maintain())
        connecting.toList().forEach { endpoint ->
            val since = attempts[endpoint]?.pendingSince ?: return@forEach
            if (clock() - since >= CONNECTION_DEADLINE_MILLIS) {
                connecting.remove(endpoint)
                deferRetry(endpoint)
                retryAction(reportError) { disconnectPublic(endpoint) }
                forgetUnseen(endpoint)
            }
        }
        visible.toList().filterNot { it in connected || it in connecting }.forEach { endpoint ->
            if (isDue(endpoint)) retryAction(reportError) { connect(endpoint, ownProfile) }
        }
    }

    suspend fun lost(endpointId: String) {
        visible.remove(endpointId)
        // A peer can stop advertising during a handshake. Lost is not a data-channel disconnect.
        // Let its bounded connection attempt finish rather than aborting it on a scan callback.
        if (endpointId !in connected && endpointId !in connecting) {
            announcements.remove(endpointId)
            attempts.remove(endpointId)
        }
    }

    suspend fun requested(
        endpointId: String,
        info: ByteArray,
        discovering: Boolean,
        ownProfile: PeerProfile?,
    ) {
        val announced = runCatching { NearbyProtocol.announcedProfileId(info) }.getOrNull()
        if (!canApproveRequest(endpointId, announced, discovering, ownProfile)) {
            val dispatch = publicCommandEffects
            if (dispatch == null) transport.reject(endpointId) else dispatch(nativeCommands.cleanup(endpointId, reject = true))
            return
        }
        if (!nativeCommands.available(endpointId)) return
        announcements[endpointId] = requireNotNull(announced)
        if (endpointId !in connected) {
            connecting += endpointId
            val previous = attempts[endpointId]
            attempts[endpointId] = ConnectionAttempt(previous?.count ?: 1, clock(), previous?.pendingSince ?: clock())
        }
        val dispatch = publicCommandEffects
        if (dispatch == null) {
            approveImmediately(endpointId)
        } else {
            dispatch(nativeCommands.approve(endpointId))
        }
    }

    private fun canApproveRequest(
        endpointId: String,
        announced: String?,
        discovering: Boolean,
        ownProfile: PeerProfile?,
    ): Boolean {
        val invalidSession = (!discovering && endpointId !in connected) || ownProfile == null
        val changedIdentity =
            (endpointId in connected || endpointId in connecting) && announcements[endpointId]?.let { it != announced } == true
        val invalidIdentity = announced == null || announced == ownProfile?.id || changedIdentity
        val newPeerAtCapacity = announcements.size >= NearbyLimits.MAX_PEOPLE && endpointId !in announcements
        val invalidEndpoint = endpointId.length !in 1..MAX_ENDPOINT_LENGTH || endpointId.any { it < ' ' } || newPeerAtCapacity
        return !invalidSession && !invalidIdentity && !invalidEndpoint
    }

    // Approval can fail before a native result arrives. Never strand this endpoint as pending.
    @Suppress("TooGenericExceptionCaught")
    private suspend fun approveImmediately(endpointId: String) {
        try {
            transport.approve(endpointId)
        } catch (error: Exception) {
            connecting.remove(endpointId)
            deferRetry(endpointId)
            forgetUnseen(endpointId)
            throw error
        }
    }

    suspend fun connect(
        endpointId: String,
        ownProfile: PeerProfile,
    ) {
        if (endpointId in connected || endpointId in connecting || !nativeCommands.available(endpointId)) return
        connecting += endpointId
        attempts[endpointId] = ConnectionAttempt((attempts[endpointId]?.count ?: 0) + 1, clock(), clock())
        publicCommandEffects?.let { dispatch ->
            dispatch(nativeCommands.connect(endpointId, NearbyProtocol.announcement(ownProfile.id)))
            return
        }
        // Some native APIs await socket/crypto setup; production dispatch never owns the repository lock.
        @Suppress("TooGenericExceptionCaught")
        try {
            transport.connect(endpointId, NearbyProtocol.announcement(ownProfile.id))
        } catch (error: Exception) {
            connecting.remove(endpointId)
            deferRetry(endpointId)
            throw error
        }
    }

    fun connected(endpointId: String): Boolean {
        if (nativeCommands.closing(endpointId)) return false
        require(endpointId in announcements) { "A nearby connection has no supported announcement." }
        require(connected.size < NearbyLimits.MAX_PEOPLE || endpointId in connected) { "Too many nearby connections." }
        connecting.remove(endpointId)
        publicCommandEffects?.invoke(nativeCommands.forget(endpointId))
        if (endpointId !in connected) {
            val id = ++nextConnectionId
            connectionIds[endpointId] = id
            outbound?.connected(endpointId, id, NearbyFramer.PREFERRED_CHUNK_BYTES)
        }
        connected += endpointId
        return true
    }

    fun decodeFrame(
        endpointId: String,
        bytes: ByteArray,
    ): NearbyMessage? {
        require(endpointId in connected) { "The nearby channel is not connected." }
        val before = framer.progressSequence
        val message = framer.accept(endpointId, bytes)?.let(NearbyProtocol::decode)
        if (framer.progressSequence != before) frameProgress(endpointId)
        return message
    }

    fun publicProfile(
        endpointId: String,
        profile: PeerProfile,
        ownProfileId: String,
    ) {
        require(profile.id != ownProfileId) {
            "The nearby profile does not match its announcement."
        }
        putPublicProfile(endpointId, profile)
    }

    private fun putPublicProfile(
        endpointId: String,
        profile: PeerProfile,
    ) {
        require(announcements[endpointId] == profile.id) { "The nearby profile does not match its announcement." }
        require(peers.none { it.key != endpointId && it.value.profile.id == profile.id }) {
            "This person already has a nearby connection."
        }
        peers[endpointId] = NearbyPerson(endpointId, profile)
        attempts.remove(endpointId)
    }

    fun disconnected(endpointId: String) {
        publicCommandEffects?.invoke(nativeCommands.forget(endpointId))
        connectionIds.remove(endpointId)?.let { outbound?.disconnected(endpointId, it) }
        publicProfiles.forget(endpointId)
        connected.remove(endpointId)
        connecting.remove(endpointId)
        peers.remove(endpointId)
        framer.forget(endpointId)
        if (endpointId !in visible) {
            announcements.remove(endpointId)
            attempts.remove(endpointId)
        } else {
            deferRetry(endpointId)
        }
    }

    /** Stops public discovery while retaining channels that already belong to an activity. */
    suspend fun stopDiscovery(
        activityPeers: Collection<String>,
        disconnected: suspend (String) -> Unit,
    ) {
        transport.stopDiscovery()
        visible.clear()
        attempts.clear()
        (connected + connecting).toList().filterNot { it in activityPeers }.forEach { endpointId ->
            disconnectPublic(endpointId)
            disconnected(endpointId)
        }
        announcements.keys.retainAll(activityPeers.toSet())
    }

    /** Queues bounded work; callers needing terminal delivery capture [enqueue] and await outside the lock. */
    suspend fun send(
        endpointId: String,
        message: NearbyMessage,
    ) {
        require(endpointId in connected) { "This person is no longer connected." }
        val scheduler = outbound
        if (scheduler != null) {
            scheduler.enqueue(endpointId, requireNotNull(connectionIds[endpointId]), message)
            return
        }
        sendDirect(endpointId, message)
    }

    /** Await only outside the repository operation lock; captures the current native incarnation. */
    suspend fun sendDelivered(
        endpointId: String,
        message: NearbyMessage,
        expectedConnectionId: Long? = null,
    ) {
        val id = expectedConnectionId ?: requireNotNull(connectionIds[endpointId]) { "This person is no longer connected." }
        val scheduler = outbound
        if (scheduler != null) {
            scheduler.enqueue(endpointId, id, message).await()
            return
        }
        require(connectionCurrent(endpointId, id)) { "This nearby connection has changed." }
        sendDirect(endpointId, message)
    }

    /** Capture this ticket while state is locked and await it only after releasing the lock. */
    suspend fun enqueue(
        endpointId: String,
        message: NearbyMessage,
        guard: NearbyOutboundGuard? = null,
        progress: suspend () -> Unit = {},
    ): Deferred<Unit> {
        val id = requireNotNull(connectionIds[endpointId]) { "This person is no longer connected." }
        return outbound?.enqueue(endpointId, id, message, guard, progress) ?: run {
            if (guard?.current?.invoke() == false) throw StaleNearbyDelivery()
            sendDirect(endpointId, message)
            CompletableDeferred(Unit)
        }
    }

    private suspend fun sendDirect(
        endpointId: String,
        message: NearbyMessage,
    ) {
        val frames = framer.split(NearbyProtocol.encode(message))
        val delivered =
            withTimeoutOrNull(FRAMED_SEND_TIMEOUT_MILLIS.milliseconds) {
                frames.forEach { transport.send(endpointId, it) }
                true
            } ?: false
        check(delivered) { "The nearby connection stopped responding. Reconnect to refresh the activity." }
    }

    private fun applyPublicEffects(effects: PublicProfileEffects): PublicProfileEffects {
        effects.ready.forEach { putPublicProfile(it.endpointId, it.profile) }
        effects.changed.forEach { update ->
            val previous = requireNotNull(peers[update.endpointId]) { "A public identity must be ready before its thumbnail changes." }
            require(previous.profile.id == update.profile.id) { "A public thumbnail cannot change identity." }
            peers[update.endpointId] = NearbyPerson(update.endpointId, update.profile)
        }
        return effects
    }

    private fun isDue(endpoint: String): Boolean = attempts[endpoint]?.let { clock() >= it.retryAt } == true

    private fun forgetUnseen(endpoint: String) {
        if (endpoint !in visible && endpoint !in connected && endpoint !in connecting) {
            announcements.remove(endpoint)
            attempts.remove(endpoint)
        }
    }

    private fun deferRetry(endpoint: String) {
        val count = (attempts[endpoint]?.count ?: 1).coerceAtLeast(1)
        val delay = (RETRY_DELAY_MILLIS * (1L shl (count - 1).coerceAtMost(5))).coerceAtMost(MAX_RETRY_DELAY_MILLIS)
        attempts[endpoint] = ConnectionAttempt(count, clock() + delay)
    }

    private suspend fun retryAction(
        reportError: (Throwable) -> Unit,
        action: suspend () -> Unit,
    ) {
        @Suppress("TooGenericExceptionCaught") // Retry must preserve structural cancellation and report native failures.
        try {
            action()
        } catch (error: Exception) {
            if (error is CancellationException) throw error
            reportError(error)
        }
    }
}

private const val MAX_ENDPOINT_LENGTH = 128

private const val FRAMED_SEND_TIMEOUT_MILLIS = 15_000L
private const val FALLBACK_GRACE_MILLIS = 3_000L
private const val CONNECTION_DEADLINE_MILLIS = 20_000L
private const val RETRY_DELAY_MILLIS = 1_000L
private const val MAX_RETRY_DELAY_MILLIS = 30_000L

private fun discoveryClock(): () -> Long {
    val start = TimeSource.Monotonic.markNow()
    return { start.elapsedNow().inWholeMilliseconds }
}
