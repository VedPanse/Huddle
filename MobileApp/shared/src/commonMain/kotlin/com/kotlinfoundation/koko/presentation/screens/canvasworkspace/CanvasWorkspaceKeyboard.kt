package com.kotlinfoundation.koko.presentation.screens.canvasworkspace

import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEvent
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.isCtrlPressed
import androidx.compose.ui.input.key.isMetaPressed
import androidx.compose.ui.input.key.isShiftPressed
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.type

/** Maps a key-down to an editor event; focus, text editing and Space are handled by the screen. */
internal fun canvasKeyboardAction(event: KeyEvent): CanvasWorkspaceUiEvent? {
    val command = event.isCtrlPressed || event.isMetaPressed
    return (if (command) commandKeyboardAction(event) else null) ?: directKeyboardAction(event)
}

private fun commandKeyboardAction(event: KeyEvent): CanvasWorkspaceUiEvent? =
    when (event.key) {
        Key.Z -> if (event.isShiftPressed) CanvasWorkspaceUiEvent.Redo else CanvasWorkspaceUiEvent.Undo
        Key.Y -> CanvasWorkspaceUiEvent.Redo
        Key.A -> CanvasWorkspaceUiEvent.SelectAll
        Key.D -> CanvasWorkspaceUiEvent.EditSelection(CanvasEditAction.DUPLICATE)
        else -> null
    }

private fun directKeyboardAction(event: KeyEvent): CanvasWorkspaceUiEvent? =
    when (event.key) {
        Key.Escape -> CanvasWorkspaceUiEvent.Escape
        Key.Delete, Key.Backspace -> CanvasWorkspaceUiEvent.EditSelection(CanvasEditAction.DELETE)
        Key.V -> CanvasWorkspaceUiEvent.ToolSelected(CanvasTool.SELECT)
        Key.B -> CanvasWorkspaceUiEvent.ToolSelected(CanvasTool.DRAW)
        Key.H -> CanvasWorkspaceUiEvent.ToolSelected(CanvasTool.HAND)
        Key.E -> CanvasWorkspaceUiEvent.ToolSelected(CanvasTool.ERASER)
        else -> arrowKeyboardAction(event)
    }

private fun arrowKeyboardAction(event: KeyEvent): CanvasWorkspaceUiEvent? {
    val step = if (event.isShiftPressed) SHIFT_NUDGE_DISTANCE else 1.0
    return when (event.key) {
        Key.DirectionLeft -> CanvasWorkspaceUiEvent.TransformSelection(translationX = -step)
        Key.DirectionRight -> CanvasWorkspaceUiEvent.TransformSelection(translationX = step)
        Key.DirectionUp -> CanvasWorkspaceUiEvent.TransformSelection(translationY = -step)
        Key.DirectionDown -> CanvasWorkspaceUiEvent.TransformSelection(translationY = step)
        else -> null
    }
}

private const val SHIFT_NUDGE_DISTANCE = 10.0

internal fun canvasWorkspaceKeyEvent(
    event: KeyEvent,
    uiState: CanvasWorkspaceUiState,
    onUiEvent: (CanvasWorkspaceUiEvent) -> Unit,
): Boolean =
    if (uiState.editor != null || uiState.panel == CanvasPanel.MESSAGES) {
        false
    } else if (event.key == Key.Spacebar) {
        onUiEvent(CanvasWorkspaceUiEvent.SpacePressed(event.type == KeyEventType.KeyDown))
        true
    } else if (event.type != KeyEventType.KeyDown) {
        false
    } else {
        val action = canvasKeyboardAction(event)
        if (action == null) {
            false
        } else {
            onUiEvent(action)
            true
        }
    }
