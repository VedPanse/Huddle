package com.kotlinfoundation.koko.presentation.canvas

import com.kotlinfoundation.koko.data.source.nearby.CanvasLiveState
import com.kotlinfoundation.koko.domain.model.OrbColor
import com.kotlinfoundation.koko.domain.model.canvas.CanvasDocument
import com.kotlinfoundation.koko.domain.model.canvas.DrawGuessPhase
import com.kotlinfoundation.koko.domain.model.canvas.DrawGuessProjection
import com.kotlinfoundation.koko.domain.model.drawing.DrawingRoomState
import com.kotlinfoundation.koko.domain.model.drawing.RoomConnectionStatus
import com.kotlinfoundation.koko.domain.model.nearby.NearbyActivityPhase
import com.kotlinfoundation.koko.domain.model.nearby.NearbyPeopleState
import com.kotlinfoundation.koko.presentation.screens.canvasworkspace.CanvasGameScoreUiState
import com.kotlinfoundation.koko.presentation.screens.canvasworkspace.CanvasGameUiState
import com.kotlinfoundation.koko.presentation.screens.canvasworkspace.CanvasPersonUiState
import com.kotlinfoundation.koko.presentation.screens.canvasworkspace.CanvasPresenceUiState
import com.kotlinfoundation.koko.presentation.screens.canvasworkspace.CanvasWorkspaceSharedState

/** Maps already recipient-filtered game state; no client infers the host's private word. */
internal fun CanvasLiveState.asWorkspace(
    room: DrawingRoomState,
    nearby: NearbyPeopleState?,
): CanvasWorkspaceSharedState {
    val self = nearby?.profile
    val isCanvasOpen = nearby == null || nearby.activity?.phase == NearbyActivityPhase.CANVAS
    return CanvasWorkspaceSharedState(
        document = document,
        recoveryMessage = recoveryMessage,
        messageActivityId = availableMessageActivityId(room, nearby, isCanvasOpen),
        messages = messages,
        userId = self?.id ?: room.participantId.ifBlank { "local" },
        people = workspacePeople(room, nearby),
        assets = assets,
        presence = presence.map { CanvasPresenceUiState(it.personId, it.cursor, it.viewport) },
        previews = previews,
        canUndo = canUndo,
        canRedo = canRedo,
        isConnected = room.status == RoomConnectionStatus.CONNECTED && ready && isCanvasOpen,
        isOpening =
            nearby != null && room.status == RoomConnectionStatus.CONNECTED && isCanvasOpen && !ready &&
                recoveryMessage == null && error == null,
        isHost = room.isHost,
        readOnly = room.status != RoomConnectionStatus.CONNECTED || !ready,
        leases = leases,
        canStartGame = room.isHost && room.status == RoomConnectionStatus.CONNECTED,
        canPassHosting = canPassHosting(room, nearby),
        games =
            games.values.map { game ->
                projectGame(game, room)
            },
    )
}

private fun CanvasLiveState.availableMessageActivityId(
    room: DrawingRoomState,
    nearby: NearbyPeopleState?,
    isCanvasOpen: Boolean,
): String? =
    nearby?.activity?.id?.takeIf {
        messagingAvailable && ready && isCanvasOpen && room.status == RoomConnectionStatus.CONNECTED
    }

private fun CanvasLiveState.canPassHosting(
    room: DrawingRoomState,
    nearby: NearbyPeopleState?,
): Boolean {
    val connectedHost = room.isHost && ready && room.status == RoomConnectionStatus.CONNECTED
    val openNativeCanvas = nearby?.activity?.phase == NearbyActivityPhase.CANVAS && nearby.hostHandoff == null
    return connectedHost && openNativeCanvas && games.values.none { it.phase == DrawGuessPhase.DRAWING }
}

private fun CanvasLiveState.projectGame(
    game: DrawGuessProjection,
    room: DrawingRoomState,
): CanvasGameUiState =
    CanvasGameUiState(
        id = game.id,
        document = gameDocuments[game.id] ?: CanvasDocument(id = game.id),
        previews = gamePreviews[game.id].orEmpty(),
        artistId = game.artistId.takeIf { game.phase == DrawGuessPhase.DRAWING },
        secretWord = game.secretWord,
        turn = game.turnNumber,
        deadlineEpochMillis = game.endsAtMillis.takeIf { game.phase == DrawGuessPhase.DRAWING },
        scores = game.players.map { CanvasGameScoreUiState(it.id, it.name, game.scores[it.id] ?: 0) },
        guessedPersonIds = game.guessedPlayerIds,
        isStarted = game.phase != DrawGuessPhase.LOBBY,
        joinedPersonIds = game.players.map { it.id }.toSet(),
        guesses =
            game.guesses.filterNot { it.correct }.map { guess ->
                "${game.players.firstOrNull { it.id == guess.playerId }?.name.orEmpty()}: ${guess.text}"
            },
        lastRevealedWord = game.lastRevealedWord,
        canStart = room.isHost && game.phase == DrawGuessPhase.LOBBY && game.players.size >= 2,
        canAdvance = false,
        isFinished = game.isFinished,
        gallery = game.gallery,
        canUndo = gameCanUndo[game.id] == true,
        canRedo = gameCanRedo[game.id] == true,
    )

private fun workspacePeople(
    room: DrawingRoomState,
    nearby: NearbyPeopleState?,
): List<CanvasPersonUiState> {
    val self = nearby?.profile
    val profiles = nearby?.people.orEmpty().associateBy { it.profile.id }
    return room.participants.map { person ->
        val profile = if (person.id == self?.id) self else profiles[person.id]?.profile
        CanvasPersonUiState(person.id, person.name, profile?.orbColor ?: OrbColor.EMERALD, profile?.photoBytes.orEmpty())
    }
}
