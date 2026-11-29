package com.kotlinfoundation.koko.data.source.nearby

import com.benasher44.uuid.uuid4
import com.kotlinfoundation.koko.data.source.local.canvas.CanvasDocumentCodec
import com.kotlinfoundation.koko.domain.canvas.CanvasHost
import com.kotlinfoundation.koko.domain.canvas.DrawGuessEngine
import com.kotlinfoundation.koko.domain.model.canvas.CanvasBounds
import com.kotlinfoundation.koko.domain.model.canvas.CanvasCommand
import com.kotlinfoundation.koko.domain.model.canvas.CanvasContent
import com.kotlinfoundation.koko.domain.model.canvas.CanvasDocument
import com.kotlinfoundation.koko.domain.model.canvas.CanvasElement
import com.kotlinfoundation.koko.domain.model.canvas.CanvasLimits
import com.kotlinfoundation.koko.domain.model.canvas.CanvasOperation
import com.kotlinfoundation.koko.domain.model.canvas.DrawGuessPhase
import com.kotlinfoundation.koko.domain.model.canvas.DrawGuessPlayer
import com.kotlinfoundation.koko.domain.model.canvas.DrawGuessProjection
import com.kotlinfoundation.koko.domain.model.canvas.DrawGuessRoundGallery
import com.kotlinfoundation.koko.domain.model.canvas.DrawGuessState
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.serialization.decodeFromString
import kotlinx.serialization.encodeToString

/**
 * Owns game authority and turn-tagged client recovery. Every call runs under the room mutex.
 * Recipient projections are the only path by which a current clue leaves the host.
 */
internal class CanvasRoomGames(
    private val state: MutableStateFlow<CanvasLiveState>,
    private val context: () -> CanvasRoomContext,
    private val nowMillis: () -> Long,
    private val send: suspend (String, CanvasWireMessage) -> Unit,
    private val queue: (CanvasRoomTransfer) -> Unit,
    private val applyCanvas: suspend (CanvasOperation, String) -> Unit,
    private val clearPreviews: (String) -> Unit,
    private val ensureTicker: () -> Unit,
) {
    private val games = linkedMapOf<String, DrawGuessState>()
    private val hosts = mutableMapOf<String, CanvasHost>()
    private val galleries = mutableMapOf<String, List<DrawGuessRoundGallery>>()
    private val pendingDocuments = mutableMapOf<Pair<String, Int>, PendingGameDocument>()
    private val pendingDeltas = mutableListOf<CanvasGameDeltaResponse>()
    private val requestedSnapshots = mutableSetOf<Pair<String, Int>>()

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
        games.clear()
        hosts.clear()
        galleries.clear()
        pendingDocuments.clear()
        pendingDeltas.clear()
        requestedSnapshots.clear()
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
        sendGameProjection(endpoint, projection(game, context().members.getValue(endpoint).id))
        queueGameDocument(endpoint, hosts.getValue(game.id).document, game.turnIndex)
    }

    suspend fun acceptDocument(blob: CanvasBlobAssembler.Completed) {
        val document = CanvasDocumentCodec.decode(blob.bytes.decodeToString(throwOnInvalidSequence = true))
        val metadata = canvasRoomMetadataJson.decodeFromString<CanvasGameDocumentMetadataResponse>(blob.metadata)
        require(metadata.gameId == document.id && metadata.turnIndex in 0..7) { "Invalid round drawing metadata." }
        validateGameDocument(document)
        val current = state.value.games[document.id]
        if (current != null && metadata.turnIndex < current.turnIndex) return
        if (current == null || metadata.turnIndex > current.turnIndex) {
            require(pendingDocuments.size < 16 || (document.id to metadata.turnIndex) in pendingDocuments) {
                "Too many pending round drawings."
            }
            pendingDocuments[document.id to metadata.turnIndex] = PendingGameDocument(document, metadata.canUndo, metadata.canRedo)
        } else {
            val previous = state.value.gameDocuments[document.id]
            if (previous == null || document.revision >= previous.revision) {
                state.value =
                    state.value.copy(
                        gameDocuments = state.value.gameDocuments + (document.id to document),
                        gameCanUndo = state.value.gameCanUndo + (document.id to metadata.canUndo),
                        gameCanRedo = state.value.gameCanRedo + (document.id to metadata.canRedo),
                    )
            }
            requestedSnapshots.remove(document.id to metadata.turnIndex)
            drainGameDeltas(document.id, metadata.turnIndex)
        }
    }

    suspend fun action(
        actor: String,
        packet: CanvasGameRequest,
    ) {
        val room = context()
        when (packet.action) {
            "create" -> {
                require(actor == room.selfId && room.isHost) { "Only the host can create a game." }
                require(games.size < 8) { "This huddle has reached its saved game limit." }
                require(games.values.none { it.phase != DrawGuessPhase.FINISHED }) { "Finish the current game first." }
                val id = uuid4().toString()
                val person = room.participant(actor)
                val center =
                    packet.value
                        .split(',')
                        .mapNotNull { it.toDoubleOrNull() }
                        .takeIf { it.size == 2 } ?: listOf(512.0, 384.0)
                val element =
                    CanvasElement(
                        uuid4().toString(),
                        actor,
                        CanvasBounds(center[0] - 180, center[1] - 120, 360.0, 240.0),
                        CanvasContent.Activity(id),
                    )
                applyCanvas(CanvasOperation(uuid4().toString(), state.value.document.generation, CanvasCommand.Add(element)), actor)
                hosts[id] =
                    CanvasHost(
                        room.selfId,
                        CanvasDocument(id = id),
                        (room.members.values.map { it.id } + room.selfId).toSet(),
                        validateDocument = ::validateGameDocument,
                    )
                updateGame(DrawGuessEngine.lobby(id, DrawGuessPlayer(person.id, person.name)))
            }

            "join" -> {
                val old = games.getValue(packet.gameId)
                val person = room.participant(actor)
                updateGame(DrawGuessEngine.join(old, DrawGuessPlayer(person.id, person.name)))
            }

            "start" -> {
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
                val game = games.getValue(packet.gameId)
                require(game.phase == DrawGuessPhase.DRAWING && game.artistId == actor) { "Only the current artist can draw in this game." }
                val authority = hosts.getValue(packet.gameId)
                val op = CanvasDocumentCodec.decodeOperation(packet.value)
                require(op.command !is CanvasCommand.Add || op.command.element.content is CanvasContent.Ink) {
                    "Use the drawing tools for this game."
                }
                val previous = authority.document
                val next = authority.apply(op, actor, nowMillis())
                state.value =
                    state.value.copy(
                        gameDocuments = state.value.gameDocuments + (packet.gameId to next),
                        gameCanUndo = state.value.gameCanUndo + (packet.gameId to authority.canUndo(room.selfId)),
                        gameCanRedo = state.value.gameCanRedo + (packet.gameId to authority.canRedo(room.selfId)),
                    )
                if (next != previous) {
                    val previousById = previous.elements.associateBy { it.id }
                    val changed = next.elements.filter { it != previousById[it.id] }
                    val deleted = previous.elements.map { it.id }.filter { id -> next.elements.none { it.id == id } }
                    val delta = CanvasDocumentCodec.encode(next.copy(elements = changed))
                    if (delta.encodeToByteArray().size > 80 * 1024) {
                        room.members.keys.forEach { queueGameDocument(it, next, game.turnIndex) }
                    } else {
                        val actors = room.members.values.map { it.id } + room.selfId
                        broadcast(
                            CanvasGameDeltaResponse(
                                room.activityId,
                                packet.gameId,
                                game.turnIndex,
                                delta,
                                deleted,
                                actors.filter(authority::canUndo),
                                actors.filter(authority::canRedo),
                            ),
                        )
                    }
                }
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
        if (previous != null && previous.turnIndex != next.turnIndex) {
            val document = CanvasDocument(id = next.id)
            hosts[next.id] =
                CanvasHost(
                    room.selfId,
                    document,
                    (room.members.values.map { it.id } + room.selfId).toSet(),
                    validateDocument = ::validateGameDocument,
                )
            state.value = state.value.copy(gameDocuments = state.value.gameDocuments + (next.id to document))
            room.members.keys.forEach { queueGameDocument(it, document, next.turnIndex) }
        }
        games[next.id] = next
        if (previous?.turnIndex != next.turnIndex || next.phase != DrawGuessPhase.DRAWING) clearPreviews(next.id)
        ensureTicker()
        acceptProjection(projection(next, room.selfId))
        room.members.forEach { (endpoint, person) -> sendGameProjection(endpoint, projection(next, person.id)) }
    }

    private fun projection(
        game: DrawGuessState,
        actor: String,
    ): DrawGuessProjection = DrawGuessEngine.project(game, actor).copy(gallery = galleries[game.id].orEmpty())

    private suspend fun sendGameProjection(
        endpoint: String,
        projection: DrawGuessProjection,
    ) {
        val room = context()
        val encoded = CanvasDocumentCodec.encodeProjection(projection)
        if (encoded.encodeToByteArray().size > 80 * 1024) {
            queue(CanvasRoomTransfer(endpoint, room.activityId, "game_projection", "{}", encoded.encodeToByteArray()))
        } else {
            send(endpoint, CanvasGameResponse(room.activityId, encoded))
        }
    }

    suspend fun acceptProjection(projection: DrawGuessProjection) {
        val room = context()
        require(projection.id in state.value.games || state.value.games.size < 8) { "Too many shared games." }
        require(projection.secretWord == null || (projection.artistId == room.selfId && projection.phase == DrawGuessPhase.DRAWING)) {
            "A guesser must not receive the private word."
        }
        require(
            projection.gallery.size <= 8 &&
                projection.gallery.all { it.roundIndex < projection.turnIndex || projection.phase == DrawGuessPhase.FINISHED },
        ) { "Only finished rounds belong in the gallery." }
        projection.gallery.forEach { validateGameDocument(it.document) }
        val previous = state.value.games[projection.id]
        if (
            previous != null &&
            (
                projection.turnIndex < previous.turnIndex ||
                    (previous.phase == DrawGuessPhase.FINISHED && projection.phase != DrawGuessPhase.FINISHED)
            )
        ) {
            return
        }
        if (previous?.turnIndex != projection.turnIndex || projection.phase != DrawGuessPhase.DRAWING) clearPreviews(projection.id)
        var documents =
            if (previous != null && previous.turnIndex != projection.turnIndex) {
                state.value.gameDocuments + (projection.id to CanvasDocument(id = projection.id))
            } else {
                state.value.gameDocuments
            }
        val pending = pendingDocuments.remove(projection.id to projection.turnIndex)
        pending?.let { documents = documents + (projection.id to it.document) }
        pendingDocuments.keys.removeAll { it.first == projection.id && it.second < projection.turnIndex }
        pendingDeltas.removeAll { it.gameId == projection.id && it.turnIndex < projection.turnIndex }
        requestedSnapshots.removeAll { it.first == projection.id && it.second < projection.turnIndex }
        val stillDrawing = projection.phase == DrawGuessPhase.DRAWING
        val undo =
            if (pending != null) {
                pending.canUndo
            } else {
                state.value.gameCanUndo[projection.id] == true && previous?.turnIndex == projection.turnIndex
            }
        val redo =
            if (pending != null) {
                pending.canRedo
            } else {
                state.value.gameCanRedo[projection.id] == true && previous?.turnIndex == projection.turnIndex
            }
        state.value =
            state.value.copy(
                games = state.value.games + (projection.id to projection),
                gameDocuments = documents,
                gameCanUndo = state.value.gameCanUndo + (projection.id to (stillDrawing && undo)),
                gameCanRedo = state.value.gameCanRedo + (projection.id to (stillDrawing && redo)),
            )
        drainGameDeltas(projection.id, projection.turnIndex)
    }

    private fun validateGameDocument(document: CanvasDocument) {
        require(document.elements.all { it.content is CanvasContent.Ink }) { "Use ink in the drawing game." }
        require(CanvasDocumentCodec.encode(document).encodeToByteArray().size <= 128 * 1024) { "This round's drawing is full." }
    }

    suspend fun publish(endpoint: String) {
        val room = context()
        val actor = room.members.getValue(endpoint).id
        games.values.forEach { game ->
            sendGameProjection(endpoint, projection(game, actor))
            hosts[game.id]?.let { queueGameDocument(endpoint, it.document, game.turnIndex) }
        }
    }

    private fun queueGameDocument(
        endpoint: String,
        document: CanvasDocument,
        turnIndex: Int,
    ) {
        val room = context()
        val actor = room.members.getValue(endpoint).id
        val authority = hosts.getValue(document.id)
        val canEdit = games[document.id]?.let { it.phase == DrawGuessPhase.DRAWING && it.artistId == actor } == true
        val metadata =
            canvasRoomMetadataJson.encodeToString(
                CanvasGameDocumentMetadataResponse(
                    document.id,
                    turnIndex,
                    canEdit && authority.canUndo(actor),
                    canEdit && authority.canRedo(actor),
                ),
            )
        queue(
            CanvasRoomTransfer(
                endpoint,
                room.activityId,
                "game_document",
                metadata,
                CanvasDocumentCodec.encode(document).encodeToByteArray(),
            ),
        )
    }

    suspend fun acceptDelta(packet: CanvasGameDeltaResponse) {
        val room = context()
        require(packet.turnIndex in 0..7 && packet.undo.size <= 8 && packet.redo.size <= 8) { "Invalid game delta metadata." }
        val delta = CanvasDocumentCodec.decode(packet.document)
        require(delta.id == packet.gameId) { "The drawing belongs to another game." }
        validateGameDocument(delta)
        val game = state.value.games[packet.gameId]
        if (game != null && packet.turnIndex < game.turnIndex) return
        val previous = state.value.gameDocuments[packet.gameId] ?: CanvasDocument(id = packet.gameId)
        if (game == null || packet.turnIndex != game.turnIndex || delta.revision > previous.revision + 1) {
            if (pendingDeltas.none { it.gameId == packet.gameId && it.turnIndex == packet.turnIndex && it.document == packet.document }) {
                require(pendingDeltas.size < 64) { "Too many pending game drawing updates." }
                pendingDeltas += packet
            }
            if (game != null && requestedSnapshots.add(packet.gameId to packet.turnIndex)) {
                send(requireNotNull(room.hostEndpoint), CanvasSnapshotRequest(room.activityId, packet.gameId))
            }
            return
        }
        if (delta.revision <= previous.revision) return
        require(
            packet.deleted.size <= CanvasLimits.MAX_ELEMENTS &&
                packet.deleted.distinct().size == packet.deleted.size &&
                packet.deleted.none { id -> delta.elements.any { it.id == id } },
        ) { "Invalid deleted game ink." }
        val changed = delta.elements.associateBy { it.id }
        val existing = previous.elements.map { it.id }.toSet()
        val merged =
            delta.copy(
                elements =
                    previous.elements.mapNotNull { old ->
                        if (old.id in packet.deleted) null else changed[old.id] ?: old
                    } + delta.elements.filterNot { it.id in existing },
            )
        validateGameDocument(merged)
        state.value =
            state.value.copy(
                gameDocuments = state.value.gameDocuments + (packet.gameId to merged),
                gameCanUndo = state.value.gameCanUndo + (packet.gameId to (room.selfId in packet.undo)),
                gameCanRedo = state.value.gameCanRedo + (packet.gameId to (room.selfId in packet.redo)),
            )
    }

    private suspend fun drainGameDeltas(
        id: String,
        turn: Int,
    ) {
        val queued =
            pendingDeltas
                .filter { it.gameId == id && it.turnIndex == turn }
                .sortedBy { CanvasDocumentCodec.decode(it.document).revision }
        pendingDeltas.removeAll { it.gameId == id && it.turnIndex == turn }
        queued.forEach { acceptDelta(it) }
    }

    private suspend fun broadcast(packet: CanvasWireMessage) {
        val room = context()
        for (endpoint in room.members.keys) send(endpoint, packet)
    }

    private data class PendingGameDocument(
        val document: CanvasDocument,
        val canUndo: Boolean,
        val canRedo: Boolean,
    )
}
