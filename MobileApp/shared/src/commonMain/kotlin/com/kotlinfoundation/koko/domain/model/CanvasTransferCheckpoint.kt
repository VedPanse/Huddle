package com.kotlinfoundation.koko.domain.model

import com.kotlinfoundation.koko.domain.model.drawing.requireValidDrawingId

/** Persisted consent identifies a resource, never a native endpoint, credential or reusable packet nonce. */
data class CanvasTransferCheckpoint(
    val id: String,
    val scope: CanvasTransferScope,
    val resource: CanvasTransferResource,
    val sourcePeerId: String?,
    val receivedBytes: Int,
    val createdAtEpochMillis: Long,
    val updatedAtEpochMillis: Long,
) {
    init {
        requireValidDrawingId(id)
        sourcePeerId?.let(::requireValidDrawingId)
        require(receivedBytes in 0..resource.byteCount) { "Invalid saved transfer offset." }
        require(receivedBytes == resource.byteCount || receivedBytes % CanvasTransferLimits.CHUNK_BYTES == 0) {
            "Invalid saved transfer chunk boundary."
        }
        require(receivedBytes == 0 || (resource.sha256 != null && sourcePeerId != null)) { "The saved transfer has no pinned source." }
        require(createdAtEpochMillis in 0..updatedAtEpochMillis) { "Invalid saved transfer dates." }
    }
}

/** Fresh explicit admission must reproduce this entire binding before saved consent can authorize a request. */
data class CanvasTransferScope(
    val ownerProfileId: String,
    val activityId: String,
    val documentId: String,
    val generation: Long,
    val hostProfileId: String,
) {
    init {
        listOf(ownerProfileId, activityId, documentId, hostProfileId).forEach(::requireValidDrawingId)
        require(generation >= 0) { "Invalid saved transfer generation." }
    }
}

/** The admitted offer pins SHA-256 before any chunk is persisted; a new file needs its own explicit intent. */
data class CanvasTransferResource(
    val assetId: String,
    val name: String,
    val mimeType: String,
    val byteCount: Int,
    val sha256: String? = null,
) {
    init {
        require(byteCount in 1..CanvasAssetLimits.MAX_FILE_BYTES) { "Invalid saved file size." }
        CanvasAsset(assetId, name, mimeType, 0, 0, sha256 ?: EMPTY_TRANSFER_HASH, listOf(0), CanvasAssetKind.FILE)
    }

    /** A card has no digest; a pinned offer must preserve any previously accepted digest. */
    fun matches(other: CanvasTransferResource): Boolean =
        assetId == other.assetId && name == other.name && mimeType == other.mimeType && byteCount == other.byteCount &&
            (sha256 == null || other.sha256 == null || sha256 == other.sha256)
}

object CanvasTransferLimits {
    const val CHUNK_BYTES = 16 * 1024
    const val MAX_PENDING = 2
    const val MAX_RESERVED_BYTES = CanvasAssetLimits.MAX_FILE_BYTES
}

private const val EMPTY_TRANSFER_HASH = "0000000000000000000000000000000000000000000000000000000000000000"
