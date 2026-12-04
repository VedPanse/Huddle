package com.kotlinfoundation.koko.presentation.components.canvas

import androidx.compose.runtime.Composable
import androidx.compose.ui.tooling.preview.Preview
import com.kotlinfoundation.koko.domain.model.OrbColor
import com.kotlinfoundation.koko.domain.model.canvas.CanvasDocument
import com.kotlinfoundation.koko.domain.model.canvas.CanvasPoint
import com.kotlinfoundation.koko.presentation.screens.canvasworkspace.CanvasAddKind
import com.kotlinfoundation.koko.presentation.screens.canvasworkspace.CanvasTextEditor
import com.kotlinfoundation.koko.presentation.screens.canvasworkspace.CanvasGameScoreUiState
import com.kotlinfoundation.koko.presentation.screens.canvasworkspace.CanvasGameUiState
import com.kotlinfoundation.koko.presentation.screens.canvasworkspace.CanvasRuler
import com.kotlinfoundation.koko.presentation.screens.canvasworkspace.CanvasPersonUiState
import com.kotlinfoundation.koko.presentation.screens.canvasworkspace.CanvasTool
import com.kotlinfoundation.koko.presentation.screens.canvasworkspace.CanvasViewport
import com.kotlinfoundation.koko.presentation.screens.canvasworkspace.CanvasWorkspaceScreen
import com.kotlinfoundation.koko.presentation.screens.canvasworkspace.CanvasWorkspaceSharedState
import com.kotlinfoundation.koko.presentation.screens.canvasworkspace.CanvasWorkspaceUiState

/** Fictional content belongs only to previews, never the live scene or persistence. */
internal fun canvasWorkspacePreviewState(compact: Boolean = false): CanvasWorkspaceUiState {
    val elements = canvasWorkspacePreviewElements()
    return CanvasWorkspaceUiState(
        shared =
            CanvasWorkspaceSharedState(
                document = CanvasDocument(revision = 6, elements = elements),
                userId = "alex",
                isConnected = true,
                isHost = true,
                canUndo = true,
                canStartGame = true,
                people =
                    listOf(
                        CanvasPersonUiState(
                            "alex",
                            "Alex",
                        ),
                        CanvasPersonUiState(
                            "mia",
                            "Mia",
                            OrbColor.ROSE,
                        ),
                        CanvasPersonUiState(
                            "sam",
                            "Sam",
                            OrbColor.GLACIER,
                        ),
                    ),
            ),
        viewport =
            CanvasViewport(
                center =
                    CanvasPoint(
                        x = 610.0,
                        y = 430.0,
                    ),
                zoom = if (compact) 0.34 else 0.78,
                width = if (compact) 390.0 else 1280.0,
                height = if (compact) 844.0 else 860.0,
            ),
        tool = CanvasTool.DRAW,
    )
}

@Preview(device = "spec:width=1280dp,height=860dp,dpi=160")
@Composable
@Suppress("unused") // Invoked reflectively by IDE previews and the screenshot scanner.
private fun CanvasWorkspaceDesktopPreview() {
    CanvasWorkspaceScreen(uiState = canvasWorkspacePreviewState(), onUiEvent = {})
}

@Preview(device = "spec:width=390dp,height=844dp,dpi=160")
@Composable
@Suppress("unused") // Invoked reflectively by IDE previews and the screenshot scanner.
private fun CanvasWorkspacePhonePreview() {
    CanvasWorkspaceScreen(uiState = canvasWorkspacePreviewState(true), onUiEvent = {})
}

@Preview(device = "spec:width=1280dp,height=860dp,dpi=160")
@Composable
@Suppress("unused") // Invoked reflectively by IDE previews and the screenshot scanner.
private fun CanvasWorkspaceSelectionPreview() {
    CanvasWorkspaceScreen(uiState = canvasWorkspacePreviewState().copy(tool = CanvasTool.SELECT, selection = setOf("note")), onUiEvent = {})
}

@Preview(device = "spec:width=390dp,height=844dp,dpi=160")
@Composable
@Suppress("unused") // Invoked reflectively by IDE previews and the screenshot scanner.
private fun CanvasWorkspaceInlineTextPhonePreview() {
    val state = canvasWorkspacePreviewState(true)
    CanvasWorkspaceScreen(
        state.copy(
            shared = state.shared.copy(document = CanvasDocument()),
            viewport = state.viewport.copy(zoom = 1.0),
            editor = CanvasTextEditor(CanvasAddKind.TEXT, "Meet here"),
        ),
        {},
    )
}

@Preview(device = "spec:width=390dp,height=844dp,dpi=160")
@Composable
@Suppress("unused") // Invoked reflectively by IDE previews and the screenshot scanner.
private fun CanvasWorkspaceGamePreview() {
    CanvasWorkspaceScreen(canvasWorkspaceGamePreviewState(), {})
}

@Preview(device = "spec:width=820dp,height=600dp,dpi=160")
@Composable
@Suppress("unused") // Invoked reflectively by IDE previews and the screenshot scanner.
private fun CanvasWorkspaceTabletPreview() {
    val state = canvasWorkspacePreviewState()
    CanvasWorkspaceScreen(state.copy(viewport = state.viewport.copy(width = 820.0, height = 600.0, zoom = 0.55)), {})
}

@Preview(device = "spec:width=820dp,height=600dp,dpi=160")
@Composable
@Suppress("unused") // Invoked reflectively by IDE previews and the screenshot scanner.
private fun CanvasRulerPreview() {
    val state = canvasWorkspacePreviewState()
    CanvasWorkspaceScreen(
        state.copy(
            viewport = state.viewport.copy(width = 820.0, height = 600.0),
            ruler = CanvasRuler(center = CanvasPoint(410.0, 340.0), angleDegrees = 11.0),
            drawModeEnabled = true,
        ),
        {},
    )
}

@Preview(device = "spec:width=320dp,height=640dp,dpi=160", fontScale = 1.3f)
@Composable
@Suppress("unused") // Invoked reflectively by IDE previews and the screenshot scanner.
private fun CanvasWorkspaceShortPhonePreview() {
    val state = canvasWorkspacePreviewState(true)
    CanvasWorkspaceScreen(state.copy(viewport = state.viewport.copy(width = 320.0, height = 640.0)), {})
}

@Preview(device = "spec:width=390dp,height=844dp,dpi=160")
@Composable
@Suppress("unused") // Invoked reflectively by IDE previews and the screenshot scanner.
private fun CanvasWorkspaceReadOnlyPreview() {
    val state = canvasWorkspacePreviewState(true)
    CanvasWorkspaceScreen(state.copy(shared = state.shared.copy(readOnly = true, isConnected = false)), {})
}

@Preview(device = "spec:width=1280dp,height=860dp,dpi=160")
@Composable
@Suppress("unused") // Invoked reflectively by IDE previews and the screenshot scanner.
private fun CanvasWorkspaceEmptyDesktopPreview() {
    val state = canvasWorkspacePreviewState()
    CanvasWorkspaceScreen(state.copy(shared = state.shared.copy(document = CanvasDocument())), {})
}

internal fun canvasWorkspaceGamePreviewState(): CanvasWorkspaceUiState {
    val state = canvasWorkspacePreviewState(true)
    val game =
        CanvasGameUiState(
            "game",
            document =
                CanvasDocument(
                    "game",
                    revision = 1,
                    elements =
                        listOf(
                            state.shared.document.elements
                                .first { it.id == "ink" },
                        ),
                ),
            artistId = "alex",
            secretWord = "mountain",
            turn = 1,
            joinedPersonIds =
                setOf(
                    "alex",
                    "mia",
                    "sam",
                ),
            isStarted = true,
            scores =
                listOf(
                    CanvasGameScoreUiState(
                        "alex",
                        "Alex",
                        100,
                    ),
                    CanvasGameScoreUiState(
                        "mia",
                        "Mia",
                        80,
                    ),
                    CanvasGameScoreUiState(
                        "sam",
                        "Sam",
                        60,
                    ),
                ),
        )
    return state.copy(shared = state.shared.copy(games = listOf(game)), activeGameId = "game")
}
