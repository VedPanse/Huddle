package com.kotlinfoundation.koko.data.source.nearby

import com.kotlinfoundation.koko.domain.model.CanvasAsset
import com.kotlinfoundation.koko.domain.model.CanvasAssetKind
import com.kotlinfoundation.koko.domain.model.CanvasAssetLimits
import com.kotlinfoundation.koko.domain.model.CanvasTransferLimits
import com.kotlinfoundation.koko.domain.model.ownedCanvasAssetBytes
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/** Only metadata is offered; a receiver explicitly pulls bounded chunks after validating its intent. */
@Serializable
data class CanvasFileManifestResponse(
    @SerialName("asset_id") val assetId: String,
    @SerialName("name") val name: String,
    @SerialName("mime_type") val mimeType: String,
    @SerialName("sha256") val sha256: String,
    @SerialName("byte_count") val byteCount: Int,
) {
    init {
        require(byteCount in 1..CanvasAssetLimits.MAX_FILE_BYTES) { "The shared file is too large." }
        CanvasAsset(assetId, name, mimeType, 0, 0, sha256, listOf(0), CanvasAssetKind.FILE)
    }

    internal fun asAsset(bytes: ByteArray): CanvasAsset =
        CanvasAsset(assetId, name, mimeType, 0, 0, sha256, ownedCanvasAssetBytes(bytes), CanvasAssetKind.FILE)

    companion object {
        fun from(asset: CanvasAsset): CanvasFileManifestResponse {
            require(asset.kind == CanvasAssetKind.FILE)
            return CanvasFileManifestResponse(asset.id, asset.name, asset.mimeType, asset.sha256, asset.bytes.size)
        }
    }
}

@Serializable
@SerialName("canvas_file_request")
data class CanvasFileRequest(
    @SerialName("activity_id") override val activityId: String,
    @SerialName("transfer_id") val transferId: String,
    @SerialName("asset_id") val assetId: String,
    @SerialName("generation") val generation: Long,
) : CanvasWireMessage

@Serializable
@SerialName("canvas_file_offer")
data class CanvasFileOfferResponse(
    @SerialName("activity_id") override val activityId: String,
    @SerialName("transfer_id") val transferId: String,
    @SerialName("generation") val generation: Long,
    @SerialName("manifest") val manifest: CanvasFileManifestResponse,
    @SerialName("upload") val upload: Boolean = false,
) : CanvasWireMessage

@Serializable
@SerialName("canvas_file_chunk_request")
data class CanvasFileChunkRequest(
    @SerialName("activity_id") override val activityId: String,
    @SerialName("transfer_id") val transferId: String,
    @SerialName("asset_id") val assetId: String,
    @SerialName("generation") val generation: Long,
    @SerialName("offset") val offset: Int,
) : CanvasWireMessage

/** Metadata for one chunk on the existing fair bulk lane; never describes an entire-file blob. */
@Serializable
internal data class CanvasFileChunkMetadataResponse(
    @SerialName("transfer_id") val transferId: String,
    @SerialName("asset_id") val assetId: String,
    @SerialName("generation") val generation: Long,
    @SerialName("offset") val offset: Int,
)

@Serializable
@SerialName("canvas_file_cancel")
data class CanvasFileCancelRequest(
    @SerialName("activity_id") override val activityId: String,
    @SerialName("transfer_id") val transferId: String,
    @SerialName("asset_id") val assetId: String,
    @SerialName("generation") val generation: Long,
) : CanvasWireMessage

@Serializable
@SerialName("canvas_file_complete")
data class CanvasFileCompleteResponse(
    @SerialName("activity_id") override val activityId: String,
    @SerialName("transfer_id") val transferId: String,
    @SerialName("asset_id") val assetId: String,
    @SerialName("generation") val generation: Long,
) : CanvasWireMessage

@Serializable
@SerialName("canvas_file_failure")
data class CanvasFileFailureResponse(
    @SerialName("activity_id") override val activityId: String,
    @SerialName("transfer_id") val transferId: String,
    @SerialName("asset_id") val assetId: String,
    @SerialName("generation") val generation: Long,
    @SerialName("message") val message: String,
    @SerialName("waiting_for_asset") val waitingForAsset: Boolean = false,
) : CanvasWireMessage

internal const val FILE_CHUNK_BYTES = CanvasTransferLimits.CHUNK_BYTES
