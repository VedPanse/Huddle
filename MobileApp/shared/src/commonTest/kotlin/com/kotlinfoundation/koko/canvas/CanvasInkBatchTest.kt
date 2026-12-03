package com.kotlinfoundation.koko.canvas

import com.kotlinfoundation.koko.domain.model.canvas.CanvasCommand
import com.kotlinfoundation.koko.domain.model.canvas.CanvasContent
import com.kotlinfoundation.koko.domain.model.canvas.CanvasInkPhase
import com.kotlinfoundation.koko.domain.model.canvas.CanvasPoint
import com.kotlinfoundation.koko.presentation.components.canvas.CanvasEditorController
import com.kotlinfoundation.koko.presentation.screens.canvasworkspace.CanvasWorkspaceEffect
import com.kotlinfoundation.koko.presentation.screens.canvasworkspace.CanvasWorkspaceUiEvent
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNotNull

class CanvasInkBatchTest {
    @Test
    fun `a coalesced batch publishes one local draft and retains its final canonical precision`() {
        val effects = mutableListOf<CanvasWorkspaceEffect>()
        val editor = CanvasEditorController(effects::add)
        val points = List(128) { CanvasPoint(it * 1.23456789, (it % 11) * 2.987654321) }
        editor.onUiEvent(CanvasWorkspaceUiEvent.PointerDown(points.first()))
        editor.onUiEvent(CanvasWorkspaceUiEvent.PointerSamples(points.drop(1)))
        assertEquals(points, assertNotNull(editor.uiState.value.inkDraft).points)
        val updates = effects.filterIsInstance<CanvasWorkspaceEffect.InkPreview>()
        assertEquals(2, updates.size)
        editor.onUiEvent(CanvasWorkspaceUiEvent.PointerUp)
        val finished = assertNotNull(effects.filterIsInstance<CanvasWorkspaceEffect.InkPreview>().last().emission)
        assertEquals(CanvasInkPhase.FINISHED, finished.phase)
        assertEquals(2L, finished.sequence)
        val added = assertIs<CanvasCommand.Add>(effects.filterIsInstance<CanvasWorkspaceEffect.Commit>().single().command).element
        val ink = assertIs<CanvasContent.Ink>(added.content)
        points.zip(ink.points).forEach { (expected, normalized) ->
            val actual = added.bounds.world(normalized)
            assertEquals(expected.x, actual.x, 0.000000001)
            assertEquals(expected.y, actual.y, 0.000000001)
        }
    }

    @Test
    fun `cancellation emits a terminal distinct from successful completion`() {
        val effects = mutableListOf<CanvasWorkspaceEffect>()
        val editor = CanvasEditorController(effects::add)
        editor.onUiEvent(CanvasWorkspaceUiEvent.PointerDown(CanvasPoint(0.0, 0.0)))
        editor.onUiEvent(CanvasWorkspaceUiEvent.CancelGesture)
        val terminal = assertNotNull(effects.filterIsInstance<CanvasWorkspaceEffect.InkPreview>().last().emission)
        assertEquals(CanvasInkPhase.CANCELLED, terminal.phase)
        assertEquals(0, effects.filterIsInstance<CanvasWorkspaceEffect.Commit>().size)
    }
}
