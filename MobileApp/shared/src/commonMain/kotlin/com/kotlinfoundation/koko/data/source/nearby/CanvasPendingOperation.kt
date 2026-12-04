package com.kotlinfoundation.koko.data.source.nearby

import com.kotlinfoundation.koko.domain.model.canvas.CanvasDocument
import com.kotlinfoundation.koko.domain.model.canvas.CanvasOperationReceipt
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Deferred

/** Ephemeral confirmation handle; no native delivery result implies canonical host acceptance. */
internal data class CanvasPendingOperation(
    val operationId: String,
    val receipt: Deferred<CanvasOperationReceipt>,
)

/** A local non-replicated authority has already accepted this exact revision before returning its handle. */
internal fun confirmedCanvasOperation(
    operationId: String,
    document: CanvasDocument,
): CanvasPendingOperation =
    CanvasPendingOperation(
        operationId,
        CompletableDeferred(CanvasOperationReceipt(operationId, document.generation, document.revision)),
    )
