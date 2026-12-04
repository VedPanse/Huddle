package com.kotlinfoundation.koko.data.source.nearby

import com.kotlinfoundation.koko.domain.model.OrbColor
import com.kotlinfoundation.koko.domain.model.PeerProfile
import com.kotlinfoundation.koko.domain.model.drawing.requireValidDrawingId
import com.kotlinfoundation.koko.domain.model.nearby.NearbyLimits
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/** Small public identity metadata. A thumbnail never delays identity or grants activity access. */
@Serializable
@SerialName("profile_metadata")
data class ProfileMetadataResponse(
    @SerialName("id") val id: String,
    @SerialName("display_name") val displayName: String,
    @SerialName("orb_color") val orbColor: String,
    @SerialName("revision") val revision: Long,
    @SerialName("photo_sha256") val photoSha256: String? = null,
    @SerialName("photo_size") val photoSize: Int = 0,
) : NearbyMessage {
    internal fun asPublicProfile(): PeerProfile {
        require(revision > 0) { "Invalid public profile revision." }
        require(OrbColor.entries.any { it.id == orbColor }) { "Unsupported Orbital color." }
        require((photoSha256 == null && photoSize == 0) || (photoSha256 != null && photoSize in 1..NearbyLimits.MAX_PHOTO_BYTES)) {
            "Invalid public thumbnail descriptor."
        }
        photoSha256?.let(::requireProfileDigest)
        require(NearbyProtocol.encode(this).size <= PublicProfileLimits.METADATA_BYTES) { "Public identity metadata is too large." }
        return PeerProfile(id, displayName, orbColor = OrbColor.fromId(orbColor))
    }
}

/** Requests one bounded chunk of the sender's currently advertised public thumbnail. */
@Serializable
@SerialName("profile_photo_request")
data class ProfilePhotoRequest(
    @SerialName("request_id") val requestId: String,
    @SerialName("revision") val revision: Long,
    @SerialName("sha256") val sha256: String,
    @SerialName("index") val index: Int,
) : NearbyMessage

/** Public JPEG bytes are Base64 rather than a JSON array of signed byte numbers. */
@Serializable
@SerialName("profile_photo_chunk")
data class ProfilePhotoChunk(
    @SerialName("request_id") val requestId: String,
    @SerialName("revision") val revision: Long,
    @SerialName("sha256") val sha256: String,
    @SerialName("index") val index: Int,
    @SerialName("total") val total: Int,
    @SerialName("data") val data: String,
) : NearbyMessage

/** A nonce proves that this current public channel can still receive and answer control messages. */
@Serializable
@SerialName("profile_ping")
data class ProfilePing(
    @SerialName("nonce") val nonce: String,
) : NearbyMessage

@Serializable
@SerialName("profile_pong")
data class ProfilePong(
    @SerialName("nonce") val nonce: String,
) : NearbyMessage

internal object PublicProfileLimits {
    const val METADATA_BYTES = 1024
    const val CHUNK_BYTES = 1024
    const val CHUNK_ENVELOPE_BYTES = 2048
    const val MAX_INCOMPLETE_PHOTOS = 2
    const val MAX_INCOMPLETE_PHOTO_BYTES = 32 * 1024
    const val MAX_CACHED_PHOTO_BYTES = 256 * 1024
    const val METADATA_TIMEOUT_MILLIS = 15_000L
    const val IDLE_PROBE_MILLIS = 10_000L
    const val PROBE_TIMEOUT_MILLIS = 15_000L
    const val PHOTO_IDLE_MILLIS = 15_000L
    const val PHOTO_TOTAL_MILLIS = 60_000L
}

internal fun requireProfileDigest(value: String) {
    require(value.length == PROFILE_DIGEST_LENGTH && value.all { it in '0'..'9' || it in 'a'..'f' }) { "Invalid public thumbnail digest." }
}

internal fun requireProfileNonce(value: String) {
    requireValidDrawingId(value)
    require(value.length <= MAX_PROFILE_NONCE_LENGTH) { "Invalid public profile request." }
}

private const val PROFILE_DIGEST_LENGTH = 64
private const val MAX_PROFILE_NONCE_LENGTH = 48
