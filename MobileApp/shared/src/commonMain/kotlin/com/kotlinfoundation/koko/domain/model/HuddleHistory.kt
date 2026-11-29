package com.kotlinfoundation.koko.domain.model

import com.kotlinfoundation.koko.domain.model.drawing.DrawingBoard
import com.kotlinfoundation.koko.domain.model.drawing.Participant
import com.kotlinfoundation.koko.domain.model.drawing.requireValidDrawingId

/** A local copy of accepted shared work. Connection identifiers and admission credentials are absent. */
data class HuddleHistory(
    val id: String,
    val title: String,
    val participants: List<Participant>,
    val board: DrawingBoard,
    val startedAtEpochMillis: Long,
    val updatedAtEpochMillis: Long,
) {
    init {
        requireValidDrawingId(id)
        require(
            title.isNotBlank() && title.length <= SavedWorkLimits.MAX_TITLE_LENGTH && title.none { it < ' ' },
        ) { "Invalid saved huddle title." }
        require(
            participants.size in 1..SavedWorkLimits.MAX_PARTICIPANTS && participants
                .map {
                    it.id
                }.distinct()
                .size == participants.size,
        ) { "Invalid saved huddle participants." }
        require(startedAtEpochMillis in 0..updatedAtEpochMillis) { "Invalid saved huddle dates." }
    }
}

/** The archive list loads a small drawing preview, never each full-resolution board. */
data class HuddleHistorySummary(
    val id: String,
    val title: String,
    val participants: List<Participant>,
    val preview: DrawingBoard,
    val strokeCount: Int,
    val startedAtEpochMillis: Long,
    val updatedAtEpochMillis: Long,
)
