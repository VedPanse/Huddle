package com.kotlinfoundation.koko.canvas

import com.kotlinfoundation.koko.domain.model.canvas.CanvasLimits
import com.kotlinfoundation.koko.domain.model.canvas.CanvasPoint
import com.kotlinfoundation.koko.presentation.screens.canvasworkspace.CanvasInkSamples
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class CanvasInkSamplesTest {
    @Test
    fun `indexed immutable prefixes preserve every point and incremental output visits each vertex once`() {
        val expected = List(CanvasLimits.MAX_POINTS_PER_INK) { CanvasPoint(it * 1.23456789 - 23.456789, (it % 71) * 0.987654321) }
        var samples = CanvasInkSamples.start(expected.first())
        val initial = samples
        var previous: CanvasInkSamples? = null
        val painted = mutableListOf<CanvasPoint>()
        expected.forEachIndexed { index, point ->
            if (index != 0) samples = samples.append(point)
            val update = samples.after(previous)
            if (index != 0) assertFalse(update.reset)
            painted += update.points
            previous = samples
        }
        assertEquals(expected, painted)
        assertEquals(expected.size, painted.size)
        assertEquals(expected, samples.toList())
        expected.indices.forEach { assertEquals(expected[it], samples[it]) }
        assertEquals(listOf(expected.first()), initial.toList())
        assertTrue(samples.after(samples).points.isEmpty())
        assertEquals(expected.minOf { it.x }, samples.minimumX)
        assertEquals(expected.maxOf { it.y }, samples.maximumY)
    }

    @Test
    fun `thinning preserves the previous retention policy and bounds total path rebuilding`() {
        val count = CanvasLimits.MAX_POINTS_PER_INK * 4
        var samples = CanvasInkSamples.start(CanvasPoint(0.0, 0.0))
        var expected = listOf(CanvasPoint(0.0, 0.0))
        var painted = 1
        var resets = 0
        repeat(count) { index ->
            val point = CanvasPoint(index + 1.123456789, (index % 43) * 2.3456789)
            val previous = samples
            samples = samples.append(point)
            expected =
                if (expected.size < CanvasLimits.MAX_POINTS_PER_INK) {
                    expected + point
                } else {
                    expected.filterIndexed { retained, _ -> retained % 2 == 0 } + point
                }
            val update = samples.after(previous)
            painted += update.points.size
            if (update.reset) resets++
        }
        assertEquals(expected, samples.toList())
        assertEquals(CanvasPoint(0.0, 0.0), samples.first())
        assertEquals(expected.last(), samples.last())
        assertTrue(resets > 0)
        assertTrue(samples.size <= CanvasLimits.MAX_POINTS_PER_INK)
        assertTrue(painted < count * 3, "Incremental drawing must not repaint every historical prefix.")
    }

    @Test
    fun `discarding an extreme point recomputes bounds without changing an older published prefix`() {
        var samples = CanvasInkSamples.start(CanvasPoint(0.0, 0.0))
        samples = samples.append(CanvasPoint(-900.123456789, 500.987654321))
        repeat(CanvasLimits.MAX_POINTS_PER_INK - 2) { samples = samples.append(CanvasPoint(it.toDouble(), 0.0)) }
        val published = samples
        samples = samples.append(CanvasPoint(3000.123456789, 1.0))
        assertEquals(0.0, samples.minimumX)
        assertEquals(1.0, samples.maximumY)
        assertEquals(-900.123456789, published.minimumX)
        assertEquals(500.987654321, published.maximumY)
        assertEquals(CanvasLimits.MAX_POINTS_PER_INK, published.size)
        assertEquals(CanvasPoint(-900.123456789, 500.987654321), published[1])
    }
}
