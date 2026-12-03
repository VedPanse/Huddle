package com.kotlinfoundation.koko.data.source.nearby

import com.benasher44.uuid.uuid4
import com.kotlinfoundation.koko.data.source.local.canvas.CanvasDocumentCodec
import com.kotlinfoundation.koko.domain.canvas.CanvasHost
import com.kotlinfoundation.koko.domain.model.canvas.CanvasCommand
import com.kotlinfoundation.koko.domain.model.canvas.CanvasDocument
import com.kotlinfoundation.koko.domain.model.canvas.CanvasIntentRejection
import com.kotlinfoundation.koko.domain.model.canvas.CanvasOperation
import com.kotlinfoundation.koko.domain.model.drawing.requireValidDrawingId
import kotlinx.coroutines.flow.MutableStateFlow

/** Mutex-confined, bounded correlation. Unknown or evicted outcomes stay uncertain rather than rolling back unrelated input. */
internal class CanvasOperationFeedback(
    private val state: MutableStateFlow<CanvasLiveState>,
) {
    private var binding: Pair<String, Long>? = null
    private val pending = linkedMapOf<String, String>()

    suspend fun submit(
        command: CanvasCommand,
        intentId: String?,
        room: CanvasRoomContext,
        apply: suspend (CanvasOperation, String) -> Unit,
        send: suspend (String, CanvasWireMessage) -> Unit,
    ) {
        check(room.activityId.isNotEmpty() && state.value.ready) { "Refresh the canvas before editing." }
        val operation = CanvasOperation(uuid4().toString(), state.value.document.generation, command)
        remember(operation, intentId)
        if (room.isHost) {
            apply(operation, room.selfId)
        } else {
            send(requireNotNull(room.hostEndpoint), CanvasOperationRequest(room.activityId, CanvasDocumentCodec.encodeOperation(operation)))
        }
    }

    fun remember(
        operation: CanvasOperation,
        intentId: String?,
    ) {
        synchronize()
        if (intentId == null) return
        requireValidDrawingId(intentId)
        pending[operation.id] = intentId
        while (pending.size > MAX_PENDING) pending.remove(pending.keys.first())
    }

    fun accepted(operationId: String) {
        synchronize()
        pending.remove(operationId)
    }

    fun reject(
        operationId: String,
        message: String,
    ) {
        synchronize()
        val intent = pending.remove(operationId) ?: return
        val document = state.value.document
        val rejected = CanvasIntentRejection(operationId, intent, document.id, document.generation, message)
        state.value = state.value.copy(rejectedIntents = (state.value.rejectedIntents + rejected).takeLast(MAX_PENDING))
    }

    fun synchronize() {
        val document = state.value.document
        val next = document.id to document.generation
        if (binding != next) clear()
        binding = next
    }

    fun clear() {
        pending.clear()
        binding = null
        if (state.value.rejectedIntents.isNotEmpty()) state.value = state.value.copy(rejectedIntents = emptyList())
    }

    private companion object {
        const val MAX_PENDING = 128
    }
}

/** Only failures from the pure host validation stage are definitive; persistence and delivery remain ambiguous. */
internal class CanvasCommandRejected(
    cause: IllegalArgumentException,
) : IllegalArgumentException(cause.message, cause)

internal fun CanvasHost.applyValidated(
    operation: CanvasOperation,
    actor: String,
    nowMillis: Long,
    onRejected: (String) -> Unit = {},
): CanvasDocument =
    try {
        apply(operation, actor, nowMillis)
    } catch (error: IllegalArgumentException) {
        onRejected(error.message ?: "This edit could not be applied.")
        throw CanvasCommandRejected(error)
    }
