package com.kotlinfoundation.koko.presentation.components.canvas

import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.ColorMatrix
import com.kotlinfoundation.koko.domain.model.canvas.CanvasPhotoAdjustments
import com.kotlinfoundation.koko.domain.model.canvas.CanvasPhotoFilter

/** The same bounded color transform paints the live photo, archive thumbnail and exported pixels. */
internal fun canvasPhotoColorFilter(adjustments: CanvasPhotoAdjustments): ColorFilter? =
    if (adjustments == neutralPhotoAdjustments) null else ColorFilter.colorMatrix(canvasPhotoColorMatrix(adjustments))

/** Presets are applied first, then saturation and the user's contrast, brightness and warmth. Alpha is unchanged. */
internal fun canvasPhotoColorMatrix(adjustments: CanvasPhotoAdjustments): ColorMatrix {
    val contrast = adjustments.contrast.toFloat()
    val brightness = adjustments.brightness.toFloat() * COLOR_COMPONENT_MAX
    val center = (1f - contrast) * COLOR_COMPONENT_MIDPOINT
    val warmth = adjustments.warmth.toFloat()
    val adjustment =
        scaleAndOffset(
            contrast,
            brightness + center + warmth * WARMTH_RED_OFFSET,
            brightness + center + warmth * WARMTH_GREEN_OFFSET,
            brightness + center - warmth * WARMTH_BLUE_OFFSET,
        )
    val saturatedPreset = multiplyColorMatrices(saturationMatrix(adjustments.saturation.toFloat()), presetMatrix(adjustments.filter))
    return ColorMatrix(multiplyColorMatrices(adjustment, saturatedPreset))
}

private fun presetMatrix(filter: CanvasPhotoFilter): FloatArray =
    when (filter) {
        CanvasPhotoFilter.ORIGINAL -> {
            identityMatrix()
        }

        CanvasPhotoFilter.MONO -> {
            saturationMatrix(0f)
        }

        CanvasPhotoFilter.SEPIA -> {
            floatArrayOf(
                SEPIA_RED_RED,
                SEPIA_RED_GREEN,
                SEPIA_RED_BLUE,
                0f,
                0f,
                SEPIA_GREEN_RED,
                SEPIA_GREEN_GREEN,
                SEPIA_GREEN_BLUE,
                0f,
                0f,
                SEPIA_BLUE_RED,
                SEPIA_BLUE_GREEN,
                SEPIA_BLUE_BLUE,
                0f,
                0f,
                0f,
                0f,
                0f,
                1f,
                0f,
            )
        }

        CanvasPhotoFilter.VIVID -> {
            multiplyColorMatrices(
                scaleAndOffset(
                    VIVID_CONTRAST,
                    VIVID_CENTER_OFFSET,
                    VIVID_CENTER_OFFSET,
                    VIVID_CENTER_OFFSET,
                ),
                saturationMatrix(VIVID_SATURATION),
            )
        }

        CanvasPhotoFilter.COOL -> {
            scaleAndOffset(1f, COOL_RED_OFFSET, 0f, COOL_BLUE_OFFSET)
        }

        CanvasPhotoFilter.WARM -> {
            scaleAndOffset(1f, WARM_RED_OFFSET, WARM_GREEN_OFFSET, WARM_BLUE_OFFSET)
        }
    }

private fun saturationMatrix(amount: Float): FloatArray {
    val weights = floatArrayOf(RED_LUMINANCE, GREEN_LUMINANCE, BLUE_LUMINANCE)
    return identityMatrix().apply {
        repeat(RGB_CHANNELS) { row ->
            repeat(RGB_CHANNELS) { column ->
                this[row * MATRIX_COLUMNS + column] = weights[column] * (1f - amount) + if (row == column) amount else 0f
            }
        }
    }
}

private fun scaleAndOffset(
    scale: Float,
    red: Float,
    green: Float,
    blue: Float,
): FloatArray {
    val offsets = floatArrayOf(red, green, blue)
    return identityMatrix().apply {
        repeat(RGB_CHANNELS) { channel ->
            this[channel * MATRIX_COLUMNS + channel] = scale
            this[channel * MATRIX_COLUMNS + BIAS_COLUMN] = offsets[channel]
        }
    }
}

private fun identityMatrix(): FloatArray =
    FloatArray(COLOR_CHANNELS * MATRIX_COLUMNS) { index -> if (index / MATRIX_COLUMNS == index % MATRIX_COLUMNS) 1f else 0f }

private fun multiplyColorMatrices(
    left: FloatArray,
    right: FloatArray,
): FloatArray =
    FloatArray(COLOR_CHANNELS * MATRIX_COLUMNS) { index ->
        val row = index / MATRIX_COLUMNS
        val column = index % MATRIX_COLUMNS
        var value = if (column == BIAS_COLUMN) left[row * MATRIX_COLUMNS + BIAS_COLUMN] else 0f
        repeat(COLOR_CHANNELS) { inner -> value += left[row * MATRIX_COLUMNS + inner] * right[inner * MATRIX_COLUMNS + column] }
        value
    }

private val neutralPhotoAdjustments = CanvasPhotoAdjustments()
private const val COLOR_CHANNELS = 4
private const val RGB_CHANNELS = 3
private const val MATRIX_COLUMNS = 5
private const val BIAS_COLUMN = 4
private const val COLOR_COMPONENT_MAX = 255f
private const val COLOR_COMPONENT_MIDPOINT = 127.5f
private const val RED_LUMINANCE = 0.2126f
private const val GREEN_LUMINANCE = 0.7152f
private const val BLUE_LUMINANCE = 0.0722f
private const val WARMTH_RED_OFFSET = 22f
private const val WARMTH_GREEN_OFFSET = 2f
private const val WARMTH_BLUE_OFFSET = 22f
private const val VIVID_CONTRAST = 1.08f
private const val VIVID_SATURATION = 1.25f
private const val VIVID_CENTER_OFFSET = (1f - VIVID_CONTRAST) * COLOR_COMPONENT_MIDPOINT
private const val COOL_RED_OFFSET = -8f
private const val COOL_BLUE_OFFSET = 15f
private const val WARM_RED_OFFSET = 15f
private const val WARM_GREEN_OFFSET = 4f
private const val WARM_BLUE_OFFSET = -9f
private const val SEPIA_RED_RED = 0.393f
private const val SEPIA_RED_GREEN = 0.769f
private const val SEPIA_RED_BLUE = 0.189f
private const val SEPIA_GREEN_RED = 0.349f
private const val SEPIA_GREEN_GREEN = 0.686f
private const val SEPIA_GREEN_BLUE = 0.168f
private const val SEPIA_BLUE_RED = 0.272f
private const val SEPIA_BLUE_GREEN = 0.534f
private const val SEPIA_BLUE_BLUE = 0.131f
