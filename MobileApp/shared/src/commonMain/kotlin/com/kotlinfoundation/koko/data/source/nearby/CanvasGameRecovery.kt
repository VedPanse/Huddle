package com.kotlinfoundation.koko.data.source.nearby

import com.kotlinfoundation.koko.data.source.local.canvas.CanvasDocumentCodec
import com.kotlinfoundation.koko.domain.model.canvas.CanvasDocument
import com.kotlinfoundation.koko.domain.model.canvas.CanvasLimits
import com.kotlinfoundation.koko.domain.model.canvas.DrawGuessPhase
import com.kotlinfoundation.koko.domain.model.canvas.DrawGuessProjection
import kotlinx.coroutines.flow.MutableStateFlow

/** Turn-tagged client documents/projections and bounded recovery queues, under the bridge mutex. */
internal class CanvasGameRecovery(
    private val state: MutableStateFlow<CanvasLiveState>,
    private val context: () -> CanvasRoomContext,
    private val send: suspend (String, CanvasWireMessage) -> Unit,
    private val clearPreviews: (String) -> Unit,
) {
    private val pendingDocuments = mutableMapOf<Pair<String, Int>, PendingGameDocument>()
    private val pendingDeltas = mutableListOf<CanvasGameDeltaResponse>()
    private val requestedSnapshots = mutableSetOf<Pair<String, Int>>()

    fun clear() {
        pendingDocuments.clear()
        pendingDeltas.clear()
        requestedSnapshots.clear()
    }

    suspend fun acceptDocument(blob: CanvasBlobAssembler.Completed) {
        val document = CanvasDocumentCodec.decode(blob.bytes.decodeToString(throwOnInvalidSequence = true))
        val metadata = canvasRoomMetadataJson.decodeFromString<CanvasGameDocumentMetadataResponse>(blob.metadata)
        require(metadata.gameId == document.id && metadata.turnIndex in 0 until MAX_GAME_PLAYERS) { "Invalid round drawing metadata." }
        validateGameDocument(document)
        val current = state.value.games[document.id]
        if (current != null && metadata.turnIndex < current.turnIndex) return
        if (current == null || metadata.turnIndex > current.turnIndex) {
            require(pendingDocuments.size < MAX_PENDING_DOCUMENTS || (document.id to metadata.turnIndex) in pendingDocuments) {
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

    suspend fun acceptProjection(projection: DrawGuessProjection) {
        val room = context()
        require(projection.id in state.value.games || state.value.games.size < MAX_GAMES) { "Too many shared games." }
        require(projection.secretWord == null || (projection.artistId == room.selfId && projection.phase == DrawGuessPhase.DRAWING)) {
            "A guesser must not receive the private word."
        }
        require(
            projection.gallery.size <= MAX_GAME_PLAYERS &&
                projection.gallery.all { it.roundIndex < projection.turnIndex || projection.phase == DrawGuessPhase.FINISHED },
        ) { "Only finished rounds belong in the gallery." }
        projection.gallery.forEach { validateGameDocument(it.document) }
        val previous = state.value.games[projection.id]
        if (isStaleProjection(previous, projection)) return
        if (previous?.turnIndex != projection.turnIndex || projection.phase != DrawGuessPhase.DRAWING) clearPreviews(projection.id)
        state.value = mergeProjection(projection, previous)
        drainGameDeltas(projection.id, projection.turnIndex)
    }

    private fun isStaleProjection(
        previous: DrawGuessProjection?,
        projection: DrawGuessProjection,
    ): Boolean {
        if (previous == null) return false
        val earlierTurn = projection.turnIndex < previous.turnIndex
        val finishedRegressed = previous.phase == DrawGuessPhase.FINISHED && projection.phase != DrawGuessPhase.FINISHED
        return earlierTurn || finishedRegressed
    }

    private fun mergeProjection(
        projection: DrawGuessProjection,
        previous: DrawGuessProjection?,
    ): CanvasLiveState {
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
        val undo = pending?.canUndo ?: (state.value.gameCanUndo[projection.id] == true && previous?.turnIndex == projection.turnIndex)
        val redo = pending?.canRedo ?: (state.value.gameCanRedo[projection.id] == true && previous?.turnIndex == projection.turnIndex)
        return state.value.copy(
            games = state.value.games + (projection.id to projection),
            gameDocuments = documents,
            gameCanUndo = state.value.gameCanUndo + (projection.id to (stillDrawing && undo)),
            gameCanRedo = state.value.gameCanRedo + (projection.id to (stillDrawing && redo)),
        )
    }

    suspend fun acceptDelta(packet: CanvasGameDeltaResponse) {
        val room = context()
        require(
            packet.turnIndex in 0 until MAX_GAME_PLAYERS && packet.undo.size <= MAX_GAME_PLAYERS && packet.redo.size <= MAX_GAME_PLAYERS,
        ) {
            "Invalid game delta metadata."
        }
        val delta = CanvasDocumentCodec.decode(packet.document)
        require(delta.id == packet.gameId) { "The drawing belongs to another game." }
        validateGameDocument(delta)
        val game = state.value.games[packet.gameId]
        if (game != null && packet.turnIndex < game.turnIndex) return
        val previous = state.value.gameDocuments[packet.gameId] ?: CanvasDocument(id = packet.gameId)
        if (game == null || packet.turnIndex != game.turnIndex || delta.revision > previous.revision + 1) {
            requestMissingTurn(packet, game, room)
        } else if (delta.revision > previous.revision) {
            applyDelta(packet, delta, previous, room)
        }
    }

    private suspend fun requestMissingTurn(
        packet: CanvasGameDeltaResponse,
        game: DrawGuessProjection?,
        room: CanvasRoomContext,
    ) {
        if (pendingDeltas.none { it.gameId == packet.gameId && it.turnIndex == packet.turnIndex && it.document == packet.document }) {
            require(pendingDeltas.size < MAX_PENDING_DELTAS) { "Too many pending game drawing updates." }
            pendingDeltas += packet
        }
        if (game != null && requestedSnapshots.add(packet.gameId to packet.turnIndex)) {
            send(requireNotNull(room.hostEndpoint), CanvasSnapshotRequest(room.activityId, packet.gameId))
        }
    }

    private fun applyDelta(
        packet: CanvasGameDeltaResponse,
        delta: CanvasDocument,
        previous: CanvasDocument,
        room: CanvasRoomContext,
    ) {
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

    private data class PendingGameDocument(
        val document: CanvasDocument,
        val canUndo: Boolean,
        val canRedo: Boolean,
    )
}

private const val MAX_GAMES = 8
private const val MAX_GAME_PLAYERS = 8
private const val MAX_PENDING_DOCUMENTS = 16
private const val MAX_PENDING_DELTAS = 64
