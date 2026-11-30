package com.kotlinfoundation.koko.domain.model

/** Ephemeral file progress. Partial bytes never enter a document or the display-photo cache. */
data class CanvasAssetTransferProgress(
    val assetId: String,
    val receivedBytes: Int,
    val totalBytes: Int,
    val status: CanvasAssetTransferStatus,
    val error: String? = null,
) {
    init {
        require(totalBytes in 1..CanvasAssetLimits.MAX_FILE_BYTES && receivedBytes in 0..totalBytes)
        require(error == null || error.length <= MAX_TRANSFER_ERROR_LENGTH)
    }
}

enum class CanvasAssetTransferStatus { RECEIVING, VERIFYING, PAUSED, COMPLETE, FAILED }

private const val MAX_TRANSFER_ERROR_LENGTH = 200
