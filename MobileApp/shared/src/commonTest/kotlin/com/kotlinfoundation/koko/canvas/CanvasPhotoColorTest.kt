package com.kotlinfoundation.koko.canvas

import com.kotlinfoundation.koko.domain.model.canvas.CanvasPhotoAdjustments
import com.kotlinfoundation.koko.domain.model.canvas.CanvasPhotoFilter
import com.kotlinfoundation.koko.presentation.components.canvas.canvasPhotoColorFilter
import com.kotlinfoundation.koko.presentation.components.canvas.canvasPhotoColorMatrix
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class CanvasPhotoColorTest {
    @Test
    fun `original uses the unfiltered path and leaves every channel unchanged`() {
        val original = CanvasPhotoAdjustments()
        assertNull(canvasPhotoColorFilter(original))
        assertPixel(floatArrayOf(12f, 105f, 230f, 173f), paint(original, 12f, 105f, 230f, 173f))
    }

    @Test
    fun `monochrome uses the same luminance for all color channels and preserves alpha`() {
        val pixel = paint(CanvasPhotoAdjustments(filter = CanvasPhotoFilter.MONO), 255f, 0f, 0f, 123f)
        assertPixel(floatArrayOf(54.213f, 54.213f, 54.213f, 123f), pixel)
        val desaturated = paint(CanvasPhotoAdjustments(saturation = 0.0), 255f, 0f, 0f, 123f)
        assertPixel(pixel, desaturated)
    }

    @Test
    fun `brightness contrast and warm and cool transforms produce their intended pixels`() {
        assertPixel(floatArrayOf(255f, 255f, 255f, 173f), paint(CanvasPhotoAdjustments(brightness = 1.0), 12f, 105f, 230f, 173f))
        assertPixel(floatArrayOf(127.5f, 127.5f, 127.5f, 173f), paint(CanvasPhotoAdjustments(contrast = 0.0), 12f, 105f, 230f, 173f))
        val warm = paint(CanvasPhotoAdjustments(warmth = 0.7), 127f, 127f, 127f, 173f)
        assertTrue(warm[0] > warm[1] && warm[1] > warm[2])
        val cool = paint(CanvasPhotoAdjustments(filter = CanvasPhotoFilter.COOL), 127f, 127f, 127f, 173f)
        assertTrue(cool[2] > cool[0])
        val sepia = paint(CanvasPhotoAdjustments(filter = CanvasPhotoFilter.SEPIA), 127f, 127f, 127f, 173f)
        assertTrue(sepia[0] > sepia[1] && sepia[1] > sepia[2])
    }

    @Test
    fun `all presets and adjustment extrema retain finite pixels and unchanged alpha`() {
        CanvasPhotoFilter.entries.forEach { filter ->
            listOf(-1.0, 0.0, 1.0).forEach { brightness ->
                listOf(0.0, 1.0, 2.0).forEach { contrast ->
                    val adjustments = CanvasPhotoAdjustments(brightness, contrast, saturation = 2.0, warmth = -1.0, filter = filter)
                    val pixel = paint(adjustments, 15f, 100f, 230f, 173f)
                    assertTrue(pixel.all { it.isFinite() && it in 0f..255f })
                    assertEquals(173f, pixel[3])
                }
            }
        }
    }

    private fun paint(
        adjustments: CanvasPhotoAdjustments,
        red: Float,
        green: Float,
        blue: Float,
        alpha: Float,
    ): FloatArray {
        val input = floatArrayOf(red, green, blue, alpha)
        val matrix = canvasPhotoColorMatrix(adjustments).values
        return FloatArray(4) { row ->
            (matrix[row * 5 + 4] + input.indices.sumOf { (matrix[row * 5 + it] * input[it]).toDouble() }.toFloat()).coerceIn(0f, 255f)
        }
    }

    private fun assertPixel(
        expected: FloatArray,
        actual: FloatArray,
    ) {
        expected.indices.forEach { assertEquals(expected[it], actual[it], 0.0001f) }
    }
}
