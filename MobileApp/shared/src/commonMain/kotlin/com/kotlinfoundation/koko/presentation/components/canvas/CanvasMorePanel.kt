package com.kotlinfoundation.koko.presentation.components.canvas

import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.ui.graphics.Color
import com.kotlinfoundation.koko.presentation.components.huddle.HuddlePalette
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.input.ImeAction
import com.kotlinfoundation.koko.domain.model.canvas.CanvasDocument
import com.kotlinfoundation.koko.presentation.screens.canvasworkspace.CanvasPanel
import com.kotlinfoundation.koko.presentation.screens.canvasworkspace.CanvasWorkspaceUiEvent
import com.kotlinfoundation.koko.presentation.screens.canvasworkspace.CanvasWorkspaceUiState

@Composable
internal fun CanvasMorePanel(
    state: CanvasWorkspaceUiState,
    onEvent: (CanvasWorkspaceUiEvent) -> Unit,
    narrow: Boolean,
) {
    var renaming by remember(state.document.id) { mutableStateOf(false) }
    val canEditBoard = state.canEdit && state.shared.isConnected && state.activeGameId == null
    if (renaming && canEditBoard) {
        val originalTitle = remember { state.document.title }
        CanvasRenameField(
            current = originalTitle,
            onCancel = { renaming = false },
            onSave = {
                onEvent(CanvasWorkspaceUiEvent.RenameHuddle(it, expectedTitle = originalTitle))
                renaming = false
            },
        )
        return
    }
    if (narrow) CanvasUndoRedoToolbar(state, onEvent)
    if (canEditBoard) {
        CanvasMenuRow(canvasText(CanvasCopy.Rename), CanvasChromeIcon.RENAME, { renaming = true }, Modifier.testTag("canvas-rename"))
    }
    CanvasMenuRow(canvasText(CanvasCopy.Add), CanvasChromeIcon.ADD, { onEvent(CanvasWorkspaceUiEvent.PanelSelected(CanvasPanel.ADD)) },
        Modifier.testTag("canvas-tool-add"), enabled = canEditBoard, trailing = true)
    CanvasMenuRow(canvasText(CanvasCopy.Fit), CanvasChromeIcon.FIT, { onEvent(CanvasWorkspaceUiEvent.FitContent) })
    CanvasMenuDivider()
    CanvasMenuRow(canvasText(CanvasCopy.SaveDraft), CanvasChromeIcon.SAVE, { onEvent(CanvasWorkspaceUiEvent.SavePrivateDraft) })
    CanvasMenuRow(canvasText(CanvasCopy.History), CanvasChromeIcon.HISTORY, { onEvent(CanvasWorkspaceUiEvent.OpenHistory) })
    CanvasMenuRow(canvasText(CanvasCopy.Replay), CanvasChromeIcon.REPLAY, { onEvent(CanvasWorkspaceUiEvent.PanelSelected(CanvasPanel.REPLAY)) },
        enabled = (state.shared.replay?.frameCount ?: 0) > 1)
    if (state.offline.available) {
        CanvasMenuRow(canvasText(CanvasCopy.Offline), CanvasChromeIcon.LAYERS, { onEvent(CanvasWorkspaceUiEvent.PanelSelected(CanvasPanel.OFFLINE)) }, trailing = true)
    }
    CanvasMenuRow(canvasText(CanvasCopy.Export), CanvasChromeIcon.SHARE, { onEvent(CanvasWorkspaceUiEvent.PanelSelected(CanvasPanel.EXPORT)) }, trailing = true)
    CanvasMenuDivider()
    if (state.shared.isHost && state.activeGameId == null) {
        CanvasMenuRow(canvasText(CanvasCopy.Clear), CanvasChromeIcon.DELETE, { onEvent(CanvasWorkspaceUiEvent.RequestClear) }, enabled = canEditBoard, destructive = true)
    }
    CanvasMenuRow(canvasText(CanvasCopy.Leave), CanvasChromeIcon.LEAVE, { onEvent(CanvasWorkspaceUiEvent.Leave) })
}

@Composable
private fun CanvasRenameField(current: String, onCancel: () -> Unit, onSave: (String) -> Unit) {
    var name by remember { mutableStateOf(current) }
    val focus = remember { FocusRequester() }
    val valid = CanvasDocument.isValidTitle(name.trim()) && name.trim() != current
    val submit = { if (valid) onSave(name.trim()) }
    OutlinedTextField(
        name,
        { if (it.length <= CanvasDocument.MAX_TITLE_LENGTH) name = it },
        Modifier.fillMaxWidth().focusRequester(focus).testTag("canvas-name-input"),
        label = { Text(canvasText(CanvasCopy.HuddleName)) },
        singleLine = true,
        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
        keyboardActions = KeyboardActions(onDone = { submit() }),
        colors = OutlinedTextFieldDefaults.colors(
            focusedTextColor = Color.White,
            unfocusedTextColor = Color.White,
            focusedLabelColor = HuddlePalette.orbital.accent,
        ),
    )
    Row {
        CanvasButton(canvasText(CanvasCopy.Cancel), onCancel)
        CanvasButton(canvasText(CanvasCopy.Save), submit, enabled = valid, strong = valid)
    }
    LaunchedEffect(Unit) { focus.requestFocus() }
}
