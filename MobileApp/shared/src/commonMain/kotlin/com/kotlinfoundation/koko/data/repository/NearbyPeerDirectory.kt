package com.kotlinfoundation.koko.data.repository

import com.kotlinfoundation.koko.data.source.nearby.NearbyFramer
import com.kotlinfoundation.koko.data.source.nearby.NearbyMessage
import com.kotlinfoundation.koko.data.source.nearby.NearbyProtocol
import com.kotlinfoundation.koko.data.source.nearby.NearbyTransport
import com.kotlinfoundation.koko.domain.model.PeerProfile
import com.kotlinfoundation.koko.domain.model.nearby.NearbyLimits
import com.kotlinfoundation.koko.domain.model.nearby.NearbyPerson
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.time.Duration.Companion.milliseconds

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
) {
    private val framer = NearbyFramer()
    private val announcements = mutableMapOf<String, String>()
    private val visible = mutableSetOf<String>()
    private val connecting = mutableSetOf<String>()
    private val connected = mutableSetOf<String>()
    private val peers = linkedMapOf<String, NearbyPerson>()

    val connectedEndpoints: List<String> get() = connected.toList()
    val people: List<NearbyPerson> get() = peers.values.toList()

    operator fun get(endpointId: String): NearbyPerson? = peers[endpointId]

    fun announcedEndpoint(profileId: String): String? = announcements.entries.firstOrNull { it.value == profileId }?.key

    suspend fun found(
        endpointId: String,
        info: ByteArray,
        ownProfile: PeerProfile,
    ) {
        val profileId = NearbyProtocol.announcedProfileId(info)
        if (profileId == ownProfile.id) return
        require(endpointId.length in 1..MAX_ENDPOINT_LENGTH && endpointId.none { it < ' ' }) { "Invalid nearby endpoint." }
        if (endpointId !in announcements && announcements.size >= NearbyLimits.MAX_PEOPLE) return
        announcements[endpointId] = profileId
        visible += endpointId
        if (endpointId !in connected && endpointId !in connecting && ownProfile.id < profileId) {
            // Connection rollback must remove pending state for any transport failure, including cancellation, before rethrowing.
            @Suppress("TooGenericExceptionCaught")
            try {
                connect(endpointId, ownProfile)
            } catch (error: Exception) {
                connecting.remove(endpointId)
                throw error
            }
        }
    }

    suspend fun lost(endpointId: String) {
        visible.remove(endpointId)
        if (endpointId !in connected) {
            announcements.remove(endpointId)
            if (connecting.remove(endpointId)) transport.disconnect(endpointId)
        }
    }

    suspend fun requested(
        endpointId: String,
        info: ByteArray,
        discovering: Boolean,
        ownProfile: PeerProfile?,
    ) {
        val announced = runCatching { NearbyProtocol.announcedProfileId(info) }.getOrNull()
        val invalidSession = (!discovering && endpointId !in connected) || ownProfile == null
        val invalidIdentity = announced == null || announced == ownProfile?.id
        val newPeerAtCapacity = announcements.size >= NearbyLimits.MAX_PEOPLE && endpointId !in announcements
        val invalidEndpoint = endpointId.length !in 1..MAX_ENDPOINT_LENGTH || endpointId.any { it < ' ' } || newPeerAtCapacity
        if (invalidSession || invalidIdentity || invalidEndpoint) {
            transport.reject(endpointId)
            return
        }
        announcements[endpointId] = announced
        transport.approve(endpointId)
    }

    suspend fun connect(
        endpointId: String,
        ownProfile: PeerProfile,
    ) {
        connecting += endpointId
        transport.connect(endpointId, NearbyProtocol.announcement(ownProfile.id))
    }

    fun connected(endpointId: String) {
        require(endpointId in announcements) { "A nearby connection has no supported announcement." }
        require(connected.size < NearbyLimits.MAX_PEOPLE || endpointId in connected) { "Too many nearby connections." }
        connecting.remove(endpointId)
        connected += endpointId
    }

    fun decodeFrame(
        endpointId: String,
        bytes: ByteArray,
    ): NearbyMessage? {
        require(endpointId in connected) { "The nearby channel is not connected." }
        return framer.accept(endpointId, bytes)?.let(NearbyProtocol::decode)
    }

    fun publicProfile(
        endpointId: String,
        profile: PeerProfile,
        ownProfileId: String,
    ) {
        require(announcements[endpointId] == profile.id && profile.id != ownProfileId) {
            "The nearby profile does not match its announcement."
        }
        require(peers.none { it.key != endpointId && it.value.profile.id == profile.id }) {
            "This person already has a nearby connection."
        }
        peers[endpointId] = NearbyPerson(endpointId, profile)
    }

    fun disconnected(endpointId: String) {
        connected.remove(endpointId)
        connecting.remove(endpointId)
        peers.remove(endpointId)
        framer.forget(endpointId)
        if (endpointId !in visible) announcements.remove(endpointId)
    }

    /** Stops public discovery while retaining channels that already belong to an activity. */
    suspend fun stopDiscovery(
        activityPeers: Collection<String>,
        disconnected: suspend (String) -> Unit,
    ) {
        transport.stopDiscovery()
        visible.clear()
        (connected + connecting).toList().filterNot { it in activityPeers }.forEach { endpointId ->
            transport.disconnect(endpointId)
            disconnected(endpointId)
        }
        announcements.keys.retainAll(activityPeers.toSet())
    }

    /** Bounds a complete framed send by native delivery completion, rather than SDK enqueue. */
    suspend fun send(
        endpointId: String,
        message: NearbyMessage,
    ) {
        require(endpointId in connected) { "This person is no longer connected." }
        val frames = framer.split(NearbyProtocol.encode(message))
        val delivered =
            withTimeoutOrNull(FRAMED_SEND_TIMEOUT_MILLIS.milliseconds) {
                frames.forEach { transport.send(endpointId, it) }
                true
            } ?: false
        check(delivered) { "The nearby connection stopped responding. Reconnect to refresh the activity." }
    }
}

private const val MAX_ENDPOINT_LENGTH = 128

private const val FRAMED_SEND_TIMEOUT_MILLIS = 15_000L
