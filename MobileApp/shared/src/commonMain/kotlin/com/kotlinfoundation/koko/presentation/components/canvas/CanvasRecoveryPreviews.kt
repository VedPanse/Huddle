package com.kotlinfoundation.koko.presentation.components.canvas

import androidx.compose.runtime.Composable
import androidx.compose.ui.tooling.preview.Preview
import com.kotlinfoundation.koko.designsystem.theme.AppTheme
import com.kotlinfoundation.koko.domain.model.canvas.CanvasBounds
import com.kotlinfoundation.koko.domain.model.canvas.CanvasContent
import com.kotlinfoundation.koko.domain.model.canvas.CanvasDocument
import com.kotlinfoundation.koko.domain.model.canvas.CanvasElement
import com.kotlinfoundation.koko.domain.model.canvas.CanvasPoint
import com.kotlinfoundation.koko.presentation.screens.canvasworkspace.CanvasPersonUiState
import com.kotlinfoundation.koko.presentation.screens.canvasworkspace.CanvasTool
import com.kotlinfoundation.koko.presentation.screens.canvasworkspace.CanvasViewport
import com.kotlinfoundation.koko.presentation.screens.canvasworkspace.CanvasWorkspaceScreen
import com.kotlinfoundation.koko.presentation.screens.canvasworkspace.CanvasWorkspaceSharedState
import com.kotlinfoundation.koko.presentation.screens.canvasworkspace.CanvasWorkspaceUiState

@Preview(device = "spec:width=390dp,height=844dp,dpi=160")
@Composable
@Suppress("unused") // Invoked reflectively by IDE previews and the screenshot scanner.
private fun CanvasRecoveryWorkspacePhonePreview() {
    AppTheme { CanvasWorkspaceScreen(recoveryWorkspaceState(compact = true), {}) }
}

@Preview(device = "spec:width=1280dp,height=900dp,dpi=160")
@Composable
@Suppress("unused") // Invoked reflectively by IDE previews and the screenshot scanner.
private fun CanvasRecoveryWorkspaceDesktopPreview() {
    AppTheme { CanvasWorkspaceScreen(recoveryWorkspaceState(compact = false), {}) }
}

private fun recoveryWorkspaceState(compact: Boolean): CanvasWorkspaceUiState {
    val document =
        CanvasDocument(
            id = "recovery-preview",
            revision = ACCEPTED_PREVIEW_REVISION,
            elements =
                listOf(
                    CanvasElement(
                        "our-next-idea",
                        "ved",
                        CanvasBounds(NOTE_LEFT, NOTE_TOP, NOTE_WIDTH, NOTE_HEIGHT),
                        CanvasContent.Note("A place for our next idea.\n\nSketch, share, make something together."),
                        version = NOTE_VERSION,
                    ),
                ),
        )
    return CanvasWorkspaceUiState(
        shared =
            CanvasWorkspaceSharedState(
                document = document,
                userId = "mia",
                people = listOf(CanvasPersonUiState("ved", "Ved"), CanvasPersonUiState("mia", "Mia")),
                readOnly = true,
                recoveryMessage = "Waiting for another nearby participant to confirm the latest shared work. Your canvas stays here.",
            ),
        viewport =
            CanvasViewport(
                center = CanvasPoint(NOTE_LEFT + NOTE_WIDTH / 2, NOTE_TOP + NOTE_HEIGHT / 2),
                zoom = if (compact) PHONE_ZOOM else DESKTOP_ZOOM,
                width = if (compact) PHONE_WIDTH else DESKTOP_WIDTH - DESKTOP_SIDEBAR_WIDTH,
                height = if (compact) PHONE_HEIGHT else DESKTOP_HEIGHT,
            ),
        sidebarVisible = !compact,
        tool = CanvasTool.SELECT,
    )
}

private const val ACCEPTED_PREVIEW_REVISION = 4L
private const val NOTE_VERSION = 2L
private const val NOTE_LEFT = 320.0
private const val NOTE_TOP = 300.0
private const val NOTE_WIDTH = 300.0
private const val NOTE_HEIGHT = 180.0
private const val PHONE_WIDTH = 390.0
private const val PHONE_HEIGHT = 844.0
private const val DESKTOP_WIDTH = 1280.0
private const val DESKTOP_HEIGHT = 900.0
private const val DESKTOP_SIDEBAR_WIDTH = 216.0
private const val PHONE_ZOOM = 0.7
private const val DESKTOP_ZOOM = 0.9
