package com.kotlinfoundation.koko.domain.model.canvas

/** The admitted host's canonical outcome; native transport delivery alone is not acceptance. */
data class CanvasOperationReceipt(
    val operationId: String,
    val generation: Long,
    val revision: Long,
    val error: String? = null,
    val definitiveRejection: Boolean = false,
) {
    init {
        requireCanvasId(operationId)
        require(generation in 0..revision) { "Invalid canonical operation receipt." }
        require(error == null || (error.isNotBlank() && error.length <= MAX_RECEIPT_ERROR_LENGTH)) { "Invalid operation receipt error." }
        require(!definitiveRejection || error != null) { "An accepted edit cannot be a definitive rejection." }
    }

    val accepted: Boolean get() = error == null
}

private const val MAX_RECEIPT_ERROR_LENGTH = 200
