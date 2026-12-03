package com.kotlinfoundation.koko.data.repository

import com.benasher44.uuid.uuid4
import com.kotlinfoundation.koko.data.source.nearby.NearbyMessage
import com.kotlinfoundation.koko.data.source.nearby.ProfileMetadataResponse
import com.kotlinfoundation.koko.data.source.nearby.ProfilePhotoChunk
import com.kotlinfoundation.koko.data.source.nearby.ProfilePhotoRequest
import com.kotlinfoundation.koko.data.source.nearby.ProfilePing
import com.kotlinfoundation.koko.data.source.nearby.ProfilePong
import com.kotlinfoundation.koko.data.source.nearby.PublicProfileLimits
import com.kotlinfoundation.koko.data.source.nearby.PublicProfileResponse
import com.kotlinfoundation.koko.data.source.nearby.requireProfileNonce
import com.kotlinfoundation.koko.domain.model.PeerProfile
import com.kotlinfoundation.koko.util.canvas.canvasSha256

/** Immutable work captured under the repository lock; terminal delivery waits run outside that lock. */
internal data class PublicProfileWork(
    val endpointId: String,
    val connectionId: Long,
    val id: String,
    val message: NearbyMessage,
    val isThumbnail: Boolean = false,
)

internal data class PublicProfileUpdate(val endpointId: String, val profile: PeerProfile, val elapsedMillis: Long? = null)

internal data class PublicProfileExpiry(val endpointId: String, val connectionId: Long)

/** Effects never publish an invitation, private proof, document or admission credential. */
internal data class PublicProfileEffects(
    val outgoing: List<PublicProfileWork> = emptyList(),
    val ready: List<PublicProfileUpdate> = emptyList(),
    val changed: List<PublicProfileUpdate> = emptyList(),
    val expired: List<PublicProfileExpiry> = emptyList(),
) {
    operator fun plus(other: PublicProfileEffects): PublicProfileEffects =
        PublicProfileEffects(outgoing + other.outgoing, ready + other.ready, changed + other.changed, expired + other.expired)
}

/**
 * Metadata-first public channels, optional thumbnails and nonce liveness. Its owner serializes every
 * method; work completion is correlated to one connection incarnation before it mutates state.
 */
internal class PublicProfileExchange(private val clock: () -> Long) {
    private class Connection(
        val endpoint: String,
        val id: Long,
        val announcedId: String,
        val openedAt: Long,
        var lastProgress: Long,
        var remote: ProfileMetadataResponse? = null,
        var profile: PeerProfile? = null,
        var localDelivered: Long = 0,
        var ready: Boolean = false,
        var expired: Boolean = false,
        var probe: Pair<String, Long>? = null,
        val deferredPhotos: MutableMap<Boolean, PublicProfilePhotoPacket> = linkedMapOf(),
        val pending: MutableMap<String, PublicProfileWork> = linkedMapOf(),
    )

    private val connections = linkedMapOf<String, Connection>()
    private val photos = PublicProfilePhotos(clock)
    private var own: PeerProfile? = null
    private var metadata: ProfileMetadataResponse? = null

    fun connectionCurrent(endpoint: String, id: Long): Boolean = connections[endpoint]?.id == id


    fun workCurrent(work: PublicProfileWork): Boolean =
        connections[work.endpointId]?.let { !it.expired && it.id == work.connectionId && it.pending[work.id] == work } == true

    fun open(endpoint: String, connectionId: Long, announcedId: String, profile: PeerProfile): PublicProfileEffects {
        var effects = updateOwn(profile)
        if (endpoint in connections) return effects
        val connection = Connection(endpoint, connectionId, announcedId, clock(), clock())
        connections[endpoint] = connection
        effects += PublicProfileEffects(outgoing = listOf(work(connection, requireNotNull(metadata))))
        return effects
    }

    fun updateOwn(profile: PeerProfile): PublicProfileEffects {
        if (profile == own) return PublicProfileEffects()
        own = profile.copy(photoBytes = profile.photoBytes.toList())
        val bytes = profile.photoBytes.toByteArray()
        val revision = (metadata?.revision ?: 0) + 1
        metadata = ProfileMetadataResponse(profile.id, profile.displayName, profile.orbColor.id, revision, bytes.takeIf { it.isNotEmpty() }?.let(::canvasSha256), bytes.size)
        photos.setOwn(requireNotNull(metadata), bytes)
        val outgoing = connections.values.filterNot { it.expired }.map { connection ->
            connection.pending.entries.removeAll { it.value.message is ProfileMetadataResponse || it.value.message is ProfilePhotoChunk }
            connection.deferredPhotos.remove(false)
            work(connection, requireNotNull(metadata))
        }
        return PublicProfileEffects(outgoing = outgoing)
    }

    fun receive(endpoint: String, message: NearbyMessage, ownProfile: PeerProfile): PublicProfileEffects? {
        if (message !is ProfileMetadataResponse && message !is ProfilePhotoRequest && message !is ProfilePhotoChunk &&
            message !is ProfilePing && message !is ProfilePong && message !is PublicProfileResponse
        ) return null
        require(message !is PublicProfileResponse) { "This public profile format is no longer supported." }
        val connection = requireNotNull(connections[endpoint]) { "The public channel is not exchanging metadata." }
        if (connection.expired) return PublicProfileEffects()
        val ownChanges = updateOwn(ownProfile)
        if ((message is ProfilePong && connection.probe?.first != message.nonce) ||
            (message is ProfileMetadataResponse && message.revision < (connection.remote?.revision ?: 0)) ||
            (message is ProfilePhotoChunk && !photos.acceptsChunk(endpoint, connection.id, message)) ||
            (message is ProfilePhotoRequest && (message.revision != metadata?.revision || message.sha256 != metadata?.photoSha256))
        ) return ownChanges
        val effects = when (message) {
            is ProfileMetadataResponse -> receiveMetadata(connection, message)
            is ProfilePing -> {
                requireProfileNonce(message.nonce)
                if (connection.pending.values.any { it.message is ProfilePong }) PublicProfileEffects() else {
                    PublicProfileEffects(outgoing = listOf(work(connection, ProfilePong(message.nonce))))
                }
            }
            is ProfilePong -> {
                requireProfileNonce(message.nonce)
                PublicProfileEffects()
            }
            is ProfilePhotoRequest -> photoEffects(connection, photos.request(endpoint, connection.id, message))
            is ProfilePhotoChunk -> {
                val photo = photos.chunk(endpoint, connection.id, message)
                discardOutdatedPhotoRequests(connection)
                photoEffects(connection, photo)
            }
            else -> PublicProfileEffects()
        }
        recordProgress(connection)
        return ownChanges + effects
    }

    fun progress(endpoint: String) {
        connections[endpoint]?.takeIf { !it.expired }?.let(::recordProgress)
    }

    fun complete(work: PublicProfileWork, error: Throwable?): PublicProfileEffects {
        if (!workCurrent(work)) return PublicProfileEffects()
        val connection = requireNotNull(connections[work.endpointId])
        connection.pending.remove(work.id)
        if (error != null) {
            if (work.isThumbnail) {
                if (work.message is ProfilePhotoRequest) photos.failed(work.endpointId, work.connectionId)
                connection.deferredPhotos.remove(work.message is ProfilePhotoRequest)
                return schedulePhotos()
            }
            return expire(connection)
        }
        if (work.message is ProfileMetadataResponse) connection.localDelivered = work.message.revision
        return ready(connection) + photoEffects(connection, PublicProfilePhotoEffects()) + schedulePhotos()
    }

    fun maintain(profile: PeerProfile): PublicProfileEffects {
        var effects = updateOwn(profile)
        connections.values.filterNot { it.expired }.forEach { connection ->
            val probe = connection.probe
            when {
                !connection.ready && clock() - connection.openedAt >= PublicProfileLimits.METADATA_TIMEOUT_MILLIS -> effects += expire(connection)
                probe != null && clock() - probe.second >= PublicProfileLimits.PROBE_TIMEOUT_MILLIS -> effects += expire(connection)
                connection.ready && probe == null && clock() - connection.lastProgress >= PublicProfileLimits.IDLE_PROBE_MILLIS -> {
                    val nonce = uuid4().toString()
                    connection.probe = nonce to clock()
                    effects += PublicProfileEffects(outgoing = listOf(work(connection, ProfilePing(nonce))))
                }
            }
        }
        return effects + schedulePhotos()
    }

    fun forget(endpoint: String) {
        connections.remove(endpoint)
        photos.forget(endpoint)
    }

    private fun receiveMetadata(connection: Connection, message: ProfileMetadataResponse): PublicProfileEffects {
        val profile = message.asPublicProfile()
        require(message.id == connection.announcedId && message.id != own?.id) { "The public identity does not match its announcement." }
        val previous = connection.remote
        if (previous != null && message.revision < previous.revision) return PublicProfileEffects()
        if (previous?.revision == message.revision) {
            require(previous == message) { "Conflicting public identity metadata." }
            return ready(connection)
        }
        connection.remote = message
        connection.profile = profile.copy(photoBytes = photos.metadata(connection.endpoint, connection.id, message))
        connection.pending.entries.removeAll { it.value.message is ProfilePhotoRequest }
        connection.deferredPhotos.remove(true)
        return if (connection.ready) {
            PublicProfileEffects(changed = listOf(PublicProfileUpdate(connection.endpoint, requireNotNull(connection.profile)))) + schedulePhotos()
        } else {
            ready(connection)
        }
    }

    private fun ready(connection: Connection): PublicProfileEffects {
        if (connection.ready || connection.remote == null || connection.localDelivered != metadata?.revision || connection.expired) return PublicProfileEffects()
        connection.ready = true
        recordProgress(connection)
        return PublicProfileEffects(ready = listOf(PublicProfileUpdate(connection.endpoint, requireNotNull(connection.profile), (clock() - connection.openedAt).coerceAtLeast(0)))) + schedulePhotos()
    }

    private fun recordProgress(connection: Connection) {
        val probe = connection.probe
        connection.lastProgress = clock()
        connection.probe = null
        if (probe != null) connection.pending.entries.removeAll { (_, work) ->
            val message = work.message as? ProfilePing
            message?.nonce == probe.first
        }
    }

    private fun schedulePhotos(): PublicProfileEffects {
        val eligible = connections.values.filter { it.ready && !it.expired }.map { it.endpoint to it.id }
        val packets = photos.maintain(eligible)
        connections.values.forEach(::discardOutdatedPhotoRequests)
        return packets.fold(PublicProfileEffects()) { effects, packet ->
            val connection = connections[packet.endpoint] ?: return@fold effects
            effects + photoEffects(connection, PublicProfilePhotoEffects(outgoing = listOf(packet)))
        }
    }

    private fun discardOutdatedPhotoRequests(connection: Connection) {
        connection.pending.entries.removeAll { (_, work) ->
            val request = work.message as? ProfilePhotoRequest
            request != null && !photos.requestCurrent(connection.endpoint, connection.id, request)
        }
        val deferred = connection.deferredPhotos[true]?.message as? ProfilePhotoRequest
        if (deferred != null && !photos.requestCurrent(connection.endpoint, connection.id, deferred)) connection.deferredPhotos.remove(true)
    }

    private fun photoEffects(connection: Connection, effects: PublicProfilePhotoEffects): PublicProfileEffects {
        effects.outgoing.filter { it.connectionId == connection.id }.forEach { packet ->
            connection.deferredPhotos[packet.message is ProfilePhotoRequest] = packet
        }
        val packet = connection.deferredPhotos.values.firstOrNull()
        val outgoing = if (packet == null || connection.pending.values.any { it.isThumbnail }) emptyList() else {
            connection.deferredPhotos.remove(packet.message is ProfilePhotoRequest)
            listOf(work(connection, packet.message, thumbnail = true))
        }
        val changed = effects.photo?.let { photo ->
            val profile = requireNotNull(connection.profile).copy(photoBytes = photo)
            connection.profile = profile
            listOf(PublicProfileUpdate(connection.endpoint, profile))
        }.orEmpty()
        return PublicProfileEffects(outgoing = outgoing, changed = changed)
    }

    private fun expire(connection: Connection): PublicProfileEffects {
        connection.expired = true
        connection.pending.clear()
        connection.deferredPhotos.clear()
        photos.forget(connection.endpoint)
        return PublicProfileEffects(expired = listOf(PublicProfileExpiry(connection.endpoint, connection.id)))
    }

    private fun work(connection: Connection, message: NearbyMessage, thumbnail: Boolean = false): PublicProfileWork =
        PublicProfileWork(connection.endpoint, connection.id, uuid4().toString(), message, thumbnail).also { connection.pending[it.id] = it }
}
