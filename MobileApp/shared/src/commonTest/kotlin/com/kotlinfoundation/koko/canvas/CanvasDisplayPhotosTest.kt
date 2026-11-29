package com.kotlinfoundation.koko.canvas

import com.kotlinfoundation.koko.domain.model.canvas.CanvasBounds
import com.kotlinfoundation.koko.domain.model.canvas.CanvasContent
import com.kotlinfoundation.koko.domain.model.canvas.CanvasDocument
import com.kotlinfoundation.koko.domain.model.canvas.CanvasElement
import com.kotlinfoundation.koko.presentation.canvas.boundedCanvasPhotoCache
import com.kotlinfoundation.koko.presentation.canvas.visibleCanvasPhotoIds
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class CanvasDisplayPhotosTest {
    @Test
    fun `display chooses visible frontmost photos and excludes files and offscreen photos`() {
        val photos =
            (0..39).map {
                CanvasElement("photo-$it", "self", CanvasBounds(0.0, 0.0, 100.0, 100.0), CanvasContent.Photo("asset-$it"), zIndex = it)
            }
        val document =
            CanvasDocument(
                elements =
                    photos +
                        CanvasElement(
                            "file",
                            "self",
                            CanvasBounds(0.0, 0.0, 100.0, 100.0),
                            CanvasContent.FileCard("file-data", "notes.pdf", "application/pdf", 100),
                        ),
            )
        val ids = visibleCanvasPhotoIds(document, CanvasBounds(0.0, 0.0, 100.0, 100.0))
        assertEquals(32, ids.size)
        assertEquals("asset-39", ids.first())
        assertTrue("file-data" !in ids)
        assertTrue(visibleCanvasPhotoIds(document, CanvasBounds(2_000.0, 2_000.0, 100.0, 100.0)).isEmpty())
        val cached = boundedCanvasPhotoCache(ids, ids.associateWith { ByteArray(256 * 1024) })
        assertEquals(32, cached.size)
        assertEquals(8 * 1024 * 1024, cached.values.sumOf { it.size })
    }
}
