package com.kotlinfoundation.koko.presentation.components.canvas

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.tooling.preview.Preview

@Preview(device = "spec:width=820dp,height=140dp,dpi=320")
@Composable
@Suppress("unused") // Invoked reflectively by IDE previews and the screenshot scanner.
private fun DrawingInstrumentTrayPreview() {
    CanvasGlassScene {
        Box(Modifier.fillMaxSize().background(Color.Black), contentAlignment = Alignment.Center) {
            CanvasDrawingToolbar(canvasWorkspacePreviewState(), {})
        }
    }
}

@Preview(device = "spec:width=390dp,height=112dp,dpi=320")
@Composable
@Suppress("unused") // Invoked reflectively by IDE previews and the screenshot scanner.
private fun CompactDrawingInstrumentTrayPreview() {
    CanvasGlassScene {
        Box(Modifier.fillMaxSize().background(Color.Black), contentAlignment = Alignment.Center) {
            CanvasDrawingToolbar(canvasWorkspacePreviewState(), {})
        }
    }
}
