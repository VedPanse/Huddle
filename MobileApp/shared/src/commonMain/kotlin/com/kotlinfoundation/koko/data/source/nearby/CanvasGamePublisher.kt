package com.kotlinfoundation.koko.data.source.nearby

import com.kotlinfoundation.koko.data.source.local.canvas.CanvasDocumentCodec
import com.kotlinfoundation.koko.domain.canvas.CanvasHost
import com.kotlinfoundation.koko.domain.canvas.DrawGuessEngine
import com.kotlinfoundation.koko.domain.model.canvas.CanvasDocument
import com.kotlinfoundation.koko.domain.model.canvas.DrawGuessPhase
import com.kotlinfoundation.koko.domain.model.canvas.DrawGuessProjection
import com.kotlinfoundation.koko.domain.model.canvas.DrawGuessRoundGallery
import com.kotlinfoundation.koko.domain.model.canvas.DrawGuessState

/** Projects clues per recipient and chooses bounded inline or paged output, without owning admission. */
internal class CanvasGamePublisher(
    private val context: () -> CanvasRoomContext,
    private val games: Map<String, DrawGuessState>,
    private val hosts: Map<String, CanvasHost>,
    private val galleries: Map<String, List<DrawGuessRoundGallery>>,
    private val send: suspend (String, CanvasWireMessage) -> Unit,
    private val queue: (CanvasRoomTransfer) -> Unit,
) {
    fun projection(
        game: DrawGuessState,
        actor: String,
    ): DrawGuessProjection = DrawGuessEngine.project(game, actor).copy(gallery = galleries[game.id].orEmpty())

    suspend fun sendProjection(
        endpoint: String,
        projection: DrawGuessProjection,
    ) {
        val room = context()
        val encoded = CanvasDocumentCodec.encodeProjection(projection)
        if (encoded.encodeToByteArray().size > MAX_INLINE_DELTA_BYTES) {
            queue(CanvasRoomTransfer(endpoint, room.activityId, "game_projection", "{}", encoded.encodeToByteArray()))
        } else {
            send(endpoint, CanvasGameResponse(room.activityId, encoded))
        }
    }

    fun queueDocument(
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
}

private const val MAX_INLINE_DELTA_BYTES = 80 * 1024
