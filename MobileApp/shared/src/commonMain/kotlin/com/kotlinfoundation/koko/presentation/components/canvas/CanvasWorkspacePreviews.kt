package com.kotlinfoundation.koko.presentation.components.canvas

import androidx.compose.runtime.Composable
import androidx.compose.ui.tooling.preview.Preview
import com.kotlinfoundation.koko.domain.model.OrbColor
import com.kotlinfoundation.koko.domain.model.canvas.CanvasBounds
import com.kotlinfoundation.koko.domain.model.canvas.CanvasContent
import com.kotlinfoundation.koko.domain.model.canvas.CanvasDocument
import com.kotlinfoundation.koko.domain.model.canvas.CanvasElement
import com.kotlinfoundation.koko.domain.model.canvas.CanvasPoint
import com.kotlinfoundation.koko.domain.model.canvas.CanvasShapeKind
import com.kotlinfoundation.koko.domain.model.canvas.CanvasWidget
import com.kotlinfoundation.koko.presentation.screens.canvasworkspace.CanvasGameScoreUiState
import com.kotlinfoundation.koko.presentation.screens.canvasworkspace.CanvasGameUiState
import com.kotlinfoundation.koko.presentation.screens.canvasworkspace.CanvasPersonUiState
import com.kotlinfoundation.koko.presentation.screens.canvasworkspace.CanvasTool
import com.kotlinfoundation.koko.presentation.screens.canvasworkspace.CanvasViewport
import com.kotlinfoundation.koko.presentation.screens.canvasworkspace.CanvasWorkspaceScreen
import com.kotlinfoundation.koko.presentation.screens.canvasworkspace.CanvasWorkspaceSharedState
import com.kotlinfoundation.koko.presentation.screens.canvasworkspace.CanvasWorkspaceUiState

/** Fictional content belongs only to previews, never the live scene or persistence. */
internal fun canvasWorkspacePreviewState(compact: Boolean = false): CanvasWorkspaceUiState {
    val elements =
        listOf(
            CanvasElement(
                "frame",
                "alex",
                CanvasBounds(
                    120.0,
                    140.0,
                    1000.0,
                    640.0,
                ),
                CanvasContent.Frame("SATURDAY, UNPLANNED"),
                zIndex = 0,
                version = 1,
            ),
            CanvasElement(
                "title",
                "alex",
                CanvasBounds(
                    180.0,
                    180.0,
                    600.0,
                    80.0,
                ),
                CanvasContent.Text(
                    "Good things start here.",
                    0xFFF2F1EB,
                    32.0,
                ),
                zIndex = 1,
                version = 1,
            ),
            CanvasElement(
                "note",
                "mia",
                CanvasBounds(
                    190.0,
                    340.0,
                    250.0,
                    230.0,
                ),
                CanvasContent.Note("No agenda.\nJust us, a few ideas,\nand the whole afternoon."),
                rotationDegrees = -4.0,
                zIndex = 2,
                version = 1,
            ),
            CanvasElement(
                "ink",
                "alex",
                CanvasBounds(
                    530.0,
                    340.0,
                    370.0,
                    180.0,
                ),
                CanvasContent.Ink(
                    listOf(
                        CanvasPoint(
                            0.0,
                            0.65,
                        ),
                        CanvasPoint(
                            0.15,
                            0.3,
                        ),
                        CanvasPoint(
                            0.3,
                            0.7,
                        ),
                        CanvasPoint(
                            0.5,
                            0.15,
                        ),
                        CanvasPoint(
                            0.7,
                            0.8,
                        ),
                        CanvasPoint(
                            0.85,
                            0.25,
                        ),
                        CanvasPoint(
                            1.0,
                            0.6,
                        ),
                    ),
                    0xFFA9F4C5,
                    4.0,
                ),
                zIndex = 3,
                version = 1,
            ),
            CanvasElement(
                "ellipse",
                "mia",
                CanvasBounds(
                    750.0,
                    550.0,
                    190.0,
                    140.0,
                ),
                CanvasContent.Shape(
                    CanvasShapeKind.ELLIPSE,
                    0x1239AE7C,
                    0xFF93ACFF,
                ),
                rotationDegrees = -12.0,
                zIndex = 4,
                version = 1,
            ),
            CanvasElement(
                "dice",
                "sam",
                CanvasBounds(
                    510.0,
                    580.0,
                    160.0,
                    160.0,
                ),
                CanvasContent.Widget(CanvasWidget.Dice(4)),
                zIndex = 5,
                version = 1,
            ),
        )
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
                CanvasPoint(
                    610.0,
                    430.0,
                ),
                if (compact) 0.34 else 0.78,
                if (compact) 390.0 else 1064.0,
                if (compact) 844.0 else 860.0,
            ),
        tool = CanvasTool.DRAW,
    )
}

@Preview(device = "spec:width=1280dp,height=860dp,dpi=160")
@Composable
private fun CanvasWorkspaceDesktopPreview() {
    CanvasWorkspaceScreen(uiState = canvasWorkspacePreviewState(), onUiEvent = {})
}

@Preview(device = "spec:width=390dp,height=844dp,dpi=160")
@Composable
private fun CanvasWorkspacePhonePreview() {
    CanvasWorkspaceScreen(uiState = canvasWorkspacePreviewState(true), onUiEvent = {})
}

@Preview(device = "spec:width=1280dp,height=860dp,dpi=160")
@Composable
private fun CanvasWorkspaceSelectionPreview() {
    CanvasWorkspaceScreen(uiState = canvasWorkspacePreviewState().copy(tool = CanvasTool.SELECT, selection = setOf("note")), onUiEvent = {})
}

@Preview(device = "spec:width=390dp,height=844dp,dpi=160")
@Composable
private fun CanvasWorkspaceGamePreview() {
    CanvasWorkspaceScreen(canvasWorkspaceGamePreviewState(), {})
}

@Preview(device = "spec:width=820dp,height=600dp,dpi=160")
@Composable
private fun CanvasWorkspaceTabletPreview() {
    val state = canvasWorkspacePreviewState()
    CanvasWorkspaceScreen(state.copy(viewport = state.viewport.copy(width = 820.0, height = 600.0, zoom = 0.55)), {})
}

@Preview(device = "spec:width=320dp,height=640dp,dpi=160", fontScale = 1.3f)
@Composable
private fun CanvasWorkspaceShortPhonePreview() {
    val state = canvasWorkspacePreviewState(true)
    CanvasWorkspaceScreen(state.copy(viewport = state.viewport.copy(width = 320.0, height = 640.0)), {})
}

@Preview(device = "spec:width=390dp,height=844dp,dpi=160")
@Composable
private fun CanvasWorkspaceReadOnlyPreview() {
    val state = canvasWorkspacePreviewState(true)
    CanvasWorkspaceScreen(state.copy(shared = state.shared.copy(readOnly = true, isConnected = false)), {})
}

@Preview(device = "spec:width=1280dp,height=860dp,dpi=160")
@Composable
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
