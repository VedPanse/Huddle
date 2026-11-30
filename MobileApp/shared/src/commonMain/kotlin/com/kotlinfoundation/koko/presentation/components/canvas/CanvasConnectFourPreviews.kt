package com.kotlinfoundation.koko.presentation.components.canvas

import androidx.compose.runtime.Composable
import androidx.compose.ui.tooling.preview.Preview
import com.kotlinfoundation.koko.designsystem.theme.AppTheme
import com.kotlinfoundation.koko.domain.model.canvas.CanvasBounds
import com.kotlinfoundation.koko.domain.model.canvas.CanvasConnectFour
import com.kotlinfoundation.koko.domain.model.canvas.CanvasContent
import com.kotlinfoundation.koko.domain.model.canvas.CanvasDocument
import com.kotlinfoundation.koko.domain.model.canvas.CanvasElement
import com.kotlinfoundation.koko.domain.model.canvas.CanvasPoint
import com.kotlinfoundation.koko.presentation.screens.canvasworkspace.CanvasFileActionKind
import com.kotlinfoundation.koko.presentation.screens.canvasworkspace.CanvasFileActionStage
import com.kotlinfoundation.koko.presentation.screens.canvasworkspace.CanvasFileActionUiState
import com.kotlinfoundation.koko.presentation.screens.canvasworkspace.CanvasPersonUiState
import com.kotlinfoundation.koko.presentation.screens.canvasworkspace.CanvasViewport
import com.kotlinfoundation.koko.presentation.screens.canvasworkspace.CanvasWorkspaceScreen
import com.kotlinfoundation.koko.presentation.screens.canvasworkspace.CanvasWorkspaceSharedState
import com.kotlinfoundation.koko.presentation.screens.canvasworkspace.CanvasWorkspaceUiState

@Preview(device = "spec:width=390dp,height=844dp,dpi=420")
@Composable
@Suppress("unused") // Invoked reflectively by IDE previews and the screenshot scanner.
private fun CanvasConnectFourPhonePreview() {
    ConnectFourPreview(CanvasViewport(center = CanvasPoint(0.0, 0.0), zoom = 0.8, width = 390.0, height = 844.0))
}

@Preview(device = "spec:width=1280dp,height=900dp,dpi=160")
@Composable
@Suppress("unused") // Invoked reflectively by IDE previews and the screenshot scanner.
private fun CanvasConnectFourDesktopPreview() {
    ConnectFourPreview(CanvasViewport(center = CanvasPoint(0.0, 0.0), zoom = 1.0, width = 1280.0, height = 900.0))
}

@Preview(device = "spec:width=390dp,height=844dp,dpi=420")
@Composable
@Suppress("unused") // Invoked reflectively by IDE previews and the screenshot scanner.
private fun CanvasFileResumingPhonePreview() {
    ConnectFourPreview(
        CanvasViewport(center = CanvasPoint(0.0, 0.0), zoom = 0.8, width = 390.0, height = 844.0),
        CanvasFileActionUiState(
            1,
            CanvasFileActionKind.DOWNLOAD,
            CanvasFileActionStage.PAUSED,
            fileName = "Weekend photos.zip",
            canCancel = true,
            receivedBytes = 5_242_880,
            totalBytes = 33_554_432,
        ),
    )
}

@Composable
private fun ConnectFourPreview(
    viewport: CanvasViewport,
    fileAction: CanvasFileActionUiState? = null,
) {
    val game = CanvasConnectFour(listOf("ved", "mia"), listOf(3, 4, 3, 4, 2, 5))
    val element = CanvasElement("four", "ved", CanvasBounds(-210.0, -280.0, 420.0, 560.0), CanvasContent.Widget(game), version = 7)
    AppTheme {
        CanvasWorkspaceScreen(
            CanvasWorkspaceUiState(
                shared =
                    CanvasWorkspaceSharedState(
                        document = CanvasDocument(elements = listOf(element)),
                        userId = "ved",
                        people = listOf(CanvasPersonUiState("ved", "Ved"), CanvasPersonUiState("mia", "Mia")),
                        isConnected = true,
                        isHost = true,
                    ),
                viewport = viewport,
                fileAction = fileAction,
            ),
            {},
        )
    }
}
