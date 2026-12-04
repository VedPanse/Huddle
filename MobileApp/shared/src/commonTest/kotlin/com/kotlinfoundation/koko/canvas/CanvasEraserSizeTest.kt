package com.kotlinfoundation.koko.canvas

import com.kotlinfoundation.koko.domain.model.canvas.CanvasBounds
import com.kotlinfoundation.koko.domain.model.canvas.CanvasCommand
import com.kotlinfoundation.koko.domain.model.canvas.CanvasContent
import com.kotlinfoundation.koko.domain.model.canvas.CanvasDocument
import com.kotlinfoundation.koko.domain.model.canvas.CanvasElement
import com.kotlinfoundation.koko.domain.model.canvas.CanvasPoint
import com.kotlinfoundation.koko.presentation.components.canvas.CanvasEditorController
import com.kotlinfoundation.koko.presentation.screens.canvasworkspace.CanvasEraserSize
import com.kotlinfoundation.koko.presentation.screens.canvasworkspace.CanvasTool
import com.kotlinfoundation.koko.presentation.screens.canvasworkspace.CanvasWorkspaceEffect
import com.kotlinfoundation.koko.presentation.screens.canvasworkspace.CanvasWorkspaceSharedState
import com.kotlinfoundation.koko.presentation.screens.canvasworkspace.CanvasWorkspaceUiEvent
import kotlin.test.Test
import kotlin.test.assertIs
import kotlin.test.assertTrue

class CanvasEraserSizeTest {
    @Test
    fun pixelEraserReachesInkWithinTheSelectedRadius() {
        val ink = CanvasContent.Ink(listOf(CanvasPoint(0.0, 0.0), CanvasPoint(1.0, 0.0)), 0xFFFFFFFF, 1.0)
        assertTrue(eraseAt(ink, CanvasTool.PIXEL_ERASER, CanvasEraserSize.SMALL).isEmpty())
        assertIs<CanvasCommand.Update>(eraseAt(ink, CanvasTool.PIXEL_ERASER, CanvasEraserSize.EXTRA_LARGE).single())
    }

    @Test
    fun objectEraserDeletesWhenTheFootprintTouchesANoteEdge() {
        val note = CanvasContent.Note("Studio")
        assertTrue(eraseAt(note, CanvasTool.ERASER, CanvasEraserSize.SMALL).isEmpty())
        assertIs<CanvasCommand.Delete>(eraseAt(note, CanvasTool.ERASER, CanvasEraserSize.EXTRA_LARGE).single())
    }

    private fun eraseAt(
        content: CanvasContent,
        tool: CanvasTool,
        size: CanvasEraserSize,
    ): List<CanvasCommand> {
        val element = CanvasElement("target", "artist", CanvasBounds(0.0, 0.0, 200.0, 20.0), content)
        val commands = mutableListOf<CanvasCommand>()
        val editor = CanvasEditorController { if (it is CanvasWorkspaceEffect.Commit) commands.add(it.command) }
        editor.updateShared(
            CanvasWorkspaceSharedState(userId = "artist", isConnected = true, document = CanvasDocument(elements = listOf(element))),
        )
        editor.onUiEvent(CanvasWorkspaceUiEvent.ToolSelected(tool))
        editor.onUiEvent(CanvasWorkspaceUiEvent.EraserSizeSelected(size))
        val zoom = editor.uiState.value.viewport.zoom
        editor.onUiEvent(CanvasWorkspaceUiEvent.PointerDown(CanvasPoint(100.0, -20.0 / zoom)))
        editor.onUiEvent(CanvasWorkspaceUiEvent.PointerUp)
        return commands
    }
}
