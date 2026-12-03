package com.kotlinfoundation.koko.canvas

import com.kotlinfoundation.koko.domain.model.canvas.CanvasPoint
import com.kotlinfoundation.koko.presentation.components.canvas.CanvasEditorController
import com.kotlinfoundation.koko.presentation.components.canvas.CanvasInkPathCache
import com.kotlinfoundation.koko.presentation.screens.canvasworkspace.CanvasInkDraft
import com.kotlinfoundation.koko.presentation.screens.canvasworkspace.CanvasViewport
import com.kotlinfoundation.koko.presentation.screens.canvasworkspace.CanvasWorkspaceUiEvent
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertSame
import kotlin.test.assertTrue

/** Counts actual graphics-path vertex submissions, independently of radio or machine-speed timing. */
class CanvasInkPathCacheTest {
    @Test
    fun `a full local stroke appends each graphics vertex once and camera or brush changes reuse its path`() {
        val count = 2048
        val expected = List(count) { CanvasPoint(it * 1.125 + 0.123456789, (it % 17) * 2.987654321 + 10.23456789) }
        val editor = CanvasEditorController {}
        val cache = CanvasInkPathCache()
        editor.onUiEvent(CanvasWorkspaceUiEvent.PointerDown(expected.first()))
        cache.update(assertNotNull(editor.uiState.value.inkDraft))
        expected.drop(1).forEach { point ->
            editor.onUiEvent(CanvasWorkspaceUiEvent.PointerMoved(point))
            cache.update(assertNotNull(editor.uiState.value.inkDraft))
        }
        val draft = assertNotNull(editor.uiState.value.inkDraft)
        val prepared = cache.update(draft)
        assertEquals(count.toLong(), cache.processedVertices)
        assertEquals(count, prepared.count)
        assertEquals(expected.first(), prepared.origin)
        val bounds = prepared.path.getBounds()
        assertEquals(0.0, bounds.left.toDouble(), 0.0001)
        assertEquals((expected.last().x - expected.first().x), bounds.right.toDouble(), 0.0001)
        assertEquals(expected.maxOf { it.y } - expected.first().y, bounds.bottom.toDouble(), 0.0001)
        val brush = CanvasInkDraft(draft.id, draft.authorId, draft.bounds, 0xFFFFCC00, 12.0, draft.zIndex, draft.samples)
        val recolored = cache.update(brush)
        assertSame(prepared.path, recolored.path)
        assertEquals(count.toLong(), cache.processedVertices)
        val firstCamera = CanvasViewport()
        val nextCamera = firstCamera.copy(center = CanvasPoint(500.0, -300.0), zoom = 2.5)
        assertTrue(firstCamera.screenAt(prepared.origin) != nextCamera.screenAt(recolored.origin))
        assertSame(prepared.path, cache.update(brush).path)
        assertEquals(count.toLong(), cache.processedVertices)
    }
}
