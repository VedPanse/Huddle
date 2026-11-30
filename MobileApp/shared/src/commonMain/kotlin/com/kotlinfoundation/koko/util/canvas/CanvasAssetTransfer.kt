package com.kotlinfoundation.koko.util.canvas

import com.kotlinfoundation.koko.domain.model.CanvasAsset
import com.kotlinfoundation.koko.domain.model.CanvasAssetKind
import com.kotlinfoundation.koko.domain.model.CanvasAssetLimits
import com.kotlinfoundation.koko.domain.model.copyCanvasAssetBytes
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlin.time.TimeSource

/** Metadata travels before chunks; no manifest causes a download or opens a received file. */
@Serializable
data class CanvasAssetManifestResponse(
    @SerialName("id") val id: String,
    @SerialName("name") val name: String,
    @SerialName("mime_type") val mimeType: String,
    @SerialName("width") val width: Int,
    @SerialName("height") val height: Int,
    @SerialName("sha256") val sha256: String,
    @SerialName("byte_count") val byteCount: Int,
    @SerialName("kind") val kind: String,
    @SerialName("chunk_bytes") val chunkBytes: Int = MAX_CHUNK_BYTES,
) {
    init {
        val parsed = CanvasAssetKind.valueOf(kind)
        CanvasAsset(id, name, mimeType, width, height, sha256, listOf(0), parsed)
        val maximumBytes = if (parsed == CanvasAssetKind.PHOTO) CanvasAssetLimits.MAX_PHOTO_BYTES else CanvasAssetLimits.MAX_FILE_BYTES
        require(byteCount in 1..maximumBytes)
        require(byteCount <= MAX_LEGACY_ASSET_BYTES) { "Large files require the resumable transfer protocol." }
        require(chunkBytes in MIN_CHUNK_BYTES..MAX_CHUNK_BYTES)
    }

    val chunkCount: Int get() = (byteCount + chunkBytes - 1) / chunkBytes

    fun asDomain(bytes: ByteArray): CanvasAsset =
        CanvasAsset(id, name, mimeType, width, height, sha256, bytes.toList(), CanvasAssetKind.valueOf(kind))

    companion object {
        fun from(asset: CanvasAsset): CanvasAssetManifestResponse =
            CanvasAssetManifestResponse(
                asset.id,
                asset.name,
                asset.mimeType,
                asset.width,
                asset.height,
                asset.sha256,
                asset.bytes.size,
                asset.kind.name,
            )
    }
}

@Serializable
data class CanvasAssetChunkRequest(
    @SerialName("asset_id") val assetId: String,
    @SerialName("index") val index: Int,
    @SerialName("bytes") val bytes: List<Byte>,
)

/** Four transfers globally/two per peer, each <=2MiB, expire after 30s; completed bytes are verified. */
class CanvasAssetTransfers(
    private val nowMillis: () -> Long = assetTransferClock(),
) {
    private val pending = mutableMapOf<Pair<String, String>, Incoming>()

    fun begin(
        endpointId: String,
        manifest: CanvasAssetManifestResponse,
    ) {
        expire()
        require(endpointId.isNotBlank() && endpointId.length <= MAX_ENDPOINT_LENGTH && endpointId.none { it < ' ' })
        val key = endpointId to manifest.id
        pending[key]?.let {
            require(it.manifest == manifest) { "Conflicting asset manifest." }
            return
        }
        require(
            pending.size < MAX_TRANSFERS && pending.keys.count {
                it.first == endpointId
            } < MAX_TRANSFERS_PER_PEER,
        ) { "Too many incomplete asset transfers." }
        pending[key] = Incoming(manifest, nowMillis())
    }

    fun accept(
        endpointId: String,
        chunk: CanvasAssetChunkRequest,
    ): CanvasAsset? {
        expire()
        val key = endpointId to chunk.assetId
        val transfer = requireNotNull(pending[key]) { "An asset manifest is required before its data." }
        val manifest = transfer.manifest
        require(chunk.index in 0 until manifest.chunkCount) { "Invalid asset chunk index." }
        val expected = minOf(manifest.chunkBytes, manifest.byteCount - chunk.index * manifest.chunkBytes)
        require(chunk.bytes.size == expected) { "Invalid asset chunk length." }
        val bytes = chunk.bytes.toByteArray()
        val previous = transfer.parts[chunk.index]
        if (previous != null && !previous.contentEquals(bytes)) {
            pending.remove(key)
            error("Conflicting duplicate asset chunk.")
        }
        transfer.parts[chunk.index] = bytes
        if (transfer.parts.any { it == null }) return null
        pending.remove(key)
        val completed = ByteArray(manifest.byteCount)
        transfer.parts.forEachIndexed { index, part -> requireNotNull(part).copyInto(completed, index * manifest.chunkBytes) }
        return manifest.asDomain(completed).also(::validateCanvasAsset)
    }

    fun forget(endpointId: String) {
        pending.keys.removeAll { it.first == endpointId }
    }

    fun clear() {
        pending.clear()
    }

    companion object {
        fun chunks(asset: CanvasAsset): List<CanvasAssetChunkRequest> {
            validateCanvasAsset(asset)
            val manifest = CanvasAssetManifestResponse.from(asset)
            return List(manifest.chunkCount) { index ->
                CanvasAssetChunkRequest(
                    asset.id,
                    index,
                    asset.bytes
                        .subList(
                            index * manifest.chunkBytes,
                            minOf(
                                asset.bytes.size,
                                (index + 1) * manifest.chunkBytes,
                            ),
                        ).toList(),
                )
            }
        }
    }

    private fun expire() {
        val now = nowMillis()
        pending.entries.removeAll { now - it.value.started >= TRANSFER_TTL_MILLIS }
    }

    private class Incoming(
        val manifest: CanvasAssetManifestResponse,
        val started: Long,
    ) {
        val parts = arrayOfNulls<ByteArray>(manifest.chunkCount)
    }
}

internal fun validateCanvasAsset(asset: CanvasAsset) {
    val bytes = asset.bytes.copyCanvasAssetBytes()
    require(canvasSha256(bytes) == asset.sha256) { "The asset digest does not match its bytes." }
    if (asset.kind == CanvasAssetKind.PHOTO) {
        require(canvasJpegDimensions(bytes) == (asset.width to asset.height)) { "The asset dimensions do not match its JPEG." }
    } else if (asset.mimeType == "application/pdf") {
        require(bytes.size >= PDF_SIGNATURE_LENGTH && bytes.copyOfRange(0, PDF_SIGNATURE_LENGTH).decodeToString() == "%PDF-") {
            "The asset is not a PDF."
        }
    }
}

private fun assetTransferClock(): () -> Long {
    val origin = TimeSource.Monotonic.markNow()
    return { origin.elapsedNow().inWholeMilliseconds }
}

private const val MIN_CHUNK_BYTES = 1024
private const val MAX_CHUNK_BYTES = 16 * MIN_CHUNK_BYTES
private const val MAX_ENDPOINT_LENGTH = 128
private const val MAX_TRANSFERS = 4
private const val MAX_TRANSFERS_PER_PEER = 2
private const val TRANSFER_TTL_MILLIS = 30_000
private const val PDF_SIGNATURE_LENGTH = 5
private const val MAX_LEGACY_ASSET_BYTES = 2 * 1024 * 1024
