package com.kotlinfoundation.koko.domain.model

import com.kotlinfoundation.koko.domain.model.drawing.requireValidDrawingId

/** One bounded durable chunk; its checkpoint supplies the total length and contiguous offset. */
data class CanvasTransferChunk(
    val checkpointId: String,
    val offset: Int,
    val bytes: List<Byte>,
    val sha256: String,
) {
    init {
        requireValidDrawingId(checkpointId)
        require(offset >= 0 && offset % CanvasTransferLimits.CHUNK_BYTES == 0) { "Invalid stored chunk offset." }
        require(bytes.size in 1..CanvasTransferLimits.CHUNK_BYTES) { "Invalid stored chunk length." }
        require(sha256.length == CanvasAssetLimits.SHA256_HEX_LENGTH && sha256.all { it in '0'..'9' || it in 'a'..'f' }) {
            "Invalid stored chunk digest."
        }
    }
}
