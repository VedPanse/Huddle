package com.kotlinfoundation.koko.presentation.components.canvas

import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntRect
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Popup
import androidx.compose.ui.window.PopupPositionProvider
import androidx.compose.ui.window.PopupProperties
import com.kotlinfoundation.koko.presentation.screens.canvasworkspace.CanvasPanel
import com.kotlinfoundation.koko.presentation.screens.canvasworkspace.CanvasWorkspaceUiEvent
import com.kotlinfoundation.koko.presentation.screens.canvasworkspace.CanvasWorkspaceUiState

/** A focusable menu belongs to the actual Canvas trigger, independently of the board's bottom editing inspectors. */
@Composable
internal fun CanvasBoardDropdown(
    state: CanvasWorkspaceUiState,
    onEvent: (CanvasWorkspaceUiEvent) -> Unit,
    anchorBounds: IntRect,
    onRename: () -> Unit,
) {
    if (state.panel != CanvasPanel.MORE || state.shared.isOpening) return
    val density = LocalDensity.current
    val window = LocalWindowInfo.current.containerSize
    val direction = LocalLayoutDirection.current
    val placement =
        remember(density) {
            with(density) {
                CanvasBoardMenuPlacement(8.dp.roundToPx(), 8.dp.roundToPx(), IntSize(248.dp.roundToPx(), 560.dp.roundToPx()))
            }
        }
    val available = placement.availableSize(anchorBounds, window, direction)
    val width = with(density) { available.width.toDp() }
    val height = with(density) { available.height.toDp() }
    val narrow = with(density) { window.width.toDp() < 360.dp }
    val focus = remember { FocusRequester() }
    Popup(
        popupPositionProvider = placement,
        onDismissRequest = { onEvent(CanvasWorkspaceUiEvent.PanelSelected(CanvasPanel.MORE)) },
        properties = PopupProperties(focusable = true),
    ) {
        LaunchedEffect(Unit) { focus.requestFocus() }
        CanvasInspector(
            Modifier
                .width(width)
                .heightIn(max = height)
                .testTag("canvas-board-dropdown")
                .focusRequester(focus)
                .onPreviewKeyEvent { event ->
                    if (event.key == Key.Escape && event.type == KeyEventType.KeyDown) {
                        onEvent(CanvasWorkspaceUiEvent.PanelSelected(CanvasPanel.MORE))
                        true
                    } else {
                        false
                    }
                }.focusable(),
        ) {
            CanvasMorePanel(state, onEvent, narrow, onRename)
        }
    }
}

/** Bounds menu measurement to the space beneath its anchor, so long menus scroll instead of moving away from the arrow. */
internal class CanvasBoardMenuPlacement(
    private val gap: Int,
    private val edge: Int,
    private val maximumSize: IntSize,
) : PopupPositionProvider {
    fun availableSize(
        anchor: IntRect,
        window: IntSize,
        direction: LayoutDirection,
    ): IntSize {
        val windowWidth = window.width.takeIf { it > 0 } ?: (anchor.right + maximumSize.width + edge)
        val windowHeight = window.height.takeIf { it > 0 } ?: (anchor.bottom + maximumSize.height + gap + edge)
        val besideAnchor = if (direction == LayoutDirection.Ltr) windowWidth - anchor.left - edge else anchor.right - edge
        val belowAnchor = windowHeight - anchor.bottom - gap - edge
        return IntSize(
            width = minOf(maximumSize.width, besideAnchor, windowWidth - edge * 2).coerceAtLeast(1),
            height = minOf(maximumSize.height, belowAnchor).coerceAtLeast(1),
        )
    }

    override fun calculatePosition(
        anchorBounds: IntRect,
        windowSize: IntSize,
        layoutDirection: LayoutDirection,
        popupContentSize: IntSize,
    ): IntOffset {
        val start = if (layoutDirection == LayoutDirection.Ltr) anchorBounds.left else anchorBounds.right - popupContentSize.width
        val maximumX = (windowSize.width - popupContentSize.width - edge).coerceAtLeast(edge)
        val maximumY = (windowSize.height - popupContentSize.height - edge).coerceAtLeast(edge)
        return IntOffset(start.coerceIn(edge, maximumX), (anchorBounds.bottom + gap).coerceIn(edge, maximumY))
    }
}
