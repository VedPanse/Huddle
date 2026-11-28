package com.kotlinfoundation.koko.presentation.screens.canvasworkspace

import androidx.lifecycle.ViewModel
import com.kotlinfoundation.koko.presentation.components.canvas.CanvasEditorController

/** Standalone route shell; the live Huddle owns its controller and handles all repository effects. */
class CanvasWorkspaceViewModel : ViewModel() {
    private val controller = CanvasEditorController()
    val uiState = controller.uiState

    fun onUiEvent(event: CanvasWorkspaceUiEvent) = controller.onUiEvent(event)
}
