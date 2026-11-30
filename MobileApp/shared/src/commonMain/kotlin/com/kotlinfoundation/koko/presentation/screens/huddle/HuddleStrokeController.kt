package com.kotlinfoundation.koko.presentation.screens.huddle

import com.benasher44.uuid.uuid4
import com.kotlinfoundation.koko.data.repository.DrawingSession
import com.kotlinfoundation.koko.domain.model.drawing.DrawingLimits
import com.kotlinfoundation.koko.domain.model.drawing.DrawingPoint
import com.kotlinfoundation.koko.domain.model.drawing.DrawingStroke
import com.kotlinfoundation.koko.domain.model.drawing.RoomConnectionStatus
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.TimeMark
import kotlin.time.TimeSource

/**
 * Owns the legacy board's ordered stroke queue and gesture generations within the ViewModel scope.
 * Only draft ink, pending previews and drawing errors are updated here; navigation stays with the owner.
 * This queue is separate from the rich canvas's bounded transient-preview protocol.
 */
internal class HuddleStrokeController(
    private val scope: CoroutineScope,
    private val repository: DrawingSession,
    private val input: MutableStateFlow<HuddleUiState>,
    private val canDraw: () -> Boolean,
    private val onError: (Throwable) -> Unit,
) {
    private val pendingStrokes = Channel<StrokeWork>(capacity = 64)
    private var drawingGeneration = 0L
    private var activeBoardGeneration: Long? = null
    private var lastSentAt: TimeMark? = null
    private var sendFailure: Throwable? = null

    /** Consumed once by the owner after its room and history observers have been launched. */
    suspend fun sendPendingStrokes() {
        for (work in pendingStrokes) {
            when (work) {
                is StrokeWork.Barrier -> {
                    val failure = sendFailure
                    sendFailure = null
                    if (failure == null) work.complete.complete(Unit) else work.complete.completeExceptionally(failure)
                }

                is StrokeWork.Send -> {
                    val (generation, boardGeneration, stroke) = work.stroke
                    if (generation == drawingGeneration && repository.state.value.status == RoomConnectionStatus.CONNECTED) {
                        repository.sendStroke(stroke, boardGeneration).onFailure {
                            sendFailure = it
                            onError(it)
                        }
                    }
                }
            }
        }
    }

    /** Drains completed legacy ink before a hosting transition seals its source checkpoint. */
    suspend fun flush() {
        finishStroke()
        val complete = CompletableDeferred<Unit>()
        pendingStrokes.send(StrokeWork.Barrier(complete))
        complete.await()
    }

    fun startStroke(point: DrawingPoint) {
        if (!canDraw()) return
        // The channel bounds pending samples; this bounds completed gestures and their previews
        // as well, so a slow peer cannot create an unbounded queue of suspended final sends.
        if (input.value.pendingPreviews.size >= MAX_PENDING_STROKES) {
            onError(IllegalStateException("Drawing is catching up. Wait for the shared canvas before adding more strokes."))
            return
        }
        val stroke =
            DrawingStroke(
                id = uuid4().toString(),
                authorId = repository.state.value.participantId,
                colorArgb = input.value.selectedColor,
                width = input.value.brushWidth,
                points = listOf(point),
            )
        activeBoardGeneration = repository.state.value.board.generation
        input.update { it.copy(draftStroke = stroke, actionError = null) }
        activeBoardGeneration?.let { boardGeneration ->
            pendingStrokes.trySend(StrokeWork.Send(PendingStroke(drawingGeneration, boardGeneration, stroke)))
            lastSentAt = TimeSource.Monotonic.markNow()
        }
    }

    fun appendPoint(point: DrawingPoint) {
        if (!canDraw()) return
        val previous = input.value.draftStroke
        if (previous == null || previous.points.last() == point) return
        if (previous.points.size >= DrawingLimits.MAX_POINTS_PER_STROKE) {
            finishStroke()
            startStroke(previous.points.last())
            appendPoint(point)
        } else {
            appendDraftPoint(previous, point)
        }
    }

    private fun appendDraftPoint(
        previous: DrawingStroke,
        point: DrawingPoint,
    ) {
        val stroke = previous.copy(points = previous.points + point)
        input.update { it.copy(draftStroke = stroke) }
        if (lastSentAt?.elapsedNow()?.let { it >= 40.milliseconds } != false) {
            activeBoardGeneration?.let { boardGeneration ->
                if (pendingStrokes.trySend(StrokeWork.Send(PendingStroke(drawingGeneration, boardGeneration, stroke))).isSuccess) {
                    lastSentAt = TimeSource.Monotonic.markNow()
                }
            }
        }
    }

    fun finishStroke() {
        val stroke = input.value.draftStroke ?: return
        val pending = PendingStroke(drawingGeneration, activeBoardGeneration ?: return, stroke)
        // UNDISPATCHED preserves final-update ordering even if a new gesture starts immediately.
        scope.launch(start = CoroutineStart.UNDISPATCHED) {
            pendingStrokes.send(StrokeWork.Send(pending))
        }
        input.update { it.copy(draftStroke = null, pendingPreviews = it.pendingPreviews + stroke) }
        activeBoardGeneration = null
        lastSentAt = null
    }

    fun discardDraft() {
        drawingGeneration += 1
        input.update { it.copy(draftStroke = null, pendingPreviews = emptyList()) }
        activeBoardGeneration = null
        lastSentAt = null
        sendFailure = null
    }

    /** Closes admission to the queue; the owning ViewModel scope cancels outstanding sends. */
    fun close() {
        pendingStrokes.close()
    }

    private data class PendingStroke(
        val generation: Long,
        val boardGeneration: Long,
        val stroke: DrawingStroke,
    )

    private sealed interface StrokeWork {
        data class Send(
            val stroke: PendingStroke,
        ) : StrokeWork

        data class Barrier(
            val complete: CompletableDeferred<Unit>,
        ) : StrokeWork
    }

    private companion object {
        const val MAX_PENDING_STROKES = 32
    }
}
