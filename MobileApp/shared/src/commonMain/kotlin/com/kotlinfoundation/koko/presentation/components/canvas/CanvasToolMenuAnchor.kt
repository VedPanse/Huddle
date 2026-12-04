package com.kotlinfoundation.koko.presentation.components.canvas

import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshots.SnapshotStateMap
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInWindow
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalInspectionMode
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntRect
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Popup
import androidx.compose.ui.window.PopupPositionProvider
import androidx.compose.ui.window.PopupProperties
import com.kotlinfoundation.koko.presentation.screens.canvasworkspace.CanvasPanel
import kotlin.math.roundToInt

internal val LocalCanvasMenuAnchors =
    staticCompositionLocalOf<SnapshotStateMap<CanvasPanel, IntRect>> {
        error("Canvas menu anchors need a canvas scene")
    }

@Composable
internal fun Modifier.canvasMenuAnchor(panel: CanvasPanel): Modifier {
    val anchors = LocalCanvasMenuAnchors.current
    DisposableEffect(anchors, panel) { onDispose { anchors.remove(panel) } }
    return onGloballyPositioned { coordinates ->
        val rect = coordinates.boundsInWindow()
        anchors[panel] = IntRect(rect.left.roundToInt(), rect.top.roundToInt(), rect.right.roundToInt(), rect.bottom.roundToInt())
    }
}

/** Place a scrolling menu next to its invoking toolbar, flipping toward the available space. */
@Composable
internal fun CanvasAnchoredInspector(
    anchor: IntRect,
    width: Dp,
    preferAbove: Boolean,
    onDismiss: () -> Unit,
    content: @Composable () -> Unit,
) {
    val density = LocalDensity.current
    val window = LocalWindowInfo.current.containerSize
    val gap = with(density) { 8.dp.roundToPx() }
    val above = anchor.top - gap * 2
    val below = window.height - anchor.bottom - gap * 2
    // A photo can occupy the entire viewport. In that case overlay its edge so controls stay usable.
    val overlay = maxOf(above, below) < with(density) { 220.dp.roundToPx() }
    val availableHeight = if (overlay) window.height - gap * 2 else maxOf(above, below)
    val placement =
        object : PopupPositionProvider {
            override fun calculatePosition(
                anchorBounds: IntRect,
                windowSize: IntSize,
                layoutDirection: LayoutDirection,
                popupContentSize: IntSize,
            ): IntOffset {
                val showAbove =
                    if (preferAbove) {
                        above >= popupContentSize.height || above > below
                    } else {
                        below < popupContentSize.height && above > below
                    }
                val y =
                    if (overlay) {
                        anchor.top
                    } else if (showAbove) {
                        anchor.top - gap - popupContentSize.height
                    } else {
                        anchor.bottom + gap
                    }
                val x = if (layoutDirection == LayoutDirection.Ltr) anchor.left else anchor.right - popupContentSize.width
                return IntOffset(
                    x.coerceIn(gap, (windowSize.width - popupContentSize.width - gap).coerceAtLeast(gap)),
                    y.coerceIn(gap, (windowSize.height - popupContentSize.height - gap).coerceAtLeast(gap)),
                )
            }
        }
    val inspector: @Composable () -> Unit = {
        CanvasInspector(
            Modifier
                .width(with(density) { width.coerceAtMost((window.width - gap * 2).coerceAtLeast(1).toDp()) })
                .heightIn(max = with(density) { availableHeight.coerceAtLeast(1).toDp().coerceAtMost(620.dp) })
                .testTag("canvas-panel"),
        ) { content() }
    }
    if (LocalInspectionMode.current) {
        // The preview renderer captures a single window. Reuse the popup's actual layout policy in that window.
        var origin by remember { mutableStateOf(IntOffset.Zero) }
        Layout(
            content = inspector,
            modifier =
                Modifier.fillMaxSize().onGloballyPositioned {
                    val point = it.positionInWindow()
                    origin = IntOffset(point.x.roundToInt(), point.y.roundToInt())
                },
        ) { measurables, constraints ->
            val child = measurables.single().measure(constraints.copy(minWidth = 0, minHeight = 0))
            val point = placement.calculatePosition(anchor, window, layoutDirection, IntSize(child.width, child.height))
            layout(constraints.maxWidth, constraints.maxHeight) { child.place(point.x - origin.x, point.y - origin.y) }
        }
    } else {
        Popup(
            popupPositionProvider = placement,
            onDismissRequest = onDismiss,
            properties = PopupProperties(focusable = true),
            content = inspector,
        )
    }
}
