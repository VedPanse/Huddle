package com.kotlinfoundation.koko.presentation.screens.canvasworkspace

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
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.kotlinfoundation.koko.presentation.components.canvas.CanvasBoardMenu
import com.kotlinfoundation.koko.presentation.components.canvas.CanvasChromeIcon
import com.kotlinfoundation.koko.presentation.components.canvas.CanvasChromeIconButton
import com.kotlinfoundation.koko.presentation.components.canvas.CanvasCopy
import com.kotlinfoundation.koko.presentation.components.canvas.CanvasGlassSurface
import com.kotlinfoundation.koko.presentation.components.canvas.CanvasInsertToolbar
import com.kotlinfoundation.koko.presentation.components.canvas.CanvasSessionToolbar
import com.kotlinfoundation.koko.presentation.components.canvas.CanvasUndoRedoToolbar
import com.kotlinfoundation.koko.presentation.components.canvas.canvasText

@Composable
internal fun BoxScope.CanvasWorkspaceHeader(
    uiState: CanvasWorkspaceUiState,
    onUiEvent: (CanvasWorkspaceUiEvent) -> Unit,
    compact: Boolean,
    singleRow: Boolean,
    narrow: Boolean,
    edge: Dp,
    sidebarAvailable: Boolean,
    sidebarShown: Boolean,
) {
    Box(
        Modifier
            .align(
                Alignment.TopCenter,
            ).fillMaxWidth()
            .padding(horizontal = edge, vertical = if (compact) 10.dp else 14.dp),
    ) {
        if (singleRow) {
            CanvasWorkspaceWideHeader(uiState, onUiEvent, sidebarAvailable, sidebarShown)
        } else {
            CanvasWorkspaceCompactHeader(uiState, onUiEvent, compact, narrow)
        }
    }
}

@Composable
private fun CanvasWorkspaceWideHeader(
    uiState: CanvasWorkspaceUiState,
    onUiEvent: (CanvasWorkspaceUiEvent) -> Unit,
    sidebarAvailable: Boolean,
    sidebarShown: Boolean,
) {
    Box(Modifier.fillMaxWidth().height(50.dp)) {
        Row(
            Modifier.align(Alignment.CenterStart),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            if (sidebarAvailable && !sidebarShown) {
                CanvasGlassSurface(cornerRadius = 22.dp) {
                    CanvasChromeIconButton(
                        CanvasChromeIcon.SIDEBAR,
                        canvasText(CanvasCopy.ShowSidebar),
                        {
                            onUiEvent(CanvasWorkspaceUiEvent.SidebarVisibilityChanged(true))
                        },
                        Modifier.testTag("canvas-sidebar-show"),
                    )
                }
            }
            CanvasBoardMenu(uiState, onUiEvent)
        }
        CanvasInsertToolbar(uiState, onUiEvent, modifier = Modifier.align(Alignment.Center))
        Row(
            Modifier.align(Alignment.CenterEnd),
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
