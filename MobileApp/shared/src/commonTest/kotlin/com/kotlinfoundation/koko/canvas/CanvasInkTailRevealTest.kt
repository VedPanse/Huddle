package com.kotlinfoundation.koko.canvas

import androidx.compose.ui.geometry.Offset
import com.kotlinfoundation.koko.presentation.components.canvas.previewTangent
import com.kotlinfoundation.koko.presentation.components.canvas.CanvasInkTailReveal
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class CanvasInkTailRevealTest {
    @Test
    fun previewInterpolationPreservesHardCornersAndLimitsGentleBends() {
        val start = Offset.Zero
        val middle = Offset(3f, 0f)
        assertEquals(Offset.Zero, previewTangent(start, middle, Offset(3f, 5f)))
        assertEquals(Offset.Zero, previewTangent(start, start, middle))
        val handle = previewTangent(start, middle, Offset(20f, 7f))
        assertTrue(handle.x > 0 && handle.y > 0 && handle.getDistance() <= 1f)
    }

    @Test
    fun `remote reveal reaches received geometry within fifty milliseconds and never predicts beyond it`() {
        val reveal = CanvasInkTailReveal()
        reveal.update(100.0, 0)
        assertEquals(0.0, reveal.visibleLength(0))
        assertEquals(50.0, reveal.visibleLength(25))
        assertEquals(100.0, reveal.visibleLength(50))
        assertEquals(100.0, reveal.visibleLength(5_000))
        reveal.update(150.0, 5_000)
        assertEquals(100.0, reveal.visibleLength(5_000))
        assertEquals(150.0, reveal.visibleLength(5_050))
        assertTrue(reveal.complete(5_050))
    }

    @Test
    fun `reduced motion and a shorter resampled polyline show the received state directly`() {
        val reveal = CanvasInkTailReveal()
        reveal.update(100.0, 0, reducedMotion = true)
        assertEquals(100.0, reveal.visibleLength(0))
        reveal.update(80.0, 100)
        assertEquals(80.0, reveal.visibleLength(100))
        assertTrue(reveal.complete(100))
    }
}
