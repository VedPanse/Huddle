package com.kotlinfoundation.koko.presentation.components.canvas

import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.snapping.SnapPosition
import androidx.compose.foundation.gestures.snapping.rememberSnapFlingBehavior
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import com.kotlinfoundation.koko.generated.resources.Res
import com.kotlinfoundation.koko.generated.resources.canvas_next_instruments
import com.kotlinfoundation.koko.generated.resources.canvas_previous_instruments
import com.kotlinfoundation.koko.presentation.components.huddle.huddlePointer
import com.kotlinfoundation.koko.presentation.screens.canvasworkspace.CanvasTool
import io.github.fletchmckee.liquid.LiquidState
import io.github.fletchmckee.liquid.liquefiable
import io.github.fletchmckee.liquid.liquid
import io.github.fletchmckee.liquid.rememberLiquidState
import kotlinx.coroutines.launch
import org.jetbrains.compose.resources.stringResource

internal val InstrumentSlotWidth = 44.dp
internal val InstrumentPeekWidth = InstrumentSlotWidth / 2

/** Only the instruments page. History, swatches and the menu keep their positions. */
@Composable
internal fun CanvasInstrumentStrip(
    tools: List<CanvasTool>,
    slots: Int,
    selectedTool: CanvasTool,
    instrument: @Composable (CanvasTool) -> Unit,
) {
    val initialTool = if (selectedTool == CanvasTool.PIXEL_ERASER) CanvasTool.ERASER else selectedTool
    val selectedIndex = tools.indexOf(initialTool)
    val start = if (selectedIndex < slots) 0 else minOf(selectedIndex, tools.size - slots)
    val scroll = rememberLazyListState(initialFirstVisibleItemIndex = start)
    val glass = rememberLiquidState()
    val scope = rememberCoroutineScope()
    val peek = if (slots < tools.size) InstrumentPeekWidth else 0.dp
    Box(Modifier.width(InstrumentSlotWidth * slots + peek).fillMaxHeight()) {
        LazyRow(
            state = scroll,
            flingBehavior = rememberSnapFlingBehavior(scroll, snapPosition = SnapPosition.Start),
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.liquefiable(glass).testTag("canvas-instrument-strip"),
        ) {
            itemsIndexed(tools, key = { _, tool -> tool.name }) { index, tool ->
                Box {
                    instrument(tool)
                    // Keep the edge target inside the scrolling surface so a swipe can start on the frost.
                    if (scroll.canScrollBackward && index == scroll.firstVisibleItemIndex) {
                        ScrollEdgeButton(false, Modifier.align(Alignment.CenterEnd)) {
                            scope.launch { scroll.animateScrollToItem((index - slots).coerceAtLeast(0)) }
                        }
                    }
                    if (scroll.canScrollForward && index == scroll.firstVisibleItemIndex + slots) {
                        ScrollEdgeButton(true, Modifier.align(Alignment.CenterStart)) {
                            scope.launch { scroll.animateScrollToItem(index.coerceAtMost(tools.size - slots)) }
                        }
                    }
                }
            }
        }
        if (scroll.canScrollForward) FrostedScrollEdge(glass, Modifier.align(Alignment.CenterEnd))
    }
}

@Composable
private fun ScrollEdgeButton(
    forward: Boolean,
    modifier: Modifier,
    onClick: () -> Unit,
) {
    val label = stringResource(if (forward) Res.string.canvas_next_instruments else Res.string.canvas_previous_instruments)
    Box(
        modifier
            .width(16.dp)
            .fillMaxHeight()
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                role = Role.Button,
                onClick = onClick,
            ).huddlePointer()
            .semantics { contentDescription = label }
            .testTag(if (forward) "canvas-page-forward" else "canvas-page-back"),
    )
}

/** Blur the instruments underneath the lip and feather the inner edge into the tray. */
@Composable
private fun FrostedScrollEdge(
    glass: LiquidState,
    modifier: Modifier,
) {
    val right = LocalLayoutDirection.current == LayoutDirection.Ltr
    Box(
        modifier
            .width(InstrumentPeekWidth)
            .fillMaxHeight()
            .graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }
            .drawWithCache {
                val mask =
                    Brush.horizontalGradient(
                        if (right) listOf(Color.Transparent, Color.White) else listOf(Color.White, Color.Transparent),
                    )
                onDrawWithContent {
                    drawContent()
                    drawRect(mask, blendMode = BlendMode.DstIn)
                }
            }.liquid(glass) {
                frost = 7.dp
                tint = Color.Transparent
                refraction = 0f
                edge = 0f
                curve = 0f
            }.testTag("canvas-scroll-trailing"),
    )
}
