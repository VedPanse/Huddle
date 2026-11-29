package com.kotlinfoundation.koko.presentation.components.huddle

import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import com.kotlinfoundation.koko.generated.resources.Res
import com.kotlinfoundation.koko.generated.resources.ibm_plex_mono_regular
import org.jetbrains.compose.resources.Font

/** Orbital's local monospaced typography and dark surfaces require no network assets. */
@Composable
fun HuddleTheme(content: @Composable () -> Unit) {
    val colors = HuddlePalette.orbital
    val family = FontFamily(Font(Res.font.ibm_plex_mono_regular, FontWeight.Normal))
    val typography =
        Typography(
            displayLarge = orbitalText(family, 44, 58),
            displayMedium = orbitalText(family, 36, 48),
            headlineLarge = orbitalText(family, 28, 40),
            headlineMedium = orbitalText(family, 24, 34),
            titleLarge = orbitalText(family, 18, 27),
            titleMedium = orbitalText(family, 18, 27),
            titleSmall = orbitalText(family, 14, 21),
            bodyLarge = orbitalText(family, 16, 24),
            bodyMedium = orbitalText(family, 14, 21),
            bodySmall = orbitalText(family, 12, 18),
            labelLarge = orbitalText(family, 14, 21),
            labelMedium = orbitalText(family, 12, 18),
            labelSmall = orbitalText(family, 10, 15),
        )
    MaterialTheme(
        colorScheme =
            darkColorScheme(
                primary = colors.ink,
                onPrimary = colors.background,
                secondary = colors.accent,
                onSecondary = colors.background,
                background = colors.background,
                onBackground = colors.ink,
                surface = colors.paper,
                onSurface = colors.ink,
                onSurfaceVariant = colors.muted,
                surfaceVariant = colors.paper,
                outline = colors.line,
                error = HuddlePalette.coral,
                onError = colors.background,
            ),
        typography = typography,
        content = { CompositionLocalProvider(LocalContentColor provides colors.ink, content = content) },
    )
}

private fun orbitalText(
    family: FontFamily,
    size: Int,
    lineHeight: Int,
) = TextStyle(
    fontFamily = family,
    fontWeight = FontWeight.Normal,
    fontSize = size.sp,
    lineHeight = lineHeight.sp,
    letterSpacing = 0.sp,
)
