package com.kotlinfoundation.koko.data.source.nearby

import com.kotlinfoundation.koko.data.source.remote.drawing.DrawingProtocol
import com.kotlinfoundation.koko.data.source.remote.response.drawing.BoardClearedResponse
import com.kotlinfoundation.koko.data.source.remote.response.drawing.RoomSnapshotResponse
import com.kotlinfoundation.koko.data.source.remote.response.drawing.StrokeUpdatedResponse
import com.kotlinfoundation.koko.data.source.remote.response.drawing.asResponse
import com.kotlinfoundation.koko.domain.model.drawing.DrawingBoard
import com.kotlinfoundation.koko.domain.model.drawing.DrawingStroke
import com.kotlinfoundation.koko.domain.model.drawing.Participant

/** Owns accepted legacy ink and validates snapshot size before replacing the board. */
internal class NearbyActivityDrawing(
    private val activityId: String,
    private val participants: () -> List<Participant>,
) {
    var board: DrawingBoard = DrawingBoard()
        private set

    fun update(
        stroke: DrawingStroke,
        generation: Long,
    ): ActivityHostResponse? {
        require(generation == board.generation) { "The canvas was cleared. Start a new stroke." }
        val next = board.update(stroke)
        if (next === board) return null
        ensureSnapshotFits(next)
        board = next
        return ActivityHostResponse(activityId, StrokeUpdatedResponse(next.revision, stroke.asResponse(), next.generation))
    }

    fun clear(): ActivityHostResponse {
        board = board.clear()
        return ActivityHostResponse(activityId, BoardClearedResponse(board.revision, board.generation))
    }

    fun snapshotBody(value: DrawingBoard = board): RoomSnapshotResponse =
        RoomSnapshotResponse(activityId, value.asResponse(), participants().map { it.asResponse() })

    private fun ensureSnapshotFits(value: DrawingBoard) {
        require(
            NearbyProtocol.encode(ActivityHostResponse(activityId, snapshotBody(value))).size <=
                DrawingProtocol.MAX_FRAME_BYTES - SNAPSHOT_ENVELOPE_RESERVE_BYTES,
        ) { "This canvas is full. The host can clear it to make room for more drawing." }
    }
}

private const val SNAPSHOT_ENVELOPE_RESERVE_BYTES = 4096
