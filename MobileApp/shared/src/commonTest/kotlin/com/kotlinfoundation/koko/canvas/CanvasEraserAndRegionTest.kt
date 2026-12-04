package com.kotlinfoundation.koko.canvas

import com.kotlinfoundation.koko.data.source.local.canvas.CanvasDocumentCodec
import com.kotlinfoundation.koko.data.source.local.canvas.CanvasPreviewCodec
import com.kotlinfoundation.koko.domain.canvas.CanvasHost
import com.kotlinfoundation.koko.domain.model.canvas.CanvasBounds
import com.kotlinfoundation.koko.domain.model.canvas.CanvasCommand
import com.kotlinfoundation.koko.domain.model.canvas.CanvasContent
import com.kotlinfoundation.koko.domain.model.canvas.CanvasDocument
import com.kotlinfoundation.koko.domain.model.canvas.CanvasElement
import com.kotlinfoundation.koko.domain.model.canvas.CanvasOperation
import com.kotlinfoundation.koko.domain.model.canvas.CanvasPoint
import com.kotlinfoundation.koko.presentation.components.canvas.CanvasEditorController
import com.kotlinfoundation.koko.presentation.components.canvas.eraseInkBetween
import com.kotlinfoundation.koko.presentation.components.canvas.hitTest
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

class CanvasEraserAndRegionTest {
    private val line =
        CanvasElement(
            "ink",
            "artist",
            CanvasBounds(0.0, 0.0, 200.0, 20.0),
            CanvasContent.Ink(listOf(CanvasPoint(0.0, 0.5), CanvasPoint(1.0, 0.5)), 0xFFEEFFCC, 2.0),
        )

    @Test
    fun sweepAcrossSparseInkKeepsTwoRunsAndUndoRestoresOriginal() {
        val host = CanvasHost("artist")
        host.apply(CanvasOperation("draw", 0, CanvasCommand.Add(line)), "artist", 0)
        val effects = mutableListOf<CanvasWorkspaceEffect>()
        val editor = CanvasEditorController(effects::add)
        editor.updateShared(CanvasWorkspaceSharedState(userId = "artist", isConnected = true, document = host.document))
        editor.onUiEvent(CanvasWorkspaceUiEvent.ToolSelected(CanvasTool.PIXEL_ERASER))
        editor.onUiEvent(CanvasWorkspaceUiEvent.PointerDown(CanvasPoint(100.0, -100.0)))
        editor.onUiEvent(CanvasWorkspaceUiEvent.PointerMoved(CanvasPoint(100.0, 100.0)))
        val displayed = editor.uiState.value.elements
        assertNull(hitTest(displayed, CanvasPoint(100.0, 10.0), 0.0))
        assertNotNull(hitTest(displayed, CanvasPoint(20.0, 10.0), 0.0))
        assertTrue(effects.none { it is CanvasWorkspaceEffect.Commit })
        editor.onUiEvent(CanvasWorkspaceUiEvent.PointerUp)
        val edit = assertIs<CanvasCommand.Update>(effects.filterIsInstance<CanvasWorkspaceEffect.Commit>().single().command)
        val op = CanvasOperation("erase", 0, edit)
        host.apply(CanvasDocumentCodec.decodeOperation(CanvasDocumentCodec.encodeOperation(op)), "artist", 1)
        val trimmed =
            assertIs<CanvasContent.Ink>(
                host.document.elements
                    .single()
                    .content,
            )
        assertEquals(listOf(2), trimmed.breaks)
        assertEquals(4, trimmed.points.size)
        host.apply(CanvasOperation("undo", 0, CanvasCommand.Undo), "artist", 2)
        assertEquals(
            line.content,
            host.document.elements
                .single()
                .content,
        )
    }

    @Test
    fun rotatedStrokeIsCutInWorldSpaceAndHistoryThumbnailRetainsPenUp() {
        val dense = (0..200).map { CanvasPoint(it / 200.0, 0.5) }
        val source = line.copy(rotationDegrees = 90.0, content = (line.content as CanvasContent.Ink).copy(points = dense))
        val cut = assertNotNull(eraseInkBetween(source, CanvasPoint(70.0, 60.0), CanvasPoint(130.0, 60.0), 4.0))
        val preview = CanvasPreviewCodec.decode(CanvasPreviewCodec.encode(CanvasDocument(elements = listOf(cut))))
        assertNull(hitTest(preview.elements, CanvasPoint(100.0, 60.0), 0.0))
        assertNotNull(hitTest(preview.elements, CanvasPoint(100.0, 10.0), 0.0))
    }

    @Test
    fun cancellingEraserRestoresInkWithoutSendingAnEdit() {
        val effects = mutableListOf<CanvasWorkspaceEffect>()
        val editor = CanvasEditorController(effects::add)
        editor.updateShared(
            CanvasWorkspaceSharedState(userId = "artist", isConnected = true, document = CanvasDocument(elements = listOf(line))),
        )
        editor.onUiEvent(CanvasWorkspaceUiEvent.ToolSelected(CanvasTool.PIXEL_ERASER))
        editor.onUiEvent(CanvasWorkspaceUiEvent.PointerDown(CanvasPoint(100.0, 10.0)))
        assertTrue(
            editor.uiState.value.erasePreview
                .containsKey(line.id),
        )
        editor.onUiEvent(CanvasWorkspaceUiEvent.CancelGesture)
        assertEquals(listOf(line), editor.uiState.value.elements)
        assertTrue(effects.none { it is CanvasWorkspaceEffect.Commit })
    }

    @Test
    fun peerEditsDuringEraseArePreservedWhenReleasing() {
        val effects = mutableListOf<CanvasWorkspaceEffect>()
        val editor = CanvasEditorController(effects::add)
        val before = CanvasWorkspaceSharedState(userId = "artist", isConnected = true, document = CanvasDocument(elements = listOf(line)))
        editor.updateShared(before)
        editor.onUiEvent(CanvasWorkspaceUiEvent.ToolSelected(CanvasTool.PIXEL_ERASER))
        editor.onUiEvent(CanvasWorkspaceUiEvent.PointerDown(CanvasPoint(100.0, 10.0)))
        val recolored = line.copy(version = 1, content = (line.content as CanvasContent.Ink).copy(colorArgb = 0xFFFFCC88))
        editor.updateShared(before.copy(document = CanvasDocument(revision = 1, elements = listOf(recolored))))
        editor.onUiEvent(CanvasWorkspaceUiEvent.PointerUp)
        assertEquals(listOf(recolored), editor.uiState.value.elements)
        assertTrue(effects.none { it is CanvasWorkspaceEffect.Commit })
    }

    @Test
    fun triangularLassoExcludesObjectsOutsideItsPathAndSelectsGroupedSiblings() {
        fun note(
            id: String,
            x: Double,
            y: Double,
            group: String? = null,
        ) = CanvasElement(id, "artist", CanvasBounds(x, y, 4.0, 4.0), CanvasContent.Note(id), groupId = group)
        val elements = listOf(note("inside", 5.0, 5.0, "group"), note("sibling", 140.0, 130.0, "group"), note("outside", 85.0, 85.0))
        val editor = CanvasEditorController {}
        editor.updateShared(
            CanvasWorkspaceSharedState(userId = "artist", isConnected = true, document = CanvasDocument(elements = elements)),
        )
        editor.onUiEvent(CanvasWorkspaceUiEvent.ToolSelected(CanvasTool.REGION_SELECT))
        editor.onUiEvent(CanvasWorkspaceUiEvent.PointerDown(CanvasPoint(0.0, 0.0)))
        editor.onUiEvent(CanvasWorkspaceUiEvent.PointerSamples(listOf(CanvasPoint(100.0, 0.0), CanvasPoint(0.0, 100.0))))
        assertEquals(3, editor.uiState.value.lassoPoints.size)
        editor.onUiEvent(CanvasWorkspaceUiEvent.PointerUp)
        assertEquals(setOf("inside", "sibling"), editor.uiState.value.selection)
        assertEquals(CanvasTool.SELECT, editor.uiState.value.tool)
        assertTrue(
            editor.uiState.value.lassoPoints
                .isEmpty(),
        )
    }
}
