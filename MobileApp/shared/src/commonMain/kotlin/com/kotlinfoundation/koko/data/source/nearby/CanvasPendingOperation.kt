package com.kotlinfoundation.koko.data.source.nearby

import com.kotlinfoundation.koko.domain.model.canvas.CanvasOperationReceipt
import kotlinx.coroutines.Deferred

/** Ephemeral confirmation handle; no native delivery result implies canonical host acceptance. */
internal data class CanvasPendingOperation(
    val operationId: String,
    val receipt: Deferred<CanvasOperationReceipt>,
)
