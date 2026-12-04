package com.kotlinfoundation.koko.presentation.components.canvas

import androidx.compose.runtime.Composable
import androidx.compose.ui.tooling.preview.Preview
import com.kotlinfoundation.koko.presentation.screens.canvasworkspace.CanvasPanel
import com.kotlinfoundation.koko.presentation.screens.canvasworkspace.CanvasTool
import com.kotlinfoundation.koko.presentation.screens.canvasworkspace.CanvasWorkspaceScreen

@Preview(device = "spec:width=390dp,height=844dp,dpi=160")
@Composable
@Suppress("unused") // Invoked reflectively by IDE previews and the screenshot scanner.
private fun StrokeWidthPhonePreview() {
    CanvasWorkspaceScreen(
        canvasWorkspacePreviewState(compact = true).copy(tool = CanvasTool.DRAW, panel = CanvasPanel.DRAW),
        onUiEvent = {},
    )
}

@Preview(device = "spec:width=1280dp,height=860dp,dpi=160")
@Composable
@Suppress("unused") // Invoked reflectively by IDE previews and the screenshot scanner.
private fun StrokeWidthDesktopPreview() {
    CanvasWorkspaceScreen(
        canvasWorkspacePreviewState().copy(tool = CanvasTool.PEN, strokeWidth = 16.0, panel = CanvasPanel.DRAW),
        onUiEvent = {},
    )
}
