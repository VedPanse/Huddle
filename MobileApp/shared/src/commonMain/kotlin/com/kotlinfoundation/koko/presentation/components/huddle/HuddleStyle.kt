package com.kotlinfoundation.koko.presentation.components.huddle

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp

/** Semantic colors shared by Orbital scenes, forms, and drawing controls. */
@Immutable
data class HuddleColors(
    val background: Color,
    val paper: Color,
    val ink: Color,
    val muted: Color,
    val line: Color,
    val accent: Color,
    val accentText: Color,
    val accentSoft: Color,
    val green: Color,
)

/** Orbital is deliberately dark in both system appearance modes. */
object HuddlePalette {
    val orbital =
        HuddleColors(
            background = Color(0xFF000000),
            paper = Color(0xFF161616),
            ink = Color(0xFFF8F9F7),
            muted = Color(0xFFB0B2B2),
            line = Color(0xFF262A29),
            accent = Color(0xFFA9F4C5),
            accentText = Color(0xFFA9F4C5),
            accentSoft = Color(0xFF153328),
            green = Color(0xFFA9F4C5),
        )
    val light: HuddleColors = orbital
    val dark: HuddleColors = orbital
    val coral = Color(0xFFFF535B)
    val cobalt = Color(0xFF93ACFF)
    val honey = Color(0xFFF7D28C)
}

/** Product tokens are independent of transport state and the surrounding starter-kit theme. */
object HuddleStyle {
    val actionShape = RoundedCornerShape(28.dp)

    val colors: HuddleColors
        @Composable @ReadOnlyComposable
        get() = HuddlePalette.orbital

    val fontFamily: FontFamily
        @Composable @ReadOnlyComposable
        get() = MaterialTheme.typography.bodyLarge.fontFamily ?: FontFamily.Monospace
}
