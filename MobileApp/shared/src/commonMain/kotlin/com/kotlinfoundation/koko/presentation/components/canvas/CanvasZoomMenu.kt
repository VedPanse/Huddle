package com.kotlinfoundation.koko.presentation.components.canvas

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.DropdownMenu
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.kotlinfoundation.koko.presentation.screens.canvasworkspace.CanvasWorkspaceUiEvent
import com.kotlinfoundation.koko.presentation.screens.canvasworkspace.CanvasWorkspaceUiState
import kotlin.math.roundToInt

@Composable
internal fun CanvasZoomMenu(
    state: CanvasWorkspaceUiState,
    onEvent: (CanvasWorkspaceUiEvent) -> Unit,
    onDismiss: () -> Unit,
) {
    val current = (state.viewport.zoom * 100).roundToInt()
    DropdownMenu(expanded = true, onDismissRequest = onDismiss, shape = RoundedCornerShape(16.dp), containerColor = Color(ZOOM_MENU_ARGB)) {
        Column(Modifier.width(190.dp)) {
            CanvasMenuRow(canvasText(CanvasCopy.Fit), CanvasChromeIcon.FIT, {
                onDismiss()
                onEvent(CanvasWorkspaceUiEvent.FitContent)
            })
            CanvasMenuDivider()
            for (percent in listOf(HALF_ZOOM_PERCENT, THREE_QUARTERS_ZOOM_PERCENT, ORIGINAL_ZOOM_PERCENT, DOUBLE_ZOOM_PERCENT)) {
                CanvasMenuRow(
                    canvasText(CanvasCopy.ZoomPercent, percent),
                    if (percent == current) CanvasChromeIcon.CHECK else CanvasChromeIcon.FIT,
                    {
                        onDismiss()
                        onEvent(CanvasWorkspaceUiEvent.Navigate(zoomFactor = percent / (100.0 * state.viewport.zoom)))
                    },
                    modifier = Modifier.semantics { selected = percent == current },
                )
            }
        }
    }
}

private const val ZOOM_MENU_ARGB = 0xFF232325
private const val HALF_ZOOM_PERCENT = 50
private const val THREE_QUARTERS_ZOOM_PERCENT = 75
private const val ORIGINAL_ZOOM_PERCENT = 100
private const val DOUBLE_ZOOM_PERCENT = 200
