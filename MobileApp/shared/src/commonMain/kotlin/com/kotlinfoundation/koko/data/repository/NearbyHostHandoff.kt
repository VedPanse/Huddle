package com.kotlinfoundation.koko.data.repository

import com.benasher44.uuid.uuid4
import com.kotlinfoundation.koko.data.source.local.canvas.CanvasDocumentCodec
import com.kotlinfoundation.koko.data.source.nearby.CanvasRoomBridge
import com.kotlinfoundation.koko.data.source.nearby.HostHandoffAbort
import com.kotlinfoundation.koko.data.source.nearby.HostHandoffAnswer
import com.kotlinfoundation.koko.data.source.nearby.HostHandoffCommit
import com.kotlinfoundation.koko.data.source.nearby.HostHandoffFinalReady
import com.kotlinfoundation.koko.data.source.nearby.HostHandoffMessage
import com.kotlinfoundation.koko.data.source.nearby.HostHandoffNotice
import com.kotlinfoundation.koko.data.source.nearby.HostHandoffOffer
import com.kotlinfoundation.koko.data.source.nearby.HostHandoffPrepare
import com.kotlinfoundation.koko.data.source.nearby.HostHandoffQuery
import com.kotlinfoundation.koko.data.source.nearby.HostHandoffQuiesced
import com.kotlinfoundation.koko.data.source.nearby.HostHandoffSeal
import com.kotlinfoundation.koko.domain.model.canvas.CanvasDocument
import com.kotlinfoundation.koko.domain.model.drawing.RoomConnectionStatus
import com.kotlinfoundation.koko.domain.model.nearby.NearbyActivityPhase
import com.kotlinfoundation.koko.domain.model.nearby.NearbyHostHandoffState
import com.kotlinfoundation.koko.domain.model.nearby.NearbyPerson
import com.kotlinfoundation.koko.util.canvas.canvasSha256
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.TimeSource

/**
 * One foreground handoff authority under the repository lock. Packet roles have separate handlers;
 * lifecycle entry points stay together so cancellation cannot revive an old host after commit.
 */
@Suppress("TooManyFunctions")
internal class NearbyHostHandoff(
    internal val scope: CoroutineScope,
    internal val operations: Mutex,
    internal val directory: NearbyPeerDirectory,
    internal val canvas: CanvasRoomBridge,
    internal val binding: NearbyHandoffBinding,
    private val nowMillis: () -> Long = handoffClock(),
) {
    internal var source: HandoffSource? = null
    internal var guest: HandoffGuest? = null
    private var watchdog: Job? = null
    private var preparation: Job? = null
    private var recovery: Job? = null
    private var expiresAtMillis: Long? = null
    private val retired = ArrayDeque<String>()
    private val sourcePackets = NearbyHandoffSourcePackets(this)
    private val guestPackets = NearbyHandoffGuestPackets(this)
    private val hasCommitDecision: Boolean get() = source?.commitDecided == true || guest?.committed == true

    val projection: NearbyHostHandoffState?
        get() = source?.projection ?: guest?.takeUnless { it.promoted }?.let { it.projection(sealMatches(it)) }

    val permitsLocalEdits: Boolean
        get() = source == null && guest?.let { it.promoted || (!it.committed && !it.quiesced) } != false

    fun permitsRemoteEdits(endpoint: String): Boolean =
        source?.let { !it.commitDecided && endpoint !in it.quiesced } ?: (guest?.let { !it.committed || it.promoted } != false)

    suspend fun request(successorProfileId: String) {
        guest?.takeIf { it.promoted }?.let {
            require(it.completed) { "Wait for the previous host to finish transferring, or leave before transferring hosting again." }
            clear()
        }
        require(source == null && guest == null) { "Finish the current hosting transfer first." }
        val host = requireNotNull(binding.hosted()) { "Only the current host can transfer hosting." }
        require(host.studio.phase == NearbyActivityPhase.CANVAS && binding.room().status == RoomConnectionStatus.CONNECTED)
        require(!host.hasDisconnectedMembers) { "Reconnect everyone before transferring hosting." }
        canvas.handoffDocument()
        val members = host.endpoints.associateWith { requireNotNull(directory[it]).profile }
        val endpoint =
            members.entries.singleOrNull { it.value.id == successorProfileId }?.key
                ?: error("Choose an admitted person to host this huddle.")
        val token = handoffCredential()
        val descriptor =
            HandoffDescriptor(
                uuid4().toString(),
                host.id,
                uuid4().toString(),
                binding.profile().id,
                successorProfileId,
                canvasSha256(token.encodeToByteArray()),
            )
        source =
            HandoffSource(
                descriptor,
                members,
                endpoint,
                members.values.filterNot { it.id == successorProfileId }.associate { it.id to handoffCredential() },
                token,
            )
        changed()
        try {
            send(endpoint, descriptor.offer())
        } catch (error: HandoffSendFailure) {
            abortSource("The selected host is no longer connected.")
            throw error
        }
    }

    suspend fun accept(proposalId: String) {
        require(!hasExpired()) { "This hosting offer has expired. Ask the host to retry." }
        val pending = requireGuest(proposalId)
        require(pending.isSuccessor && pending.members.isEmpty() && !pending.accepted) { "This hosting offer is no longer available." }
        pending.accepted = true
        changed()
        send(pending.sourceEndpoint, HostHandoffAnswer(proposalId, pending.descriptor.activityId, accepted = true))
    }

    /** Guest cancellation remains a request until the old host confirms it has not committed. */
    suspend fun cancel(proposalId: String) {
        source?.takeIf { it.descriptor.proposalId == proposalId }?.let {
            require(!it.commitDecided) { "Hosting transfer has committed. Reconnect to the new host or leave." }
            abortSource("Hosting transfer cancelled.")
            return
        }
        val pending = requireGuest(proposalId)
        require(!pending.committed) { "Hosting has already transferred." }
        send(pending.sourceEndpoint, HostHandoffAbort(proposalId, pending.descriptor.activityId, "Hosting transfer cancelled."))
    }

    /** Runtime effect/checkpoint barriers call this without holding any repository or canvas mutex. */
    suspend fun quiesced(proposalId: String) {
        require(!hasExpired()) { "This hosting transfer has expired. Cancel before retrying." }
        val pending = requireGuest(proposalId)
        require(pending.members.isNotEmpty() && !pending.committed)
        if (!pending.quiesced) {
            pending.quiesced = true
            send(pending.sourceEndpoint, HostHandoffQuiesced(proposalId, pending.descriptor.activityId))
            guestPackets.beginPeerJoin(pending)
        } else if (!pending.finalReady && sealMatches(pending)) {
            pending.finalReady = true
            send(
                pending.sourceEndpoint,
                HostHandoffFinalReady(proposalId, pending.descriptor.activityId, requireNotNull(pending.seal).snapshotHash),
            )
            guestPackets.maybePrepared(pending)
        }
        changed()
    }

    /** Sending this decision is irreversible even if native delivery or its acknowledgement fails. */
    fun commit(proposalId: String) {
        freezeCommit(proposalId)
        val pending = requireNotNull(source?.takeIf { it.descriptor.proposalId == proposalId })
        pending.commitFenced = true
        recovery?.cancel()
        val decision = HostHandoffCommit(proposalId, pending.descriptor.activityId, pending.commitToken)
        recovery =
            scope.launch {
                repeat(HANDOFF_RECOVERY_ATTEMPTS) {
                    operations.withLock {
                        if (source !== pending) return@launch
                        bestEffort(pending.successorEndpoint, decision)
                    }
                    delay(HANDOFF_RECOVERY_DELAY_MILLIS.milliseconds)
                }
                operations.withLock {
                    if (source === pending) {
                        binding.showError(
                            "Hosting transfer committed. Waiting for the new host; leave if it cannot reconnect.",
                        )
                    }
                }
            }
    }

    /** Freezes before the recovery group's durable terminal fence; cancellation cannot reopen this gap. */
    fun freezeCommit(proposalId: String) {
        val pending = requireNotNull(source?.takeIf { it.descriptor.proposalId == proposalId })
        require(pending.commitDecided || !hasExpired()) { "This hosting transfer has expired. Cancel before retrying." }
        require(pending.prepared && pending.allFinalReady) { "Wait until every person is ready." }
        requireSourceMembers(pending)
        pending.commitDecided = true
        watchdog?.cancel()
        changed(watch = false)
    }

    suspend fun receive(
        person: NearbyPerson,
        message: HostHandoffMessage,
    ) {
        // Protocol boundary retains committed authority even when subsequent delivery or local IO fails.
        @Suppress("TooGenericExceptionCaught")
        try {
            if (!hasCommitDecision && hasExpired()) {
                fail("Hosting transfer expired. Cancel or leave before retrying.")
            } else if (route(person, message)) {
                changed()
            }
        } catch (error: HandoffSendFailure) {
            fail(error.message?.take(HANDOFF_ERROR_LENGTH) ?: "A hosting transfer channel stopped responding.")
        } catch (error: Exception) {
            if (error is CancellationException) throw error
            if (!hasCommitDecision) throw error
            binding.showError(
                error.message?.take(HANDOFF_ERROR_LENGTH) ?: "Hosting transfer committed but could not finish. Reconnect or leave.",
            )
        }
    }

    private suspend fun route(
        person: NearbyPerson,
        message: HostHandoffMessage,
    ): Boolean =
        when (message) {
            is HostHandoffOffer -> {
                guestPackets.offer(person, message)
                true
            }

            is HostHandoffPrepare -> {
                guestPackets.prepareFromHost(person, message)
                true
            }

            else -> {
                routeCurrent(person, message)
            }
        }

    private suspend fun routeCurrent(
        person: NearbyPerson,
        message: HostHandoffMessage,
    ): Boolean {
        val descriptor = source?.descriptor ?: guest?.descriptor ?: return false
        val matchesTransaction = message.proposalId == descriptor.proposalId && message.activityId == descriptor.activityId
        if (matchesTransaction) {
            if (source != null) sourcePackets.receive(person, message) else guestPackets.receive(person, message)
        }
        return matchesTransaction
    }

    suspend fun directoryChanged() {
        guest?.takeIf { it.quiesced && !it.isSuccessor && it.credential.isEmpty() }?.let { guestPackets.beginPeerJoin(it) }
        changed(watch = false)
    }

    fun canvasChanged() {
        val pending = guest ?: return
        val seal = pending.seal ?: return
        val state = canvas.state.value
        val document = state.document
        val isNewReadyCheckpoint = pending.sealedCheckpoint !== document && state.ready
        if (isNewReadyCheckpoint && matchesSourceSeal(pending, document, seal)) {
            pending.sealedCheckpoint = document
            changed(watch = false)
        }
    }

    suspend fun disconnected(endpoint: String) {
        val old = source
        if (old != null && endpoint in old.members) {
            if (!old.commitDecided) abortSource("Someone disconnected before hosting could transfer.")
        } else {
            guest?.takeUnless { it.promoted }?.let { disconnectedGuest(it, endpoint) }
        }
    }

    private suspend fun disconnectedGuest(
        pending: HandoffGuest,
        endpoint: String,
    ) {
        if (endpoint == pending.sourceEndpoint && pending.credential.isNotEmpty() && pending.finalReady) {
            querySuccessor(pending)
        } else if (endpoint == pending.sourceEndpoint || endpoint == pending.successorEndpoint ||
            pending.grants.values.any { it.endpoint == endpoint }
        ) {
            fail("Someone disconnected before hosting could transfer.")
        }
    }

    /** Leaving revokes prepared successor membership as well as the current activity's membership. */
    suspend fun beforeLeave() {
        source?.let {
            if (!it.commitDecided) {
                abortSource("The host ended this hosting transfer.")
            } else if (it.commitFenced) {
                bestEffort(it.successorEndpoint, HostHandoffCommit(it.descriptor.proposalId, it.descriptor.activityId, it.commitToken))
                it.members.keys.filterNot { endpoint -> endpoint == it.successorEndpoint }.forEach { endpoint ->
                    bestEffort(endpoint, HostHandoffNotice(it.descriptor.proposalId, it.descriptor.activityId, it.commitToken))
                }
            }
        }
        guest?.let { pending ->
            if (!pending.promoted) {
                val message = HostHandoffAbort(pending.descriptor.proposalId, pending.descriptor.activityId, "A participant left.")
                bestEffort(pending.sourceEndpoint, message)
                pending.successorEndpoint?.let { endpoint ->
                    bestEffort(endpoint, message)
                }
            }
        }
        clear()
    }

    fun clear() {
        (source?.descriptor ?: guest?.descriptor)?.proposalId?.let {
            while (retired.size >= MAX_RETIRED_HANDOFFS) retired.removeFirst()
            retired.addLast(it)
        }
        watchdog?.cancel()
        preparation?.cancel()
        recovery?.cancel()
        watchdog = null
        preparation = null
        recovery = null
        expiresAtMillis = null
        source = null
        guest = null
    }

    internal fun isRetired(proposalId: String): Boolean = proposalId in retired

    internal fun changed(watch: Boolean = true) {
        binding.changed()
        if (watch && source?.commitDecided != true && guest?.committed != true) {
            val descriptor = source?.descriptor ?: guest?.descriptor ?: return
            val expiresAt = expiresAtMillis ?: (nowMillis() + HANDOFF_LIFETIME_MILLIS).also { expiresAtMillis = it }
            watchdog?.cancel()
            watchdog =
                scope.launch {
                    delay(minOf(HANDOFF_IDLE_TIMEOUT_MILLIS, (expiresAt - nowMillis()).coerceAtLeast(0)).milliseconds)
                    operations.withLock {
                        if ((source?.descriptor ?: guest?.descriptor) == descriptor) {
                            fail("Hosting transfer timed out. Cancel or leave before retrying.")
                        }
                    }
                }
        }
    }

    internal fun prepare(
        proposalId: String,
        work: suspend () -> Unit,
    ) {
        preparation?.cancel()
        preparation =
            scope.launch {
                // Preparation reports any storage/codec/native failure to the same transaction; cancellation remains structural.
                @Suppress("TooGenericExceptionCaught")
                try {
                    work()
                } catch (error: Exception) {
                    if (error is CancellationException) throw error
                    operations.withLock {
                        if ((source?.descriptor ?: guest?.descriptor)?.proposalId == proposalId) {
                            fail(error.message?.take(HANDOFF_ERROR_LENGTH) ?: "Hosting transfer preparation failed.")
                        }
                    }
                }
            }
    }

    internal suspend fun send(
        endpoint: String,
        message: HostHandoffMessage,
    ) {
        // Native send failures preserve ambiguous delivery and must never imply precommit rollback after a decision.
        @Suppress("TooGenericExceptionCaught")
        try {
            directory.send(endpoint, message)
        } catch (error: Exception) {
            if (error is CancellationException) throw error
            throw HandoffSendFailure(error)
        }
    }

    internal suspend fun bestEffort(
        endpoint: String,
        message: HostHandoffMessage,
    ) {
        // Teardown and committed retries cannot revoke authority because one destination stopped responding.
        @Suppress("TooGenericExceptionCaught")
        try {
            directory.send(endpoint, message)
        } catch (error: Exception) {
            if (error is CancellationException) throw error
        }
    }

    /** Page delivery retains backpressure without holding admission ownership across the native receipt. */
    internal suspend fun sendDelivered(
        endpoint: String,
        message: HostHandoffMessage,
        current: () -> Boolean,
    ) {
        val ticket =
            operations.withLock {
                check(current()) { "This hosting transfer changed before its next page." }
                directory.enqueue(endpoint, message, NearbyOutboundGuard(current))
            }
        ticket.await()
    }

    internal suspend fun abortSource(message: String) {
        val pending = source ?: return
        require(!pending.commitDecided) { "A committed host transfer cannot roll back." }
        val abort = HostHandoffAbort(pending.descriptor.proposalId, pending.descriptor.activityId, message.take(HANDOFF_ERROR_LENGTH))
        pending.members.keys.forEach { bestEffort(it, abort) }
        clear()
        binding.showError(message)
        binding.changed()
    }

    internal suspend fun fail(message: String) {
        source?.let {
            if (!it.commitDecided) abortSource(message) else binding.showError(message)
            return
        }
        guest?.let { pending ->
            pending.error = message.take(HANDOFF_ERROR_LENGTH)
            if (!pending.committed) {
                bestEffort(
                    pending.sourceEndpoint,
                    HostHandoffAbort(pending.descriptor.proposalId, pending.descriptor.activityId, message.take(HANDOFF_ERROR_LENGTH)),
                )
            }
            binding.changed()
        }
    }

    internal fun requireSourceMembers(pending: HandoffSource) {
        val host = binding.hosted()
        require(host?.id == pending.descriptor.activityId && host.endpoints == pending.members.keys && !host.hasDisconnectedMembers) {
            "The huddle membership changed during hosting transfer."
        }
        require(pending.members.all { (endpoint, profile) -> directory[endpoint]?.profile?.id == profile.id })
    }

    internal fun sealMatches(pending: HandoffGuest): Boolean =
        pending.seal != null && canvas.state.value.ready && pending.sealedCheckpoint === canvas.state.value.document

    internal suspend fun querySuccessor(pending: HandoffGuest) {
        val endpoint = pending.successorEndpoint ?: return
        bestEffort(endpoint, HostHandoffQuery(pending.descriptor.proposalId, pending.descriptor.activityId, pending.credential))
    }

    private fun requireGuest(id: String): HandoffGuest =
        requireNotNull(guest?.takeIf { it.descriptor.proposalId == id }) { "This hosting transfer is no longer available." }

    private fun hasExpired(): Boolean = expiresAtMillis?.let { nowMillis() >= it } == true

    private fun matchesSourceSeal(
        pending: HandoffGuest,
        document: CanvasDocument,
        seal: HostHandoffSeal,
    ): Boolean {
        val sameSource = document.id == pending.descriptor.activityId
        val sameCheckpoint = document.revision == seal.revision && document.generation == seal.generation
        return sameSource && sameCheckpoint && canvasSha256(CanvasDocumentCodec.encode(document).encodeToByteArray()) == seal.snapshotHash
    }
}

internal class HandoffSendFailure(
    cause: Throwable,
) : IllegalStateException("A hosting transfer message could not be delivered.", cause)

internal fun handoffCredential(): String = uuid4().toString().replace("-", "")

internal const val HANDOFF_ERROR_LENGTH = 200
private const val HANDOFF_IDLE_TIMEOUT_MILLIS = 30_000L
private const val HANDOFF_LIFETIME_MILLIS = 10 * 60_000L
private const val HANDOFF_RECOVERY_DELAY_MILLIS = 2_000L
private const val HANDOFF_RECOVERY_ATTEMPTS = 5
private const val MAX_RETIRED_HANDOFFS = 16

private fun handoffClock(): () -> Long {
    val start = TimeSource.Monotonic.markNow()
    return { start.elapsedNow().inWholeMilliseconds }
}
