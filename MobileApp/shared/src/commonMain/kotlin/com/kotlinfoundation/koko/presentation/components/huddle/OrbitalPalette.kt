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
    if (muted) return OrbitalMaterialPalette(Color(0xFFF0F4F3), Color(0xFF9BA9A4), Color(0xFF101514), 0f)
    return when (color) {
        OrbColor.EMERALD -> OrbitalMaterialPalette(Color(0xFFD3FFE9), Color(0xFF33D7A6), Color(0xFF072C25), 0f)
        OrbColor.LAVA -> OrbitalMaterialPalette(Color(0xFFFFD7AD), Color(0xFFFF623B), Color(0xFF3C0914), -145f)
        OrbColor.AMBER -> OrbitalMaterialPalette(Color(0xFFFFE9AD), Color(0xFFF6B83E), Color(0xFF342009), -105f)
        OrbColor.ROSE -> OrbitalMaterialPalette(Color(0xFFFFD7EF), Color(0xFFF38DBA), Color(0xFF351029), 155f)
        OrbColor.GLACIER -> OrbitalMaterialPalette(Color(0xFFDAF8FF), Color(0xFF69C5F5), Color(0xFF0A203D), 40f)
        OrbColor.VIOLET -> OrbitalMaterialPalette(Color(0xFFEADCFF), Color(0xFFAA86F9), Color(0xFF241241), 95f)
    }
}

/** Hue rotation preserves white specular light and the source image's luminance detail. */
internal fun orbitalColorFilter(
    color: OrbColor,
    muted: Boolean,
): ColorFilter? {
    if (muted) return ColorFilter.colorMatrix(ColorMatrix().apply { setToSaturation(0f) })
    if (color == OrbColor.EMERALD) return null
    val radians = orbitalMaterial(color, muted = false).hueDegrees * PI / 180
    val c = cos(radians).toFloat()
    val s = sin(radians).toFloat()
    return ColorFilter.colorMatrix(
        ColorMatrix(
            floatArrayOf(
                .213f + .787f * c - .213f * s,
                .715f - .715f * c - .715f * s,
                .072f - .072f * c + .928f * s,
                0f,
                0f,
                .213f - .213f * c + .143f * s,
                .715f + .285f * c + .140f * s,
                .072f - .072f * c - .283f * s,
                0f,
                0f,
                .213f - .213f * c - .787f * s,
                .715f - .715f * c + .715f * s,
                .072f + .928f * c + .072f * s,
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
