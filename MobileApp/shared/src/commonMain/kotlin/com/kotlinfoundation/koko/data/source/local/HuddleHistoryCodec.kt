package com.kotlinfoundation.koko.data.source.local

import com.kotlinfoundation.koko.data.source.local.entity.HuddleHistoryEntity
import com.kotlinfoundation.koko.data.source.local.entity.HuddleHistorySummaryEntity
import com.kotlinfoundation.koko.data.source.remote.drawing.DrawingProtocol
import com.kotlinfoundation.koko.data.source.remote.response.drawing.DrawingBoardResponse
import com.kotlinfoundation.koko.data.source.remote.response.drawing.ParticipantResponse
import com.kotlinfoundation.koko.data.source.remote.response.drawing.asResponse
import com.kotlinfoundation.koko.domain.model.HuddleHistory
import com.kotlinfoundation.koko.domain.model.HuddleHistorySummary
import com.kotlinfoundation.koko.domain.model.drawing.DrawingBoard
import com.kotlinfoundation.koko.domain.model.drawing.Participant

/** Data-boundary codec. Saved JSON contains accepted drawing data rather than network envelopes. */
internal object HuddleHistoryCodec {
    const val MAX_PREVIEW_STROKES = 24
    const val MAX_PREVIEW_POINTS = 64
    private const val MAX_PREVIEW_BYTES = 96 * 1024
    private const val MAX_PARTICIPANTS_BYTES = 24 * 1024

    fun encode(history: HuddleHistory): HuddleHistoryEntity {
        require(
            history.board.strokes.sumOf {
                it.points.size
            } <= DrawingProtocol.MAX_FRAME_BYTES / ESTIMATED_POINT_BYTES,
        ) { "The saved canvas is too large." }
        val board = DrawingProtocol.json.encodeToString(history.board.asResponse())
        require(board.encodeToByteArray().size <= DrawingProtocol.MAX_FRAME_BYTES) { "The saved canvas is too large." }
        val preview = DrawingProtocol.json.encodeToString(preview(history.board).asResponse())
        require(preview.encodeToByteArray().size <= MAX_PREVIEW_BYTES) { "The saved preview is too large." }
        val people = DrawingProtocol.json.encodeToString(history.participants.map { it.asResponse() })
        require(people.encodeToByteArray().size <= MAX_PARTICIPANTS_BYTES) { "The saved participant list is too large." }
        return HuddleHistoryEntity(
            history.id,
            history.title,
            people,
            board,
            preview,
            history.board.revision,
            history.board.strokes.size,
            history.startedAtEpochMillis,
            history.updatedAtEpochMillis,
        )
    }

    fun decode(entity: HuddleHistoryEntity): HuddleHistory {
        val board = decodeBoard(entity.boardJson, DrawingProtocol.MAX_FRAME_BYTES)
        require(
            board.revision == entity.boardRevision && board.strokes.size == entity.strokeCount,
        ) { "The saved canvas metadata is inconsistent." }
        return HuddleHistory(
            entity.id,
            entity.title,
            participants(entity.participantsJson),
            board,
            entity.startedAtEpochMillis,
            entity.updatedAtEpochMillis,
        )
    }

    fun summary(entity: HuddleHistorySummaryEntity): HuddleHistorySummary {
        val preview = decodeBoard(entity.previewJson, MAX_PREVIEW_BYTES)
        require(
            preview.strokes.size <= MAX_PREVIEW_STROKES &&
                preview.strokes.all {
                    it.points.size <= MAX_PREVIEW_POINTS
                },
        ) { "The saved preview is outside its limits." }
        require(entity.strokeCount in preview.strokes.size..MAX_SAVED_STROKES) { "The saved stroke count is invalid." }
        return HuddleHistorySummary(
            entity.id,
            entity.title,
            participants(entity.participantsJson),
            preview,
            entity.strokeCount,
            entity.startedAtEpochMillis,
            entity.updatedAtEpochMillis,
        )
    }

    fun participants(json: String): List<Participant> {
        require(json.encodeToByteArray().size <= MAX_PARTICIPANTS_BYTES) { "The saved participant list is too large." }
        return DrawingProtocol.json.decodeFromString<List<ParticipantResponse>>(json).map { it.asDomain() }.also {
            require(it.size in 1..MAX_SAVED_PARTICIPANTS && it.map(Participant::id).distinct().size == it.size) {
                "The saved participant list is invalid."
            }
        }
    }

    private fun decodeBoard(
        json: String,
        maxBytes: Int,
    ): DrawingBoard {
        require(json.encodeToByteArray().size <= maxBytes) { "The saved drawing is too large." }
        return DrawingProtocol.json.decodeFromString<DrawingBoardResponse>(json).asDomain()
    }

    private fun preview(board: DrawingBoard): DrawingBoard =
        board.copy(
            strokes = sample(board.strokes, MAX_PREVIEW_STROKES).map { it.copy(points = sample(it.points, MAX_PREVIEW_POINTS)) },
        )

    private fun <T> sample(
        values: List<T>,
        limit: Int,
    ): List<T> =
        if (values.size <= limit) {
            values
        } else {
            List(limit) { index ->
                values[index * (values.lastIndex) / (limit - 1)]
            }
        }
}

private const val ESTIMATED_POINT_BYTES = 16
private const val MAX_SAVED_STROKES = 500
private const val MAX_SAVED_PARTICIPANTS = 48
