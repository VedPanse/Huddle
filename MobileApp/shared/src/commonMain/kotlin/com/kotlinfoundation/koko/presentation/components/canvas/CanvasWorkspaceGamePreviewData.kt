package com.kotlinfoundation.koko.presentation.components.canvas

import com.kotlinfoundation.koko.domain.model.canvas.CanvasDocument
import com.kotlinfoundation.koko.presentation.screens.canvasworkspace.CanvasGameScoreUiState
import com.kotlinfoundation.koko.presentation.screens.canvasworkspace.CanvasGameUiState
import com.kotlinfoundation.koko.presentation.screens.canvasworkspace.CanvasWorkspaceUiState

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
