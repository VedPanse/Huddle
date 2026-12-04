package com.kotlinfoundation.koko.canvas

import com.kotlinfoundation.koko.domain.model.canvas.CanvasCommand
import com.kotlinfoundation.koko.domain.model.canvas.CanvasContent
import com.kotlinfoundation.koko.domain.model.canvas.CanvasPoint
import com.kotlinfoundation.koko.presentation.components.canvas.CanvasEditorController
import com.kotlinfoundation.koko.presentation.screens.canvasworkspace.CanvasTool
import com.kotlinfoundation.koko.presentation.screens.canvasworkspace.CanvasWorkspaceEffect
import com.kotlinfoundation.koko.presentation.screens.canvasworkspace.CanvasWorkspaceSharedState
import com.kotlinfoundation.koko.presentation.screens.canvasworkspace.CanvasWorkspaceUiEvent
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class CanvasInkGestureWorkTest {
    @Test
    fun `doubling local samples adds only bounded preview work and final ink keeps original precision`() {
        val small = gestureWork(512)
        val medium = gestureWork(1024)
        val large = gestureWork(2048)
        assertTrue(medium - small <= 16 * 512)
        assertTrue(large - medium <= 16 * 1024)
    }

    @Test
    fun `cancel navigation and tool changes discard local ink without publishing a completed stroke`() {
        val cancellations =
            listOf(
                CanvasWorkspaceUiEvent.CancelGesture,
                CanvasWorkspaceUiEvent.ToolSelected(CanvasTool.SELECT),
                CanvasWorkspaceUiEvent.Navigate(zoomFactor = 1.5),
                CanvasWorkspaceUiEvent.SizeChanged(500.0, 800.0),
                CanvasWorkspaceUiEvent.ReplayPositionChanged(0),
            )
        cancellations.forEach { event ->
            val effects = mutableListOf<CanvasWorkspaceEffect>()
            val editor = CanvasEditorController(effects::add)
            editor.onUiEvent(CanvasWorkspaceUiEvent.PointerDown(CanvasPoint(-20.0, 30.0)))
            editor.onUiEvent(CanvasWorkspaceUiEvent.PointerMoved(CanvasPoint(70.0, 80.0)))
            assertNotNull(editor.uiState.value.inkDraft)
            editor.onUiEvent(event)
            editor.onUiEvent(CanvasWorkspaceUiEvent.PointerUp)
            assertNull(editor.uiState.value.inkDraft)
            assertTrue(effects.none { it is CanvasWorkspaceEffect.Commit })
            assertNull(effects.filterIsInstance<CanvasWorkspaceEffect.InkPreview>().last().element)
        }
    }

    private fun gestureWork(count: Int): Int {
        val expected = List(count) { CanvasPoint(it * 1.23456789 - 200.123456789, (it % 31) * 0.987654321 - 10.0) }
        var previewWork = 0
        var command: CanvasCommand.Add? = null
        val editor =
            CanvasEditorController { effect ->
                if (effect is CanvasWorkspaceEffect.InkPreview) {
                    val preview = effect.element?.content as? CanvasContent.Ink
                    assertTrue((preview?.points?.size ?: 0) <= 16)
                    previewWork += preview?.points?.size ?: 0
                }
                if (effect is CanvasWorkspaceEffect.Commit) command = assertIs<CanvasCommand.Add>(effect.command)
            }
        editor.updateShared(CanvasWorkspaceSharedState(userId = "host", isConnected = true))
        editor.onUiEvent(CanvasWorkspaceUiEvent.WidthSelected(5.25))
        editor.onUiEvent(CanvasWorkspaceUiEvent.ColorSelected(0xFF123456))
        editor.onUiEvent(CanvasWorkspaceUiEvent.PointerDown(expected.first()))
        expected.drop(1).forEach { editor.onUiEvent(CanvasWorkspaceUiEvent.PointerMoved(it)) }
        assertNull(command)
        assertEquals(expected, assertNotNull(editor.uiState.value.inkDraft).points)
        editor.pauseInput(true)
        val element = assertNotNull(command).element
        val ink = assertIs<CanvasContent.Ink>(element.content)
        assertEquals(expected.size, ink.points.size)
        assertEquals(5.25, ink.width)
        assertEquals(0xFF123456, ink.colorArgb)
        expected.zip(ink.points).forEach { (original, normalized) ->
            val actual = element.bounds.world(normalized)
            assertEquals(original.x, actual.x, 0.000000001)
            assertEquals(original.y, actual.y, 0.000000001)
        }
        assertNull(editor.uiState.value.inkDraft)
        assertTrue(
            editor.uiState.value.optimistic.values
                .any { it?.id == element.id },
        )
        return previewWork
    }
}
