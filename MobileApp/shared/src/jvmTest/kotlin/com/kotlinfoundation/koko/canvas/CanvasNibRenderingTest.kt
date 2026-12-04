package com.kotlinfoundation.koko.canvas

import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Canvas
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.drawscope.CanvasDrawScope
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import com.kotlinfoundation.koko.domain.model.canvas.CanvasContent
import com.kotlinfoundation.koko.domain.model.canvas.CanvasInkNib
import com.kotlinfoundation.koko.domain.model.canvas.CanvasPoint
import com.kotlinfoundation.koko.presentation.components.canvas.drawCanvasInk
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class CanvasNibRenderingTest {
    @Test
    fun `each nib leaves a distinct mark and respects gaps and singleton runs`() {
        val points = listOf(CanvasPoint(0.1, 0.5), CanvasPoint(0.3, 0.5), CanvasPoint(0.8, 0.5))
        val signatures =
            CanvasInkNib.entries.map { nib ->
                val ink = CanvasContent.Ink(points, 0xFFFFFFFF, 8.0, nib, listOf(2))
                val size = Size(100f, 50f)
                val bitmap = ImageBitmap(100, 50)
                CanvasDrawScope().draw(Density(1f), LayoutDirection.Ltr, Canvas(bitmap), size) {
                    drawCanvasInk(ink, size, 1f)
                }
                val pixels = bitmap.toPixelMap()
                assertTrue(pixels[20, 25].alpha > 0.5f)
                assertTrue(pixels[80, 25].alpha > 0.5f)
                assertEquals(0f, pixels[55, 25].alpha)
                List(100 * 50) { pixels[it % 100, it / 100].alpha }
            }
        assertEquals(CanvasInkNib.entries.size, signatures.distinct().size)
    }
}
