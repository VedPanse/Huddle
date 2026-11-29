package com.kotlinfoundation.koko.presentation.components.canvas

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.kotlinfoundation.koko.presentation.components.huddle.HuddlePalette
import com.kotlinfoundation.koko.presentation.components.huddle.HuddleStyle
import com.kotlinfoundation.koko.presentation.screens.canvasworkspace.CanvasGameAction
import com.kotlinfoundation.koko.presentation.screens.canvasworkspace.CanvasGameUiState
import com.kotlinfoundation.koko.presentation.screens.canvasworkspace.CanvasWorkspaceUiEvent
import com.kotlinfoundation.koko.presentation.screens.canvasworkspace.CanvasWorkspaceUiState

/** A separate table board: watching a table never silently joins its roster. */
@Composable
internal fun CanvasGameHeader(
    state: CanvasWorkspaceUiState,
    onEvent: (CanvasWorkspaceUiEvent) -> Unit,
    compact: Boolean,
) {
    val game = state.activeGame ?: return
    val joined = state.shared.userId in game.joinedPersonIds
    CanvasCard(Modifier.fillMaxWidth().testTag("canvas-game-table")) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(
                canvasText(CanvasCopy.DrawGuess),
                color = HuddleStyle.colors.ink,
                style = MaterialTheme.typography.titleSmall,
                modifier = Modifier.weight(1f),
            )
            CanvasButton(canvasText(CanvasCopy.GameBack), { onEvent(CanvasWorkspaceUiEvent.FocusGame(null)) })
        }
        if (game.isFinished) {
            Text(canvasText(CanvasCopy.GameFinished), color = HuddlePalette.orbital.accent, style = MaterialTheme.typography.titleSmall)
        } else if (!game.isStarted) {
            CanvasGameLobby(game = game, state = state, onEvent = onEvent, joined = joined)
        } else {
            CanvasActiveGame(game = game, state = state, onEvent = onEvent, compact = compact)
        }
        CanvasGameResults(game, onEvent)
    }
}

private const val MILLIS_PER_GAME_SECOND = 1000

@Composable
private fun CanvasGuessStatus(
    game: CanvasGameUiState,
    state: CanvasWorkspaceUiState,
    onEvent: (CanvasWorkspaceUiEvent) -> Unit,
    compact: Boolean,
) {
    val joined = state.shared.userId in game.joinedPersonIds
    val isArtist = game.artistId == state.shared.userId
    val guessed = state.shared.userId in game.guessedPersonIds
    if (!isArtist && joined) {
        if (guessed) {
            Text(
                canvasText(CanvasCopy.GameGuessed),
                color = HuddlePalette.orbital.accent,
                style = MaterialTheme.typography.bodySmall,
            )
        } else {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    state.guess,
                    {
                        onEvent(CanvasWorkspaceUiEvent.GuessChanged(it))
                    },
                    Modifier.weight(1f).widthIn(max = if (compact) 300.dp else 480.dp).testTag("canvas-game-guess"),
                    placeholder = {
                        Text(canvasText(CanvasCopy.GameGuess))
                    },
                    singleLine = true,
                    textStyle = MaterialTheme.typography.bodySmall,
                )
                CanvasButton(
                    canvasText(CanvasCopy.GameSubmit),
                    { onEvent(CanvasWorkspaceUiEvent.SubmitGuess) },
                    enabled =
                        state.guess.isNotBlank() && state.shared.isConnected,
                    strong = true,
                )
            }
        }
    }
}

@Composable
private fun CanvasGameLobby(
    game: CanvasGameUiState,
    state: CanvasWorkspaceUiState,
    onEvent: (CanvasWorkspaceUiEvent) -> Unit,
    joined: Boolean,
) {
    Text(
        canvasText(CanvasCopy.GamePlayers, game.joinedPersonIds.size),
        style = MaterialTheme.typography.bodySmall,
        color = HuddleStyle.colors.muted,
    )
    Row {
        if (!joined) {
            CanvasButton(
                canvasText(CanvasCopy.GameJoin),
                {
                    onEvent(CanvasWorkspaceUiEvent.GameAction(CanvasGameAction.Join(game.id)))
                },
                enabled = state.shared.isConnected,
                strong = true,
            )
        }
        if (game.canStart) {
            CanvasButton(
                canvasText(CanvasCopy.GameStart),
                { onEvent(CanvasWorkspaceUiEvent.GameAction(CanvasGameAction.Start(game.id))) },
                enabled =
                    game.joinedPersonIds.size >= 2 && state.shared.isConnected,
                strong = true,
            )
        }
        if (joined) {
            CanvasButton(
                canvasText(CanvasCopy.Leave),
                {
                    onEvent(CanvasWorkspaceUiEvent.GameAction(CanvasGameAction.Leave(game.id)))
                },
                enabled = state.shared.isConnected,
            )
        }
    }
    Text(
        canvasText(
            if (game.joinedPersonIds.size <
                2
            ) {
                CanvasCopy.GameNeedPlayers
            } else {
                CanvasCopy.GameWait
            },
        ),
        color = HuddleStyle.colors.muted,
        style = MaterialTheme.typography.labelSmall,
    )
}

@Composable
private fun CanvasActiveGame(
    game: CanvasGameUiState,
    state: CanvasWorkspaceUiState,
    onEvent: (CanvasWorkspaceUiEvent) -> Unit,
    compact: Boolean,
) {
    val isArtist = game.artistId == state.shared.userId
    val name =
        state.shared.people
            .firstOrNull { it.id == game.artistId }
            ?.name ?: ""
    Text(
        if (isArtist &&
            game.secretWord != null
        ) {
            canvasText(CanvasCopy.GameWord, game.secretWord)
        } else {
            canvasText(CanvasCopy.GameArtist, name)
        },
        color = HuddlePalette.orbital.accent,
        style = MaterialTheme.typography.titleSmall,
    )
    game.deadlineEpochMillis?.let { deadline ->
        val now = rememberCanvasTime(true)
        Text(
            canvasText(CanvasCopy.GameRemaining, ((deadline - now).coerceAtLeast(0) / MILLIS_PER_GAME_SECOND).toInt()),
            color = HuddleStyle.colors.muted,
            style = MaterialTheme.typography.labelSmall,
        )
    }
    CanvasGuessStatus(game = game, state = state, onEvent = onEvent, compact = compact)
    if (game.canAdvance) {
        CanvasButton(
            canvasText(CanvasCopy.GameNext),
            {
                onEvent(CanvasWorkspaceUiEvent.GameAction(CanvasGameAction.Advance(game.id)))
            },
            enabled = state.shared.isConnected,
        )
    }
}

@Composable
private fun CanvasGameResults(
    game: CanvasGameUiState,
    onEvent: (CanvasWorkspaceUiEvent) -> Unit,
) {
    Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(18.dp)) {
        game.scores.sortedByDescending { it.score }.forEach { score ->
            Text(
                "${score.name}  ${score.score}",
                color =
                    if (score.personId in
                        game.guessedPersonIds
                    ) {
                        HuddlePalette.orbital.accent
                    } else {
                        HuddleStyle.colors.muted
                    },
                style = MaterialTheme.typography.labelSmall,
            )
        }
    }
    if (game.gallery.isNotEmpty()) {
        Text(canvasText(CanvasCopy.GameGallery), color = HuddleStyle.colors.muted, style = MaterialTheme.typography.labelSmall)
        Row(Modifier.horizontalScroll(rememberScrollState())) {
            game.gallery.forEach { round ->
                CanvasButton(
                    "${round.roundIndex + 1} · ${round.word}",
                    { onEvent(CanvasWorkspaceUiEvent.ShowGameGallery(round.roundIndex)) },
                )
            }
        }
    }
    game.guesses.takeLast(2).forEach { Text(it, color = HuddleStyle.colors.muted, style = MaterialTheme.typography.labelSmall) }
}
