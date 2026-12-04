package com.kotlinfoundation.koko.presentation.components.canvas

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import com.kotlinfoundation.koko.presentation.screens.canvasworkspace.CanvasPanel
import com.kotlinfoundation.koko.presentation.screens.canvasworkspace.CanvasWorkspaceUiEvent
import com.kotlinfoundation.koko.presentation.screens.canvasworkspace.CanvasWorkspaceUiState

@Composable
internal fun CanvasMorePanel(
    state: CanvasWorkspaceUiState,
    onEvent: (CanvasWorkspaceUiEvent) -> Unit,
    narrow: Boolean,
    onRename: () -> Unit,
) {
    val canEditBoard = state.canEdit && state.shared.isConnected && state.activeGameId == null
    if (state.shared.messageActivityId != null) CanvasMessagesMenuRow(onEvent)
    if (narrow) CanvasUndoRedoToolbar(state, onEvent)
    if (canEditBoard) {
        CanvasMenuRow(canvasText(CanvasCopy.Rename), CanvasChromeIcon.RENAME, onRename, Modifier.testTag("canvas-rename"))
    }
    CanvasMenuRow(
        canvasText(CanvasCopy.Add),
        CanvasChromeIcon.ADD,
        { onEvent(CanvasWorkspaceUiEvent.PanelSelected(CanvasPanel.ADD)) },
        Modifier.testTag("canvas-tool-add"),
        enabled = canEditBoard,
        trailing = true,
    )
    CanvasMenuRow(canvasText(CanvasCopy.Fit), CanvasChromeIcon.FIT, { onEvent(CanvasWorkspaceUiEvent.FitContent) })
    CanvasMenuDivider()
    CanvasMenuRow(canvasText(CanvasCopy.SaveDraft), CanvasChromeIcon.SAVE, { onEvent(CanvasWorkspaceUiEvent.SavePrivateDraft) })
    CanvasMenuRow(canvasText(CanvasCopy.History), CanvasChromeIcon.HISTORY, { onEvent(CanvasWorkspaceUiEvent.OpenHistory) })
    CanvasMenuRow(
        canvasText(CanvasCopy.Replay),
        CanvasChromeIcon.REPLAY,
        { onEvent(CanvasWorkspaceUiEvent.PanelSelected(CanvasPanel.REPLAY)) },
        enabled = (state.shared.replay?.frameCount ?: 0) > 1,
    )
    if (state.offline.available) {
        CanvasMenuRow(canvasText(CanvasCopy.Offline), CanvasChromeIcon.LAYERS, {
            onEvent(CanvasWorkspaceUiEvent.PanelSelected(CanvasPanel.OFFLINE))
        }, trailing = true)
    }
    CanvasMenuRow(canvasText(CanvasCopy.Export), CanvasChromeIcon.SHARE, {
        onEvent(CanvasWorkspaceUiEvent.PanelSelected(CanvasPanel.EXPORT))
    }, trailing = true)
    CanvasMenuDivider()
    if (state.shared.isHost && state.activeGameId == null) {
        CanvasMenuRow(canvasText(CanvasCopy.Clear), CanvasChromeIcon.DELETE, {
            onEvent(CanvasWorkspaceUiEvent.RequestClear)
        }, enabled = canEditBoard, destructive = true)
    }
    CanvasMenuRow(canvasText(CanvasCopy.Leave), CanvasChromeIcon.LEAVE, { onEvent(CanvasWorkspaceUiEvent.Leave) })
}
