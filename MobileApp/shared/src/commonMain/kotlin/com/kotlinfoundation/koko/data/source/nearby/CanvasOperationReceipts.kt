package com.kotlinfoundation.koko.data.source.nearby

import com.kotlinfoundation.koko.domain.model.canvas.CanvasOperation
import com.kotlinfoundation.koko.domain.model.canvas.CanvasOperationReceipt
import com.kotlinfoundation.koko.domain.model.drawing.requireValidDrawingId
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Deferred

/**
 * A bounded, mutex-confined tracker. Callers begin/forget inside the bridge lock, but await outside it.
 * Receipt delivery is accepted only after the receiver independently validates the current host.
 */
internal class CanvasOperationReceipts {
    private val pending = mutableMapOf<String, Pending>()
    private var context: Pair<String, Long>? = null

    fun begin(
        activityId: String,
        operationId: String,
        generation: Long,
    ): Deferred<CanvasOperationReceipt> {
        requireValidDrawingId(activityId)
        requireValidDrawingId(operationId)
        require(generation >= 0)
        val next = activityId to generation
        if (context != next) clear()
        context = next
        require(operationId !in pending) { "This operation already awaits host confirmation." }
        check(pending.size < MAX_PENDING_RECEIPTS) { "Too many operations await host confirmation." }
        val receipt = CompletableDeferred<CanvasOperationReceipt>()
        pending[operationId] = Pending(activityId, generation, receipt)
        return receipt
    }

    /** Every failed/cancelled native send releases its bounded receipt before propagating the failure. */
    @Suppress("TooGenericExceptionCaught")
    suspend fun send(
        activityId: String,
        operation: CanvasOperation,
        deliver: suspend () -> Unit,
    ): CanvasPendingOperation {
        val receipt = begin(activityId, operation.id, operation.generation)
        return try {
            deliver()
            CanvasPendingOperation(operation.id, receipt)
        } catch (error: Exception) {
            forget(operation.id)
            throw error
        }
    }

    fun complete(packet: CanvasOperationAckResponse): Boolean {
        val request = pending[packet.operationId]
        if (request == null || !matches(packet, request)) return false
        pending.remove(packet.operationId)
        request.receipt.complete(CanvasOperationReceipt(packet.operationId, packet.generation, packet.revision, packet.error))
        return true
    }

    private fun matches(
        packet: CanvasOperationAckResponse,
        request: Pending,
    ): Boolean {
        val sameGeneration = packet.generation == request.generation
        val clearedGeneration = request.generation < Long.MAX_VALUE && packet.generation == request.generation + 1
        return packet.activityId == request.activityId && packet.requestGeneration == request.generation &&
            packet.generation >= 0 && packet.revision >= packet.generation &&
            (packet.error == null || (packet.error.isNotBlank() && packet.error.length <= MAX_RECEIPT_ERROR_LENGTH)) &&
            (packet.error != null || sameGeneration || clearedGeneration)
    }

    /** Cancelling or timing out one request cannot complete a later retry under another ID. */
    fun forget(operationId: String) {
        pending.remove(operationId)?.receipt?.cancel(CancellationException("The host confirmation was cancelled."))
    }

    /** A canonical Clear invalidates other operations while its own acknowledgement may still follow. */
    fun clearExcept(operationId: String) {
        pending.keys.filter { it != operationId }.forEach(::forget)
        if (pending.isEmpty()) context = null
    }

    /** Session teardown, role handoff and a replacement document invalidate all outstanding requests. */
    fun clear() {
        pending.values.forEach { it.receipt.cancel(CancellationException("The admitted canvas changed before host confirmation.")) }
        pending.clear()
        context = null
    }

    private class Pending(
        val activityId: String,
        val generation: Long,
        val receipt: CompletableDeferred<CanvasOperationReceipt>,
    )
}

private const val MAX_PENDING_RECEIPTS = 16
private const val MAX_RECEIPT_ERROR_LENGTH = 200
