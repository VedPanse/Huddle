package com.kotlinfoundation.koko.presentation.components.canvas

import androidx.compose.runtime.Composable
import androidx.compose.ui.tooling.preview.Preview
import com.kotlinfoundation.koko.designsystem.theme.AppTheme
import com.kotlinfoundation.koko.presentation.screens.canvasworkspace.CanvasFileActionKind
import com.kotlinfoundation.koko.presentation.screens.canvasworkspace.CanvasFileActionStage
import com.kotlinfoundation.koko.presentation.screens.canvasworkspace.CanvasFileActionUiState
import com.kotlinfoundation.koko.presentation.screens.canvasworkspace.CanvasWorkspaceScreen
import com.kotlinfoundation.koko.presentation.screens.canvasworkspace.CanvasWorkspaceSharedState
import com.kotlinfoundation.koko.presentation.screens.canvasworkspace.CanvasWorkspaceUiState

@Preview(device = "spec:width=1280dp,height=900dp,dpi=160")
@Composable
@Suppress("unused") // Invoked reflectively by IDE previews and the screenshot scanner.
private fun CanvasFileWaitingDesktopPreview() {
    FileActionPreview(
        CanvasFileActionUiState(
            1,
            CanvasFileActionKind.DOWNLOAD,
            CanvasFileActionStage.WAITING_FOR_PEER,
            fileName = "Course notes.pdf",
            canCancel = true,
        ),
    )
}

@Preview(device = "spec:width=390dp,height=844dp,dpi=420")
@Composable
@Suppress("unused") // Invoked reflectively by IDE previews and the screenshot scanner.
private fun CanvasFilePreparingPhonePreview() {
    FileActionPreview(
        CanvasFileActionUiState(2, CanvasFileActionKind.IMPORT_PHOTO, CanvasFileActionStage.PREPARING, canCancel = true),
    )
}

@Preview(device = "spec:width=390dp,height=600dp,dpi=420")
@Composable
@Suppress("unused") // Invoked reflectively by IDE previews and the screenshot scanner.
private fun CanvasFileFailedShortPhonePreview() {
    FileActionPreview(
        CanvasFileActionUiState(
            DOWNLOAD_ACTION_PREVIEW_ID,
            CanvasFileActionKind.DOWNLOAD,
            CanvasFileActionStage.FAILED,
            fileName = "Our plans for the afternoon.pdf",
            error = "This file has not arrived. Keep the host nearby and try again.",
            canRetry = true,
        ),
    )
}

@Preview(device = "spec:width=390dp,height=844dp,dpi=420")
@Composable
@Suppress("unused") // Invoked reflectively by IDE previews and the screenshot scanner.
private fun CanvasFileCancellingPhonePreview() {
    FileActionPreview(
        CanvasFileActionUiState(CANCELLING_ACTION_PREVIEW_ID, CanvasFileActionKind.IMPORT_PHOTO, CanvasFileActionStage.CANCELLING),
    )
}

@Composable
private fun FileActionPreview(action: CanvasFileActionUiState) {
    AppTheme {
        CanvasWorkspaceScreen(
            CanvasWorkspaceUiState(
                shared = CanvasWorkspaceSharedState(isConnected = true, isHost = true),
                fileAction = action,
            ),
            {},
        )
    }
}

private const val DOWNLOAD_ACTION_PREVIEW_ID = 3L
private const val CANCELLING_ACTION_PREVIEW_ID = 4L
