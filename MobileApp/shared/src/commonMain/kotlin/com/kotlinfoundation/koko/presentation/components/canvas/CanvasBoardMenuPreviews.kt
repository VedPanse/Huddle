package com.kotlinfoundation.koko.presentation.components.canvas

import androidx.compose.runtime.Composable
import androidx.compose.ui.tooling.preview.Preview
import com.kotlinfoundation.koko.presentation.screens.canvasworkspace.CanvasOfflineUiState
import com.kotlinfoundation.koko.presentation.screens.canvasworkspace.CanvasPanel
import com.kotlinfoundation.koko.presentation.screens.canvasworkspace.CanvasWorkspaceScreen

@Preview(device = "spec:width=390dp,height=844dp,dpi=160")
@Composable
@Suppress("unused") // Invoked reflectively by IDE previews and the screenshot scanner.
private fun CanvasBoardMenuPhonePreview() {
    val state = canvasWorkspacePreviewState(true)
    CanvasWorkspaceScreen(state.copy(panel = CanvasPanel.MORE, offline = CanvasOfflineUiState(available = true)), {})
}

@Preview(device = "spec:width=1280dp,height=860dp,dpi=160")
@Composable
@Suppress("unused") // Invoked reflectively by IDE previews and the screenshot scanner.
private fun CanvasBoardMenuDesktopPreview() {
    val state = canvasWorkspacePreviewState()
    CanvasWorkspaceScreen(state.copy(panel = CanvasPanel.MORE, offline = CanvasOfflineUiState(available = true)), {})
}

@Preview(device = "spec:width=320dp,height=320dp,dpi=160", fontScale = 1.3f)
@Composable
@Suppress("unused") // Invoked reflectively by IDE previews and the screenshot scanner.
private fun CanvasBoardMenuShortPhonePreview() {
    val state = canvasWorkspacePreviewState(true)
    CanvasWorkspaceScreen(state.copy(panel = CanvasPanel.MORE, offline = CanvasOfflineUiState(available = true)), {})
}
