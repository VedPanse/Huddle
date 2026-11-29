package com.kotlinfoundation.koko.data.source.nearby

import com.kotlinfoundation.koko.data.source.local.canvas.CanvasDocumentCodec
import com.kotlinfoundation.koko.domain.canvas.CanvasHost
import com.kotlinfoundation.koko.domain.model.canvas.CanvasCommand
import com.kotlinfoundation.koko.domain.model.canvas.CanvasContent
import com.kotlinfoundation.koko.domain.model.canvas.CanvasDocument
import com.kotlinfoundation.koko.domain.model.canvas.DrawGuessPhase
import com.kotlinfoundation.koko.domain.model.canvas.DrawGuessState
import kotlinx.coroutines.flow.MutableStateFlow

/** Applies current-artist ink while retaining full canonical geometry and per-person undo. */
internal class CanvasGameInk(
    private val state: MutableStateFlow<CanvasLiveState>,
    private val context: () -> CanvasRoomContext,
    private val nowMillis: () -> Long,
    private val games: Map<String, DrawGuessState>,
    private val hosts: Map<String, CanvasHost>,
    private val queueGameDocument: (String, CanvasDocument, Int) -> Unit,
    private val broadcast: suspend (CanvasWireMessage) -> Unit,
) {
    suspend fun apply(
        actor: String,
        packet: CanvasGameRequest,
    ) {
        val room = context()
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
            if (delta.encodeToByteArray().size > MAX_INLINE_DELTA_BYTES) {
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
}

private const val MAX_INLINE_DELTA_BYTES = 80 * 1024
