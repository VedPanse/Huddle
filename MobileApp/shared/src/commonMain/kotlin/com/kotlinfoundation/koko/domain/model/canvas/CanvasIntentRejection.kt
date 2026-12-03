package com.kotlinfoundation.koko.domain.model.canvas

/** A definitive host validation failure, bound to one local emission rather than an error message or desired value. */
data class CanvasIntentRejection(
    val operationId: String,
    val intentId: String,
    val documentId: String,
    val generation: Long,
    val message: String,
)
