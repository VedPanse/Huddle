package com.kotlinfoundation.koko.presentation.screens.canvasworkspace

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.kotlinfoundation.koko.presentation.components.canvas.CanvasBoardMenu
import com.kotlinfoundation.koko.presentation.components.canvas.CanvasInsertToolbar
import com.kotlinfoundation.koko.presentation.components.canvas.CanvasSessionToolbar
import com.kotlinfoundation.koko.presentation.components.canvas.CanvasUndoRedoToolbar

@Composable
internal fun BoxScope.CanvasWorkspaceHeader(
    uiState: CanvasWorkspaceUiState,
    onUiEvent: (CanvasWorkspaceUiEvent) -> Unit,
    compact: Boolean,
    singleRow: Boolean,
    narrow: Boolean,
    edge: Dp,
    insetModifier: Modifier,
) {
    Box(
        Modifier
            .align(
                Alignment.TopCenter,
            ).fillMaxWidth()
            .background(Color.Black.copy(alpha = 0.88f))
            .then(insetModifier)
            .padding(horizontal = edge, vertical = if (compact) 8.dp else 7.dp),
    ) {
        if (singleRow) {
            CanvasWorkspaceWideHeader(uiState, onUiEvent)
        } else {
            CanvasWorkspaceCompactHeader(uiState, onUiEvent, compact, narrow)
        }
    }
}

@Composable
private fun CanvasWorkspaceWideHeader(
    uiState: CanvasWorkspaceUiState,
    onUiEvent: (CanvasWorkspaceUiEvent) -> Unit,
) {
    Row(
        Modifier.fillMaxWidth().height(50.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        CanvasBoardMenu(uiState, onUiEvent, Modifier.weight(1f))
        CanvasInsertToolbar(uiState, onUiEvent)
        Row(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            CanvasUndoRedoToolbar(uiState, onUiEvent)
            CanvasSessionToolbar(uiState, onUiEvent)
        }
    }
}

@Composable
private fun CanvasWorkspaceCompactHeader(
    uiState: CanvasWorkspaceUiState,
    onUiEvent: (CanvasWorkspaceUiEvent) -> Unit,
    compact: Boolean,
    narrow: Boolean,
) {
    Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Row(
            Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            CanvasBoardMenu(uiState, onUiEvent, Modifier.weight(1f, fill = false))
            CanvasSessionToolbar(uiState, onUiEvent, compact = compact)
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            if (!narrow) CanvasUndoRedoToolbar(uiState, onUiEvent)
            CanvasInsertToolbar(uiState, onUiEvent, compact = compact)
        }
    }
}
