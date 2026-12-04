package com.kotlinfoundation.koko.data.repository

import com.benasher44.uuid.uuid4
import com.kotlinfoundation.koko.data.source.nearby.NearbyMessage
import com.kotlinfoundation.koko.data.source.nearby.NearbyProtocol
import com.kotlinfoundation.koko.data.source.nearby.ProfileMetadataResponse
import com.kotlinfoundation.koko.data.source.nearby.ProfilePhotoChunk
import com.kotlinfoundation.koko.data.source.nearby.ProfilePhotoRequest
import com.kotlinfoundation.koko.data.source.nearby.PublicProfileLimits
import com.kotlinfoundation.koko.data.source.nearby.requireProfileDigest
import com.kotlinfoundation.koko.data.source.nearby.requireProfileNonce
import com.kotlinfoundation.koko.domain.model.nearby.NearbyLimits
import com.kotlinfoundation.koko.domain.model.nearby.requireSafeProfileThumbnail
import com.kotlinfoundation.koko.util.canvas.canvasSha256
import kotlin.io.encoding.Base64

internal data class PublicProfilePhotoPacket(
    val endpoint: String,
    val connectionId: Long,
    val message: NearbyMessage,
)

internal data class PublicProfilePhotoEffects(
    val outgoing: List<PublicProfilePhotoPacket> = emptyList(),
    val photo: List<Byte>? = null,
)

/** Pulls one public JPEG chunk at a time, independently of all admitted canvas asset/file protocols. */
internal class PublicProfilePhotos(
    private val clock: () -> Long,
) {
    private class Remote(
        val connectionId: Long,
        val metadata: ProfileMetadataResponse,
        var attempts: Int = 0,
        var retryAt: Long = 0,
    )

    private class Incoming(
        val connectionId: Long,
        val metadata: ProfileMetadataResponse,
        val request: String,
        val started: Long,
        var progress: Long,
        var requested: Int,
        val parts: Array<ByteArray?>,
    )

    private val remote = linkedMapOf<String, Remote>()
    private val incoming = linkedMapOf<String, Incoming>()
    private val cache = ThumbnailCache()
    private var localMetadata: ProfileMetadataResponse? = null
    private var localBytes = byteArrayOf()

    internal val incompleteBytes: Int get() = incoming.values.sumOf { it.metadata.photoSize }
    internal val incompleteCount: Int get() = incoming.size
    internal val cachedBytes: Int get() = cache.bytes

    fun setOwn(
        metadata: ProfileMetadataResponse,
        bytes: ByteArray,
    ) {
        localMetadata = metadata
        localBytes = bytes.copyOf()
    }

    fun metadata(
        endpoint: String,
        connectionId: Long,
        metadata: ProfileMetadataResponse,
    ): List<Byte> {
        incoming.remove(endpoint)
        remote[endpoint] = Remote(connectionId, metadata)
        cache.retain(remote.values.mapNotNull { it.metadata.photoSha256 }.toSet())
        return metadata.photoSha256?.let { cache[it]?.takeIf { photo -> photo.size == metadata.photoSize } }.orEmpty()
    }

    fun request(
        endpoint: String,
        connectionId: Long,
        packet: ProfilePhotoRequest,
    ): PublicProfilePhotoEffects {
        val metadata = localMetadata
        return if (metadata == null) {
            PublicProfilePhotoEffects()
        } else {
            requireProfileNonce(packet.requestId)
            requireProfileDigest(packet.sha256)
            val matchingPhoto = packet.revision == metadata.revision && packet.sha256 == metadata.photoSha256
            if (matchingPhoto && packet.index in 0 until chunkCount(localBytes.size)) {
                PublicProfilePhotoEffects(listOf(encodePart(endpoint, connectionId, packet, localBytes)))
            } else {
                PublicProfilePhotoEffects()
            }
        }
    }

    fun chunk(
        endpoint: String,
        connectionId: Long,
        packet: ProfilePhotoChunk,
    ): PublicProfilePhotoEffects {
        val transfer = incoming[endpoint]?.takeIf { acceptsChunk(endpoint, connectionId, packet) } ?: return PublicProfilePhotoEffects()
        // A broken optional thumbnail is discarded; its validated identity and admission remain usable.
        return try {
            accept(endpoint, transfer, packet)
        } catch (_: IllegalArgumentException) {
            failed(endpoint, connectionId)
            PublicProfilePhotoEffects()
        }
    }

    fun acceptsChunk(
        endpoint: String,
        connectionId: Long,
        packet: ProfilePhotoChunk,
    ): Boolean =
        incoming[endpoint]?.let { transfer ->
            connectionId == transfer.connectionId && packet.requestId == transfer.request &&
                packet.revision == transfer.metadata.revision && packet.sha256 == transfer.metadata.photoSha256
        } == true

    fun requestCurrent(
        endpoint: String,
        connectionId: Long,
        packet: ProfilePhotoRequest,
    ): Boolean =
        incoming[endpoint]?.let { transfer ->
            transfer.connectionId == connectionId && transfer.request == packet.requestId &&
                transfer.metadata.revision == packet.revision && transfer.metadata.photoSha256 == packet.sha256 &&
                transfer.requested == packet.index
        } == true

    fun failed(
        endpoint: String,
        connectionId: Long,
    ) {
        incoming[endpoint]?.takeIf { it.connectionId == connectionId }?.let {
            incoming.remove(endpoint)
            remote[endpoint]?.retryAt = clock() + PHOTO_RETRY_MILLIS
        }
    }

    fun maintain(eligible: List<Pair<String, Long>>): List<PublicProfilePhotoPacket> {
        incoming.toMap().forEach { (endpoint, transfer) ->
            if (clock() - transfer.progress >= PublicProfileLimits.PHOTO_IDLE_MILLIS ||
                clock() - transfer.started >= PublicProfileLimits.PHOTO_TOTAL_MILLIS
            ) {
                failed(endpoint, transfer.connectionId)
            }
        }
        val packets = mutableListOf<PublicProfilePhotoPacket>()
        eligible.forEach { (endpoint, connectionId) ->
            val description = remote[endpoint] ?: return@forEach
            val metadata = description.metadata
            val needsPhoto =
                description.connectionId == connectionId && metadata.photoSha256 != null &&
                    !cache.contains(metadata.photoSha256)
            val hasRequestSlot = endpoint !in incoming && description.attempts < MAX_PHOTO_ATTEMPTS
            if (!needsPhoto || !hasRequestSlot || clock() < description.retryAt) return@forEach
            val hasByteBudget = incompleteBytes + metadata.photoSize <= PublicProfileLimits.MAX_INCOMPLETE_PHOTO_BYTES
            if (!hasByteBudget || incoming.size >= PublicProfileLimits.MAX_INCOMPLETE_PHOTOS) return@forEach
            description.attempts += 1
            val transfer =
                Incoming(connectionId, metadata, uuid4().toString(), clock(), clock(), 0, arrayOfNulls(chunkCount(metadata.photoSize)))
            incoming[endpoint] = transfer
            packets += next(endpoint, transfer)
        }
        return packets
    }

    fun forget(endpoint: String) {
        incoming.remove(endpoint)
        remote.remove(endpoint)
        cache.retain(remote.values.mapNotNull { it.metadata.photoSha256 }.toSet())
    }

    private fun accept(
        endpoint: String,
        transfer: Incoming,
        packet: ProfilePhotoChunk,
    ): PublicProfilePhotoEffects {
        require(NearbyProtocol.encode(packet).size <= PublicProfileLimits.CHUNK_ENVELOPE_BYTES) { "Public thumbnail chunk is too large." }
        require(packet.total == transfer.metadata.photoSize && packet.index in transfer.parts.indices) { "Invalid public thumbnail chunk." }
        val expectedSize = minOf(PublicProfileLimits.CHUNK_BYTES, packet.total - packet.index * PublicProfileLimits.CHUNK_BYTES)
        val bytes = Base64.decode(packet.data)
        require(bytes.size == expectedSize) { "Invalid public thumbnail chunk size." }
        val previous = transfer.parts[packet.index]
        require(previous == null || previous.contentEquals(bytes)) { "Conflicting public thumbnail chunk." }
        if (previous != null) return PublicProfilePhotoEffects()
        transfer.parts[packet.index] = bytes
        transfer.progress = clock()
        val missing = transfer.parts.indexOfFirst { it == null }
        return if (missing >= 0) {
            transfer.requested = missing
            PublicProfilePhotoEffects(listOf(next(endpoint, transfer)))
        } else {
            val photo = decodeThumbnail(transfer.parts, packet.total, requireNotNull(transfer.metadata.photoSha256))
            cache.put(requireNotNull(transfer.metadata.photoSha256), photo)
            incoming.remove(endpoint)
            PublicProfilePhotoEffects(photo = photo)
        }
    }

    private fun next(
        endpoint: String,
        transfer: Incoming,
    ): PublicProfilePhotoPacket =
        PublicProfilePhotoPacket(
            endpoint,
            transfer.connectionId,
            ProfilePhotoRequest(
                transfer.request,
                transfer.metadata.revision,
                requireNotNull(transfer.metadata.photoSha256),
                transfer.requested,
            ),
        )
}

private const val MAX_PHOTO_ATTEMPTS = 3
private const val PHOTO_RETRY_MILLIS = 1_000L

private fun chunkCount(size: Int): Int = (size + PublicProfileLimits.CHUNK_BYTES - 1) / PublicProfileLimits.CHUNK_BYTES

private class ThumbnailCache {
    private val photos = linkedMapOf<String, List<Byte>>()

    val bytes: Int get() = photos.values.sumOf { it.size }

    operator fun get(digest: String): List<Byte>? = photos[digest]

    fun contains(digest: String): Boolean = digest in photos

    fun put(
        digest: String,
        photo: List<Byte>,
    ) {
        photos.remove(digest)
        while (photos.isNotEmpty() &&
            (photos.size >= NearbyLimits.MAX_PEOPLE || bytes + photo.size > PublicProfileLimits.MAX_CACHED_PHOTO_BYTES)
        ) {
            photos.remove(photos.keys.first())
        }
        photos[digest] = photo
    }

    fun retain(digests: Set<String>) {
        photos.keys.retainAll(digests)
    }
}

private fun encodePart(
    endpoint: String,
    connectionId: Long,
    packet: ProfilePhotoRequest,
    localBytes: ByteArray,
): PublicProfilePhotoPacket {
    val start = packet.index * PublicProfileLimits.CHUNK_BYTES
    val response =
        ProfilePhotoChunk(
            packet.requestId,
            packet.revision,
            packet.sha256,
            packet.index,
            localBytes.size,
            Base64.encode(
                localBytes,
                start,
                minOf(start + PublicProfileLimits.CHUNK_BYTES, localBytes.size),
            ),
        )
    require(NearbyProtocol.encode(response).size <= PublicProfileLimits.CHUNK_ENVELOPE_BYTES) { "Public thumbnail chunk is too large." }
    return PublicProfilePhotoPacket(endpoint, connectionId, response)
}

private fun decodeThumbnail(
    parts: Array<ByteArray?>,
    total: Int,
    digest: String,
): List<Byte> {
    val complete = ByteArray(total)
    parts.forEachIndexed { index, part -> requireNotNull(part).copyInto(complete, index * PublicProfileLimits.CHUNK_BYTES) }
    require(canvasSha256(complete) == digest) { "Public thumbnail digest does not match." }
    return complete.toList().also(::requireSafeProfileThumbnail)
}
