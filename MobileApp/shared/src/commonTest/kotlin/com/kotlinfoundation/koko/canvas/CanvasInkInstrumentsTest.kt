package com.kotlinfoundation.koko.canvas

import com.kotlinfoundation.koko.data.source.local.canvas.CanvasDocumentCodec
import com.kotlinfoundation.koko.data.source.nearby.CanvasInkPreviewCodec
import com.kotlinfoundation.koko.domain.model.canvas.CanvasBounds
import com.kotlinfoundation.koko.domain.model.canvas.CanvasCommand
import com.kotlinfoundation.koko.domain.model.canvas.CanvasContent
import com.kotlinfoundation.koko.domain.model.canvas.CanvasDocument
import com.kotlinfoundation.koko.domain.model.canvas.CanvasElement
import com.kotlinfoundation.koko.domain.model.canvas.CanvasInkNib
import com.kotlinfoundation.koko.domain.model.canvas.CanvasPoint
import com.kotlinfoundation.koko.presentation.components.canvas.CanvasEditorController
import com.kotlinfoundation.koko.presentation.screens.canvasworkspace.CanvasRuler
import com.kotlinfoundation.koko.presentation.screens.canvasworkspace.CanvasTool
import com.kotlinfoundation.koko.presentation.screens.canvasworkspace.CanvasWorkspaceEffect
import com.kotlinfoundation.koko.presentation.screens.canvasworkspace.CanvasWorkspaceUiEvent
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull

class CanvasInkInstrumentsTest {
    private val points = listOf(CanvasPoint(0.0, 0.0), CanvasPoint(0.5, 0.5), CanvasPoint(1.0, 1.0))
    private val ink = CanvasContent.Ink(points, 0xFFAACCFF, 3.0)
    private val element = CanvasElement("stroke", "artist", CanvasBounds(10.0, 20.0, 30.0, 40.0), ink)

    @Test
    fun `legacy ink retains its exact encoding and new nibs survive storage and live previews`() {
        CanvasInkNib.entries.forEach { nib ->
            val styled = element.copy(content = ink.copy(nib = nib))
            val board = CanvasDocument(elements = listOf(styled))
            val saved = CanvasDocumentCodec.encode(board)
            if (nib == CanvasInkNib.PEN) assertFalse("nib" in saved)
            assertEquals(board, CanvasDocumentCodec.decode(saved))
            val preview = assertNotNull(CanvasInkPreviewCodec.encode(styled, board.id))
            assertEquals(styled, CanvasDocumentCodec.decode(preview).elements.single())
        }
    }

    @Test
    fun `drawing tools create their chosen nib`() {
        val expected =
            mapOf(
                CanvasTool.DRAW to CanvasInkNib.PENCIL,
                CanvasTool.PEN to CanvasInkNib.PEN,
                CanvasTool.FOUNTAIN_PEN to CanvasInkNib.FOUNTAIN_PEN,
                CanvasTool.BRUSH to CanvasInkNib.BRUSH,
                CanvasTool.HIGHLIGHTER to CanvasInkNib.HIGHLIGHTER,
            )
        for ((tool, nib) in expected) {
            val effects = mutableListOf<CanvasWorkspaceEffect>()
            val editor = CanvasEditorController(effects::add)
            assertEquals(CanvasTool.DRAW, editor.uiState.value.tool)
            editor.onUiEvent(CanvasWorkspaceUiEvent.ToolSelected(tool))
            val start = CanvasPoint(100.0, 120.0)
            val mid = CanvasPoint(150.0, 90.0)
            val end = CanvasPoint(220.0, 130.0)
            editor.onUiEvent(CanvasWorkspaceUiEvent.PointerDown(start))
            editor.onUiEvent(CanvasWorkspaceUiEvent.PointerSamples(listOf(mid, end)))
            val draft = assertNotNull(editor.uiState.value.inkDraft)
            assertEquals(nib, draft.nib)
            val vertices = listOf(start, mid, end)
            assertEquals(vertices, draft.points)
            editor.onUiEvent(CanvasWorkspaceUiEvent.PointerUp)
            val add =
                effects
                    .filterIsInstance<CanvasWorkspaceEffect.Commit>()
                    .map { it.command }
                    .filterIsInstance<CanvasCommand.Add>()
                    .single()
            val accepted = add.element.content as CanvasContent.Ink
            assertEquals(nib, accepted.nib)
            assertEquals(vertices.size, accepted.points.size)
        }
    }

    @Test
    fun `ruler preserves active nib and guides samples only when a stroke begins near an edge`() {
        val editor = CanvasEditorController()
        editor.onUiEvent(CanvasWorkspaceUiEvent.ToolSelected(CanvasTool.RULER))
        val ruler = assertNotNull(editor.uiState.value.ruler)
        assertEquals(CanvasTool.DRAW, editor.uiState.value.tool)
        editor.onUiEvent(CanvasWorkspaceUiEvent.ToolSelected(CanvasTool.HIGHLIGHTER))
        val viewport = editor.uiState.value.viewport
        val edge = ruler.center.y - CanvasRuler.HALF_WIDTH_DP

        fun world(
            x: Double,
            y: Double,
        ) = viewport.worldAt(CanvasPoint(x, y))
        editor.onUiEvent(CanvasWorkspaceUiEvent.PointerDown(world(100.0, edge + 4.0)))
        editor.onUiEvent(CanvasWorkspaceUiEvent.PointerSamples(listOf(world(120.0, edge + 35.0), world(140.0, edge - 10.0))))
        val guided = assertNotNull(editor.uiState.value.inkDraft)
        assertEquals(CanvasInkNib.HIGHLIGHTER, guided.nib)
        guided.points.forEach { assertEquals(edge, viewport.screenAt(it).y, 0.000001) }
        editor.onUiEvent(CanvasWorkspaceUiEvent.PointerUp)
        val freehand = listOf(world(10.0, 10.0), world(30.0, 20.0), world(50.0, 50.0))
        editor.onUiEvent(CanvasWorkspaceUiEvent.PointerDown(freehand.first()))
        editor.onUiEvent(CanvasWorkspaceUiEvent.PointerSamples(freehand.drop(1)))
        assertEquals(freehand, assertNotNull(editor.uiState.value.inkDraft).points)
        editor.onUiEvent(CanvasWorkspaceUiEvent.PointerUp)
        editor.onUiEvent(CanvasWorkspaceUiEvent.ToolSelected(CanvasTool.RULER))
        assertNull(editor.uiState.value.ruler)
        assertEquals(CanvasTool.HIGHLIGHTER, editor.uiState.value.tool)
    }

    @Test
    fun `two fingers translate and rotate around their midpoint`() {
        val ruler = CanvasRuler(CanvasPoint(100.0, 100.0))
        val result = ruler.transformed(CanvasPoint(125.0, 100.0), CanvasPoint(200.0, 150.0), 90.0)
        assertEquals(CanvasPoint(200.0, 125.0), result.center)
        assertEquals(90.0, result.angleDegrees)
        val sample = CanvasPoint(251.0, 250.0)
        val edge = assertNotNull(result.nearbyEdge(sample))
        assertEquals(254.0, result.project(sample, edge).x, 0.000001)
    }

    @Test
    fun `remeasuring at the same size preserves the active pencil stroke`() {
        val editor = CanvasEditorController()
        val measured = CanvasWorkspaceUiEvent.SizeChanged(1024.0, 768.0)
        val start = CanvasPoint(100.0, 100.0)
        val end = CanvasPoint(130.0, 120.0)
        editor.onUiEvent(measured)
        editor.onUiEvent(CanvasWorkspaceUiEvent.PointerDown(start))
        editor.onUiEvent(measured)
        editor.onUiEvent(CanvasWorkspaceUiEvent.PointerMoved(end))
        assertEquals(listOf(start, end), assertNotNull(editor.uiState.value.inkDraft).points)
        editor.onUiEvent(CanvasWorkspaceUiEvent.SizeChanged(768.0, 1024.0))
        assertNull(editor.uiState.value.inkDraft)
    }

    @Test
    fun `erased gaps survive persistence and cannot be emitted as an active stroke`() {
        val erased = element.copy(content = ink.copy(nib = CanvasInkNib.BRUSH, breaks = listOf(1)))
        val board = CanvasDocument(elements = listOf(erased))
        assertEquals(board, CanvasDocumentCodec.decode(CanvasDocumentCodec.encode(board)))
        assertNull(CanvasInkPreviewCodec.encode(erased, board.id))
        for (invalid in listOf(listOf(0), listOf(3), listOf(2, 1), listOf(1, 1))) {
            assertFailsWith<IllegalArgumentException> { ink.copy(breaks = invalid) }
        }
    }
}
