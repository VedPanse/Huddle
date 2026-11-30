package com.kotlinfoundation.koko.presentation.components.canvas

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.size
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.kotlinfoundation.koko.domain.model.canvas.CanvasConnectFour
import com.kotlinfoundation.koko.domain.model.canvas.CanvasElement
import com.kotlinfoundation.koko.domain.model.canvas.CanvasWidgetAction
import com.kotlinfoundation.koko.generated.resources.Res
import com.kotlinfoundation.koko.generated.resources.canvas_connect_four_column
import com.kotlinfoundation.koko.generated.resources.canvas_connect_four_draw
import com.kotlinfoundation.koko.generated.resources.canvas_connect_four_gold
import com.kotlinfoundation.koko.generated.resources.canvas_connect_four_join
import com.kotlinfoundation.koko.generated.resources.canvas_connect_four_new
import com.kotlinfoundation.koko.generated.resources.canvas_connect_four_open
import com.kotlinfoundation.koko.generated.resources.canvas_connect_four_player
import com.kotlinfoundation.koko.generated.resources.canvas_connect_four_red
import com.kotlinfoundation.koko.generated.resources.canvas_connect_four_turn
import com.kotlinfoundation.koko.generated.resources.canvas_connect_four_waiting
import com.kotlinfoundation.koko.generated.resources.canvas_connect_four_winner
import com.kotlinfoundation.koko.generated.resources.canvas_connect_four_your_turn
import com.kotlinfoundation.koko.presentation.components.huddle.HuddleStyle
import com.kotlinfoundation.koko.presentation.components.huddle.huddlePointer
import com.kotlinfoundation.koko.presentation.screens.canvasworkspace.CanvasWorkspaceUiEvent
import com.kotlinfoundation.koko.presentation.screens.canvasworkspace.CanvasWorkspaceUiState
import org.jetbrains.compose.resources.stringResource

/** Renders canonical public game state and emits intents; seat and turn authority stay at the host. */
@Composable
internal fun CanvasConnectFourContent(
    element: CanvasElement,
    game: CanvasConnectFour,
    state: CanvasWorkspaceUiState,
    onEvent: (CanvasWorkspaceUiEvent) -> Unit,
    enabled: Boolean,
) {
    Text(canvasText(CanvasCopy.ConnectFour), color = HuddleStyle.colors.ink, style = MaterialTheme.typography.titleSmall)
    Text(
        connectFourStatus(game, state),
        color = HuddleStyle.colors.muted,
        style = MaterialTheme.typography.bodySmall,
        modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
    )
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
        repeat(CanvasConnectFour.PLAYER_COUNT) { seat -> ConnectFourSeat(game, state, seat, Modifier.weight(1f)) }
    }
    ConnectFourBoard(game, enabled && game.currentPlayerId == state.shared.userId) { column ->
        onEvent(CanvasWorkspaceUiEvent.WidgetAction(element.id, CanvasWidgetAction.PlayConnectFour(column), element.version))
    }
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        if (game.players.size < CanvasConnectFour.PLAYER_COUNT && state.shared.userId !in game.players) {
            CanvasButton(
                stringResource(Res.string.canvas_connect_four_join),
                { onEvent(CanvasWorkspaceUiEvent.WidgetAction(element.id, CanvasWidgetAction.JoinConnectFour, element.version)) },
                Modifier.testTag("connect-four-join-${element.id}"),
                enabled = enabled,
                strong = true,
            )
        }
        if (game.players.isNotEmpty()) {
            CanvasButton(
                stringResource(Res.string.canvas_connect_four_new),
                { onEvent(CanvasWorkspaceUiEvent.WidgetAction(element.id, CanvasWidgetAction.ResetConnectFour, element.version)) },
                Modifier.testTag("connect-four-new-${element.id}"),
                enabled = enabled && (state.shared.userId in game.players || game.isFinished),
            )
        }
    }
}

@Composable
private fun ConnectFourBoard(
    game: CanvasConnectFour,
    canPlay: Boolean,
    onColumn: (Int) -> Unit,
) {
    Box(Modifier.fillMaxWidth().aspectRatio(CanvasConnectFour.COLUMNS.toFloat() / CanvasConnectFour.ROWS)) {
        Canvas(Modifier.fillMaxSize()) { drawConnectFourBoard(game) }
        Row(Modifier.fillMaxSize()) {
            repeat(CanvasConnectFour.COLUMNS) { column ->
                val description = stringResource(Res.string.canvas_connect_four_column, column + 1)
                val enabled = canPlay && game.cells[column] == 0
                Box(
                    Modifier
                        .weight(1f)
                        .fillMaxHeight()
                        .testTag("connect-four-column-$column")
                        .huddlePointer(enabled)
                        .clickable(enabled = enabled, role = Role.Button) { onColumn(column) }
                        .semantics { contentDescription = description },
                )
            }
        }
    }
}

@Composable
private fun ConnectFourSeat(
    game: CanvasConnectFour,
    state: CanvasWorkspaceUiState,
    seat: Int,
    modifier: Modifier = Modifier,
) {
    val name =
        game.players.getOrNull(seat)?.let { connectFourPlayerName(it, state, seat) }
            ?: stringResource(Res.string.canvas_connect_four_open)
    Column(modifier, verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            Canvas(Modifier.size(10.dp)) { drawCircle(connectFourDiscColor(seat + 1)) }
            Text(
                stringResource(if (seat == 0) Res.string.canvas_connect_four_red else Res.string.canvas_connect_four_gold),
                color = HuddleStyle.colors.muted,
                style = MaterialTheme.typography.labelSmall,
            )
        }
        Text(
            name,
            color = HuddleStyle.colors.ink,
            style = MaterialTheme.typography.bodySmall,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
private fun connectFourStatus(
    game: CanvasConnectFour,
    state: CanvasWorkspaceUiState,
): String {
    val winner = game.winnerIndex
    return when {
        winner != null -> {
            stringResource(
                Res.string.canvas_connect_four_winner,
                connectFourPlayerName(game.players[winner], state, winner),
            )
        }

        game.isDraw -> {
            stringResource(Res.string.canvas_connect_four_draw)
        }

        game.players.size < CanvasConnectFour.PLAYER_COUNT -> {
            stringResource(Res.string.canvas_connect_four_waiting)
        }

        game.currentPlayerId == state.shared.userId -> {
            stringResource(Res.string.canvas_connect_four_your_turn)
        }

        else -> {
            stringResource(
                Res.string.canvas_connect_four_turn,
                connectFourPlayerName(requireNotNull(game.currentPlayerId), state, game.moves.size % CanvasConnectFour.PLAYER_COUNT),
            )
        }
    }
}

@Composable
private fun connectFourPlayerName(
    id: String,
    state: CanvasWorkspaceUiState,
    seat: Int,
): String =
    state.shared.people
        .firstOrNull { it.id == id }
        ?.name ?: stringResource(Res.string.canvas_connect_four_player, seat + 1)
