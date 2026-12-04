package com.kotlinfoundation.koko.presentation.components.canvas

import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.LocalContentColor
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.ui.unit.IntRect
import com.kotlinfoundation.koko.presentation.screens.canvasworkspace.CanvasPanel
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import io.github.fletchmckee.liquid.LiquidScope
import io.github.fletchmckee.liquid.LiquidState
import io.github.fletchmckee.liquid.liquefiable
import io.github.fletchmckee.liquid.liquid
import io.github.fletchmckee.liquid.rememberLiquidState

private val LocalCanvasLiquidState =
    staticCompositionLocalOf<LiquidState> {
        error("Canvas glass sources and controls must be inside CanvasGlassScene.")
    }

private val GlassTint = Color(0xC21C1C1E)
private val GlassContent = Color(0xFFF4F5F7)
private val GlassBorder = Color.White.copy(alpha = 0.09f)

/** Shares one recorded canvas between sibling chrome surfaces without a frame or capture loop. */
@Composable
internal fun CanvasGlassScene(content: @Composable () -> Unit) {
    val liquidState = rememberLiquidState()
    val anchors = remember { mutableStateMapOf<CanvasPanel, IntRect>() }
    CompositionLocalProvider(LocalCanvasLiquidState provides liquidState, LocalCanvasMenuAnchors provides anchors, content = content)
}

/**
 * Records canvas content only. Place this before its background and drawing modifiers, on a sibling
 * of the glass controls: capturing an ancestor that contains a glass surface would recurse.
 */
@Composable
internal fun Modifier.canvasGlassSource(): Modifier = liquefiable(LocalCanvasLiquidState.current)

/**
 * A neutral dark frosted backdrop for canvas controls, with live blur and a faint uniform border.
 *
 * Liquid supplies cached background recording and blur only; lens distortion and lighting are
 * disabled. Android supports backdrop blur from API 31 and retains the tint on older releases.
 * No composition or animation drives capture.
 */
@Composable
internal fun CanvasGlassSurface(
    modifier: Modifier = Modifier,
    cornerRadius: Dp = 24.dp,
    tintColor: Color = GlassTint,
    content: @Composable BoxScope.() -> Unit,
) {
    val liquidState = LocalCanvasLiquidState.current
    val surfaceShape = remember(cornerRadius) { RoundedCornerShape(cornerRadius) }
    val effect: LiquidScope.() -> Unit =
        remember(surfaceShape, tintColor) {
            {
                shape = surfaceShape
                frost = 20.dp
                refraction = 0f
                curve = 0f
                edge = 0f
                tint = tintColor
                saturation = 1f
                contrast = 1f
                dispersion = 0f
            }
        }
    CompositionLocalProvider(LocalContentColor provides GlassContent) {
        Box(
            modifier =
                modifier
                    .clip(surfaceShape)
                    .liquid(liquidState, effect)
                    .border(0.75.dp, GlassBorder, surfaceShape),
            content = content,
        )
    }
}
