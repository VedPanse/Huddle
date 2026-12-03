package com.kotlinfoundation.koko.data.source.nearby

import com.benasher44.uuid.uuid4
import com.kotlinfoundation.koko.domain.model.canvas.CanvasBounds
import com.kotlinfoundation.koko.domain.model.canvas.CanvasCommand
import com.kotlinfoundation.koko.domain.model.canvas.CanvasContent
import com.kotlinfoundation.koko.domain.model.canvas.CanvasElement
import com.kotlinfoundation.koko.domain.model.canvas.CanvasOperation
import com.kotlinfoundation.koko.domain.model.canvas.DrawGuessPhase
import com.kotlinfoundation.koko.domain.model.canvas.DrawGuessState
import com.kotlinfoundation.koko.domain.model.drawing.Participant

/** Keeps a game table's creation reservation until its ordinary canvas Add is canonically accepted or rejected. */
internal class CanvasGameCreation(
    private val context: () -> CanvasRoomContext,
    private val currentGames: () -> List<DrawGuessState>,
    private val generation: () -> Long,
    private val applyCanvas: suspend (CanvasOperation, String, suspend () -> Unit) -> Unit,
    private val install: suspend (String, Participant, CanvasRoomContext) -> Unit,
) {
    private var pending: String? = null

    fun cancel(operationId: String) {
        if (pending == operationId) pending = null
    }

    fun clear() {
        pending = null
    }

    // A synchronous enqueue failure releases the reservation; asynchronous rejection uses the correlated operation ID.
    @Suppress("TooGenericExceptionCaught")
    suspend fun create(
        actor: String,
        value: String,
    ) {
        val room = context()
        require(actor == room.selfId && room.isHost) { "Only the host can create a game." }
        require(pending == null) { "The previous game is still being confirmed." }
        val games = currentGames()
        require(games.size < MAX_GAMES) { "This huddle has reached its saved game limit." }
        require(games.none { it.phase != DrawGuessPhase.FINISHED }) { "Finish the current game first." }
        val id = uuid4().toString()
        val person = room.participant(actor)
        val center =
            value.split(',').mapNotNull { it.toDoubleOrNull() }.takeIf { it.size == 2 }
                ?: listOf(DEFAULT_CENTER_X, DEFAULT_CENTER_Y)
        val element =
            CanvasElement(
                uuid4().toString(),
                actor,
                CanvasBounds(center[0] - GAME_TABLE_WIDTH / 2, center[1] - GAME_TABLE_HEIGHT / 2, GAME_TABLE_WIDTH, GAME_TABLE_HEIGHT),
                CanvasContent.Activity(id),
            )
        val operation = CanvasOperation(uuid4().toString(), generation(), CanvasCommand.Add(element))
        pending = operation.id
        try {
            applyCanvas(operation, actor) {
                pending = null
                install(id, person, room)
            }
        } catch (error: Exception) {
            cancel(operation.id)
            throw error
        }
    }
}

private const val MAX_GAMES = 8
private const val DEFAULT_CENTER_X = 512.0
private const val DEFAULT_CENTER_Y = 384.0
private const val GAME_TABLE_WIDTH = 360.0
private const val GAME_TABLE_HEIGHT = 240.0
