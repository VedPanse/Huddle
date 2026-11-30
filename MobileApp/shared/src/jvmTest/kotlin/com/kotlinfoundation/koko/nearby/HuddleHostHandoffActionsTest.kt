package com.kotlinfoundation.koko.nearby

import com.kotlinfoundation.koko.data.BackgroundExecutor
import com.kotlinfoundation.koko.data.repository.CanvasStorageRepository
import com.kotlinfoundation.koko.data.repository.DrawingSession
import com.kotlinfoundation.koko.data.source.local.canvas.CanvasDocumentCodec
import com.kotlinfoundation.koko.data.source.local.dao.CanvasSavedWorkDao
import com.kotlinfoundation.koko.data.source.local.entity.CanvasSavedWorkEntity
import com.kotlinfoundation.koko.domain.model.canvas.CanvasContent
import com.kotlinfoundation.koko.domain.model.canvas.CanvasPoint
import com.kotlinfoundation.koko.domain.model.drawing.DrawingPoint
import com.kotlinfoundation.koko.domain.model.drawing.DrawingStroke
import com.kotlinfoundation.koko.presentation.canvas.HuddleCanvasRuntime
import com.kotlinfoundation.koko.presentation.screens.canvasworkspace.CanvasHostHandoffUiEvent
import com.kotlinfoundation.koko.presentation.screens.canvasworkspace.CanvasWorkspaceUiEvent
import com.kotlinfoundation.koko.presentation.screens.huddle.HuddleHostHandoffActions
import com.kotlinfoundation.koko.presentation.screens.huddle.HuddleStage
import com.kotlinfoundation.koko.presentation.screens.huddle.HuddleStrokeController
import com.kotlinfoundation.koko.presentation.screens.huddle.HuddleUiState
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

@OptIn(ExperimentalCoroutinesApi::class)
class HuddleHostHandoffActionsTest {
    @Test
    fun `source offer waits for final legacy ink rich gesture effects and the durable sealed checkpoint`() =
        runTest {
            val room = HandoffTestRoom(this)
            val legacyGate = ActionGate()
            val checkpointGate = ActionGate()
            val dao = GatedHandoffWorkDao(checkpointGate)
            val storage = CanvasStorageRepository(dao, BackgroundExecutor(StandardTestDispatcher(testScheduler), reportError = {}))
            val errors = mutableListOf<Throwable>()
            room.open()
            val runtime =
                HuddleCanvasRuntime(
                    backgroundScope,
                    room.host.repository,
                    room.host.repository,
                    storage,
                    room.host.assets,
                    errors::add,
                    {},
                    {},
                )
            val input = MutableStateFlow(HuddleUiState(stage = HuddleStage.CANVAS, room = room.host.repository.state.value))
            val legacy = GatedStrokeSession(room.host.repository, legacyGate)
            val strokes = HuddleStrokeController(backgroundScope, legacy, input, { !runtime.uiState.value.inputPaused }, errors::add)
            val actions = HuddleHostHandoffActions(backgroundScope, room.host.repository, runtime, strokes, {}, errors::add)
            backgroundScope.launch { strokes.sendPendingStrokes() }
            try {
                runCurrent()
                assertTrue(runtime.uiState.value.canEdit)
                strokes.startStroke(DrawingPoint(0.1f, 0.2f))
                strokes.appendPoint(DrawingPoint(0.4f, 0.6f))
                runtime.onUiEvent(CanvasWorkspaceUiEvent.PointerDown(CanvasPoint(100.0, 100.0)))
                runtime.onUiEvent(CanvasWorkspaceUiEvent.PointerMoved(CanvasPoint(180.0, 150.0)))
                actions.handle(CanvasHostHandoffUiEvent.Request(room.successor.id))
                runCurrent()
                assertTrue(legacyGate.entered.isCompleted)
                assertTrue(runtime.uiState.value.inputPaused)
                assertNull(room.host.repository.peopleState.value.hostHandoff)
                legacyGate.release.complete(Unit)
                runCurrent()
                assertSealedInkBeforeOffer(room, checkpointGate)
                checkpointGate.release.complete(Unit)
                runCurrent()
                assertNotNull(room.successor.repository.peopleState.value.hostHandoff)
                val saved = storage.get(room.host.repository.canvasState.value.document.id).getOrThrow()
                assertEquals(room.host.repository.canvasState.value.document, CanvasDocumentCodec.decode(assertNotNull(saved).documentJson))
                assertNull(input.value.draftStroke)
                assertTrue(errors.isEmpty())
            } finally {
                legacyGate.release.complete(Unit)
                checkpointGate.release.complete(Unit)
                strokes.close()
                runtime.close()
                runCurrent()
                room.close()
            }
        }

    @Test
    fun `a failed preflight request releases the runtime pause without creating a transaction`() =
        runTest {
            val room = HandoffTestRoom(this)
            val errors = mutableListOf<Throwable>()
            room.open()
            val runtime =
                HuddleCanvasRuntime(
                    backgroundScope,
                    room.host.repository,
                    room.host.repository,
                    null,
                    room.host.assets,
                    errors::add,
                    {},
                    {},
                )
            val input = MutableStateFlow(HuddleUiState(stage = HuddleStage.CANVAS, room = room.host.repository.state.value))
            val strokes = HuddleStrokeController(backgroundScope, room.host.repository, input, { true }, errors::add)
            val actions = HuddleHostHandoffActions(backgroundScope, room.host.repository, runtime, strokes, {}, errors::add)
            backgroundScope.launch { strokes.sendPendingStrokes() }
            try {
                runCurrent()
                actions.handle(CanvasHostHandoffUiEvent.Request("not-admitted"))
                runCurrent()
                assertFalse(runtime.uiState.value.inputPaused)
                assertTrue(runtime.uiState.value.canEdit)
                assertNull(room.host.repository.peopleState.value.hostHandoff)
                assertEquals(1, errors.size)
            } finally {
                strokes.close()
                runtime.close()
                runCurrent()
                room.close()
            }
        }

    private fun assertSealedInkBeforeOffer(
        room: HandoffTestRoom,
        checkpointGate: ActionGate,
    ) {
        assertEquals(
            2,
            room.host.repository.state.value.board.strokes
                .single()
                .points.size,
        )
        assertTrue(checkpointGate.entered.isCompleted)
        assertNull(room.host.repository.peopleState.value.hostHandoff)
        val rich =
            room.host.repository.canvasState.value.document.elements
                .last()
                .content as CanvasContent.Ink
        assertEquals(2, rich.points.size)
    }
}

private class ActionGate {
    val entered = CompletableDeferred<Unit>()
    val release = CompletableDeferred<Unit>()

    suspend fun await() {
        entered.complete(Unit)
        release.await()
    }
}

private class GatedStrokeSession(
    private val actual: DrawingSession,
    private val gate: ActionGate,
) : DrawingSession by actual {
    override suspend fun sendStroke(
        stroke: DrawingStroke,
        boardGeneration: Long,
    ): Result<Unit> {
        gate.await()
        return actual.sendStroke(stroke, boardGeneration)
    }
}

private class GatedHandoffWorkDao(
    private val gate: ActionGate,
    private val actual: CanvasSavedWorkDao = RuntimeCanvasWorkDao(),
) : CanvasSavedWorkDao by actual {
    override suspend fun upsert(entity: CanvasSavedWorkEntity) {
        gate.await()
        actual.upsert(entity)
    }
}
