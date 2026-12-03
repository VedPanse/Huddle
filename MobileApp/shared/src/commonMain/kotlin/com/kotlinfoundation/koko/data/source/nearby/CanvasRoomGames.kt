package com.kotlinfoundation.koko.data.source.nearby

import com.kotlinfoundation.koko.domain.canvas.CanvasHost
import com.kotlinfoundation.koko.domain.canvas.DrawGuessEngine
import com.kotlinfoundation.koko.domain.model.canvas.CanvasDocument
import com.kotlinfoundation.koko.domain.model.canvas.CanvasOperation
import com.kotlinfoundation.koko.domain.model.canvas.DrawGuessPhase
import com.kotlinfoundation.koko.domain.model.canvas.DrawGuessPlayer
import com.kotlinfoundation.koko.domain.model.canvas.DrawGuessRoundGallery
import com.kotlinfoundation.koko.domain.model.canvas.DrawGuessState
import kotlinx.coroutines.flow.MutableStateFlow

/**
 * Owns game authority and turn-tagged client recovery. Every call runs under the room mutex.
 * Recipient projections are the only path by which a current clue leaves the host.
 */
internal class CanvasRoomGames(
    private val state: MutableStateFlow<CanvasLiveState>,
    private val context: () -> CanvasRoomContext,
    private val nowMillis: () -> Long,
    private val send: suspend (String, CanvasWireMessage) -> Unit,
    queue: (CanvasRoomTransfer) -> Unit,
    applyCanvas: suspend (CanvasOperation, String, suspend () -> Unit) -> Unit,
    private val clearPreviews: (String) -> Unit,
    private val ensureTicker: () -> Unit,
) {
    private val games = linkedMapOf<String, DrawGuessState>()
    private val hosts = mutableMapOf<String, CanvasHost>()
    private val galleries = mutableMapOf<String, List<DrawGuessRoundGallery>>()
    private val creation: CanvasGameCreation =
        CanvasGameCreation(
            context = context,
            currentGames = { games.values.toList() },
            generation = { state.value.document.generation },
            applyCanvas = applyCanvas,
            install = { id, person, room ->
                val document = CanvasDocument(id = id)
                hosts[id] =
                    CanvasHost(
                        room.selfId,
                        document,
                        (context().members.values.map { it.id } + room.selfId).toSet(),
                        validateDocument = ::validateGameDocument,
                    )
                state.value = state.value.copy(gameDocuments = state.value.gameDocuments + (id to document))
                updateGame(DrawGuessEngine.lobby(id, DrawGuessPlayer(person.id, person.name)))
            },
        )

    fun cancelCreation(operationId: String) {
        creation.cancel(operationId)
    }

    val recovery = CanvasGameRecovery(state, context, send, clearPreviews)
    private val publisher = CanvasGamePublisher(context, games, hosts, galleries, send, queue)
    private val ink = CanvasGameInk(state, context, nowMillis, games, hosts, publisher::queueDocument, ::broadcast)

    val hasDrawingGames: Boolean
        get() = games.values.any { it.phase == DrawGuessPhase.DRAWING }

    fun updateParticipants() {
        val room = context()
        val participants =
            room.members.values
                .map { it.id }
                .toSet() + room.selfId
        hosts.values.forEach { it.updateParticipants(participants) }
    }

    suspend fun tick(now: Long) {
        games.keys.toList().forEach { id ->
            val old = games.getValue(id)
            val next = DrawGuessEngine.tick(old, now)
            if (next != old) updateGame(next)
        }
    }

    fun clear() {
        creation.clear()
        games.clear()
        hosts.clear()
        galleries.clear()
        recovery.clear()
    }

    /** Saved table references resume as empty lobbies, never as a previous turn or private clue. */
    suspend fun restoreLobbies(document: CanvasDocument) {
        val ids = restoredLobbyIds(document)
        val room = context()
        require(room.isHost) { "Only the host can prepare saved game tables." }
        clear()
        state.value =
            state.value.copy(
                games = emptyMap(),
                gameDocuments = emptyMap(),
                gamePreviews = emptyMap(),
                gameCanUndo = emptyMap(),
                gameCanRedo = emptyMap(),
            )
        val person = room.participant(room.selfId)
        ids.forEach { id ->
            val board = CanvasDocument(id = id)
            hosts[id] = CanvasHost(room.selfId, board, setOf(room.selfId), validateDocument = ::validateGameDocument)
            state.value = state.value.copy(gameDocuments = state.value.gameDocuments + (id to board))
            updateGame(DrawGuessEngine.lobby(id, DrawGuessPlayer(person.id, person.name)))
        }
    }

    fun validatePreviewActor(
        actor: String,
        gameId: String,
        clearing: Boolean,
    ) {
        val room = context()
        val game = if (room.isHost) games[gameId]?.let { DrawGuessEngine.project(it, actor) } else state.value.games[gameId]
        require(game != null && (clearing || (game.phase == DrawGuessPhase.DRAWING && game.artistId == actor))) {
            "Only the current artist can preview game ink."
        }
    }

    suspend fun snapshot(
        endpoint: String,
        gameId: String,
    ) {
        val game = games.getValue(gameId)
        publisher.sendProjection(endpoint, publisher.projection(game, context().members.getValue(endpoint).id))
        publisher.queueDocument(endpoint, hosts.getValue(game.id).document, game.turnIndex)
    }

    suspend fun action(
        actor: String,
        packet: CanvasGameRequest,
    ) {
        val room = context()
        when (packet.action) {
            "create" -> {
                creation.create(actor, packet.value)
            }

            "join" -> {
                val old = games.getValue(packet.gameId)
                val person = room.participant(actor)
                updateGame(DrawGuessEngine.join(old, DrawGuessPlayer(person.id, person.name)))
            }

            "start" -> {
                require(games.values.none { it.id != packet.gameId && it.phase == DrawGuessPhase.DRAWING }) {
                    "Finish the current game first."
                }
                updateGame(DrawGuessEngine.begin(games.getValue(packet.gameId), actor, nowMillis()))
            }

            "guess" -> {
                updateGame(DrawGuessEngine.guess(games.getValue(packet.gameId), actor, packet.value, nowMillis()))
            }

            "advance" -> {
                require(actor == room.selfId)
                val game = games.getValue(packet.gameId)
                updateGame(DrawGuessEngine.tick(game, maxOf(nowMillis(), game.endsAtMillis)))
            }

            "draw" -> {
                ink.apply(actor, packet)
            }

            "leave" -> {}

            // Leaving the focused game view does not end the shared room or publish private data.
            else -> {
                error("Unsupported game action.")
            }
        }
    }

    private suspend fun updateGame(next: DrawGuessState) {
        val room = context()
        val previous = games[next.id]
        val completedRound =
            previous?.phase == DrawGuessPhase.DRAWING &&
                (previous.turnIndex != next.turnIndex || next.phase == DrawGuessPhase.FINISHED)
        if (completedRound) {
            val rounds = galleries[next.id].orEmpty()
            if (rounds.none { it.roundIndex == previous.turnIndex }) {
                val document = hosts.getValue(next.id).document
                validateGameDocument(document)
                galleries[next.id] = rounds + DrawGuessRoundGallery(previous.turnIndex, previous.artistId, previous.word, document)
            }
        }
        val newDrawing = previous != null && previous.turnIndex != next.turnIndex
        if (newDrawing) {
            val document = CanvasDocument(id = next.id)
            hosts[next.id] =
                CanvasHost(
                    room.selfId,
                    document,
                    (room.members.values.map { it.id } + room.selfId).toSet(),
                    validateDocument = ::validateGameDocument,
                )
            state.value = state.value.copy(gameDocuments = state.value.gameDocuments + (next.id to document))
        }
        games[next.id] = next
        if (previous?.turnIndex != next.turnIndex || next.phase != DrawGuessPhase.DRAWING) clearPreviews(next.id)
        ensureTicker()
        recovery.acceptProjection(publisher.projection(next, room.selfId))
        if (newDrawing || previous == null) {
            val document = hosts.getValue(next.id).document
            room.members.keys.forEach { publisher.queueDocument(it, document, next.turnIndex) }
        }
        room.members.forEach { (endpoint, person) -> publisher.sendProjection(endpoint, publisher.projection(next, person.id)) }
    }

    suspend fun publish(endpoint: String) {
        val room = context()
        val actor = room.members.getValue(endpoint).id
        games.values.forEach { game ->
            publisher.sendProjection(endpoint, publisher.projection(game, actor))
            hosts[game.id]?.let { publisher.queueDocument(endpoint, it.document, game.turnIndex) }
        }
    }

    private suspend fun broadcast(packet: CanvasWireMessage) {
        val room = context()
        for (endpoint in room.members.keys) send(endpoint, packet)
    }
}
