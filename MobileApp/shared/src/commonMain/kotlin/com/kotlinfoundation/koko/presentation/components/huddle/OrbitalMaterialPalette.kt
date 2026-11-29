package com.kotlinfoundation.koko.presentation.components.huddle

import androidx.compose.runtime.Immutable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.ColorMatrix
import com.kotlinfoundation.koko.domain.model.OrbColor
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

/** Optical lighting colors supplement the original marble without replacing its texture. */
@Immutable
internal data class OrbitalMaterialPalette(
    val light: Color,
    val liquid: Color,
    val shade: Color,
    val hueDegrees: Float,
)

internal fun orbitalMaterial(
    color: OrbColor,
    muted: Boolean,
): OrbitalMaterialPalette {
    if (muted) return OrbitalMaterialPalette(Color(MUTED_LIGHT_ARGB), Color(MUTED_LIQUID_ARGB), Color(MUTED_SHADE_ARGB), 0f)
    return when (color) {
        OrbColor.EMERALD -> {
            OrbitalMaterialPalette(Color(EMERALD_LIGHT_ARGB), Color(EMERALD_LIQUID_ARGB), Color(EMERALD_SHADE_ARGB), 0f)
        }

        OrbColor.LAVA -> {
            OrbitalMaterialPalette(Color(LAVA_LIGHT_ARGB), Color(LAVA_LIQUID_ARGB), Color(LAVA_SHADE_ARGB), LAVA_HUE_DEGREES)
        }

        OrbColor.AMBER -> {
            OrbitalMaterialPalette(
                Color(AMBER_LIGHT_ARGB),
                Color(AMBER_LIQUID_ARGB),
                Color(AMBER_SHADE_ARGB),
                AMBER_HUE_DEGREES,
            )
        }

        OrbColor.ROSE -> {
            OrbitalMaterialPalette(Color(ROSE_LIGHT_ARGB), Color(ROSE_LIQUID_ARGB), Color(ROSE_SHADE_ARGB), ROSE_HUE_DEGREES)
        }

        OrbColor.GLACIER -> {
            OrbitalMaterialPalette(
                Color(GLACIER_LIGHT_ARGB),
                Color(GLACIER_LIQUID_ARGB),
                Color(GLACIER_SHADE_ARGB),
                GLACIER_HUE_DEGREES,
            )
        }

        OrbColor.VIOLET -> {
            OrbitalMaterialPalette(
                Color(VIOLET_LIGHT_ARGB),
                Color(VIOLET_LIQUID_ARGB),
                Color(VIOLET_SHADE_ARGB),
                VIOLET_HUE_DEGREES,
            )
        }
    }
}

/** Hue rotation preserves white specular light and the source image's luminance detail. */
internal fun orbitalColorFilter(
    color: OrbColor,
    muted: Boolean,
): ColorFilter? =
    when {
        muted -> ColorFilter.colorMatrix(ColorMatrix().apply { setToSaturation(0f) })
        color == OrbColor.EMERALD -> null
        else -> materialHueFilter(color)
    }

private fun materialHueFilter(color: OrbColor): ColorFilter {
    val radians = orbitalMaterial(color, muted = false).hueDegrees * PI / HALF_CIRCLE_DEGREES
    val c = cos(radians).toFloat()
    val s = sin(radians).toFloat()
    return ColorFilter.colorMatrix(
        ColorMatrix(
            floatArrayOf(
                RED_LUMINANCE + RED_LUMINANCE_COMPLEMENT * c - RED_LUMINANCE * s,
                GREEN_LUMINANCE - GREEN_LUMINANCE * c - GREEN_LUMINANCE * s,
                BLUE_LUMINANCE - BLUE_LUMINANCE * c + BLUE_LUMINANCE_COMPLEMENT * s,
                0f,
                0f,
                RED_LUMINANCE - RED_LUMINANCE * c + GREEN_TO_RED_HUE * s,
                GREEN_LUMINANCE + GREEN_LUMINANCE_COMPLEMENT * c + GREEN_HUE_OFFSET * s,
                BLUE_LUMINANCE - BLUE_LUMINANCE * c - BLUE_TO_GREEN_HUE * s,
                0f,
                0f,
                RED_LUMINANCE - RED_LUMINANCE * c - RED_LUMINANCE_COMPLEMENT * s,
                GREEN_LUMINANCE - GREEN_LUMINANCE * c + GREEN_LUMINANCE * s,
                BLUE_LUMINANCE + BLUE_LUMINANCE_COMPLEMENT * c + BLUE_LUMINANCE * s,
                0f,
                0f,
                0f,
                0f,
                0f,
                1f,
                0f,
            ),
        ),
    )
}

private const val MUTED_LIGHT_ARGB = 0xFFF0F4F3
private const val MUTED_LIQUID_ARGB = 0xFF9BA9A4
private const val MUTED_SHADE_ARGB = 0xFF101514
private const val EMERALD_LIGHT_ARGB = 0xFFD3FFE9
private const val EMERALD_LIQUID_ARGB = 0xFF33D7A6
private const val EMERALD_SHADE_ARGB = 0xFF072C25
private const val LAVA_LIGHT_ARGB = 0xFFFFD7AD
private const val LAVA_LIQUID_ARGB = 0xFFFF623B
private const val LAVA_SHADE_ARGB = 0xFF3C0914
private const val AMBER_LIGHT_ARGB = 0xFFFFE9AD
private const val AMBER_LIQUID_ARGB = 0xFFF6B83E
private const val AMBER_SHADE_ARGB = 0xFF342009
private const val ROSE_LIGHT_ARGB = 0xFFFFD7EF
private const val ROSE_LIQUID_ARGB = 0xFFF38DBA
private const val ROSE_SHADE_ARGB = 0xFF351029
private const val GLACIER_LIGHT_ARGB = 0xFFDAF8FF
private const val GLACIER_LIQUID_ARGB = 0xFF69C5F5
private const val GLACIER_SHADE_ARGB = 0xFF0A203D
private const val VIOLET_LIGHT_ARGB = 0xFFEADCFF
private const val VIOLET_LIQUID_ARGB = 0xFFAA86F9
private const val VIOLET_SHADE_ARGB = 0xFF241241
private const val LAVA_HUE_DEGREES = -145f
private const val AMBER_HUE_DEGREES = -105f
private const val ROSE_HUE_DEGREES = 155f
private const val GLACIER_HUE_DEGREES = 40f
private const val VIOLET_HUE_DEGREES = 95f
private const val HALF_CIRCLE_DEGREES = 180
private const val RED_LUMINANCE = .213f
private const val GREEN_LUMINANCE = .715f
private const val BLUE_LUMINANCE = .072f
private const val RED_LUMINANCE_COMPLEMENT = .787f
private const val BLUE_LUMINANCE_COMPLEMENT = .928f
private const val GREEN_TO_RED_HUE = .143f
private const val GREEN_LUMINANCE_COMPLEMENT = .285f
private const val GREEN_HUE_OFFSET = .140f
private const val BLUE_TO_GREEN_HUE = .283f
