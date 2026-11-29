package com.kotlinfoundation.koko.presentation.screens.canvasworkspace

import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEvent
import androidx.compose.ui.input.key.isCtrlPressed
import androidx.compose.ui.input.key.isMetaPressed
import androidx.compose.ui.input.key.isShiftPressed
import androidx.compose.ui.input.key.key

/** Maps a key-down to an editor event; focus, text editing and Space are handled by the screen. */
internal fun canvasKeyboardAction(event: KeyEvent): CanvasWorkspaceUiEvent? {
    val command = event.isCtrlPressed || event.isMetaPressed
    return when {
        command && event.key == Key.Z -> {
            if (event.isShiftPressed) CanvasWorkspaceUiEvent.Redo else CanvasWorkspaceUiEvent.Undo
        }

        command && event.key == Key.Y -> {
            CanvasWorkspaceUiEvent.Redo
        }

        command && event.key == Key.A -> {
            CanvasWorkspaceUiEvent.SelectAll
        }

        command && event.key == Key.D -> {
            CanvasWorkspaceUiEvent.EditSelection(CanvasEditAction.DUPLICATE)
        }

        event.key == Key.Escape -> {
            CanvasWorkspaceUiEvent.Escape
        }

        event.key == Key.Delete || event.key == Key.Backspace -> {
            CanvasWorkspaceUiEvent.EditSelection(CanvasEditAction.DELETE)
        }

        event.key == Key.V -> {
            CanvasWorkspaceUiEvent.ToolSelected(CanvasTool.SELECT)
        }

        event.key == Key.B -> {
            CanvasWorkspaceUiEvent.ToolSelected(CanvasTool.DRAW)
        }

        event.key == Key.H -> {
            CanvasWorkspaceUiEvent.ToolSelected(CanvasTool.HAND)
        }

        event.key == Key.E -> {
            CanvasWorkspaceUiEvent.ToolSelected(CanvasTool.ERASER)
        }

        event.key == Key.DirectionLeft -> {
            CanvasWorkspaceUiEvent.TransformSelection(
                translationX = if (event.isShiftPressed) -10.0 else -1.0,
            )
        }

        event.key == Key.DirectionRight -> {
            CanvasWorkspaceUiEvent.TransformSelection(
                translationX = if (event.isShiftPressed) 10.0 else 1.0,
            )
        }

        event.key == Key.DirectionUp -> {
            CanvasWorkspaceUiEvent.TransformSelection(
                translationY = if (event.isShiftPressed) -10.0 else -1.0,
            )
        }

        event.key == Key.DirectionDown -> {
            CanvasWorkspaceUiEvent.TransformSelection(
                translationY = if (event.isShiftPressed) 10.0 else 1.0,
            )
        }

        else -> {
            null
        }
    }
}
