package com.kotlinfoundation.koko.domain.model

import com.kotlinfoundation.koko.domain.model.drawing.requireValidDrawingId

/** Stable position in descending saved-work time and identity order; no document bytes are retained. */
data class CanvasSavedWorkCursor(
    val updatedAtEpochMillis: Long,
    val id: String,
) {
    init {
        require(updatedAtEpochMillis >= 0) { "Invalid saved canvas cursor time." }
        requireValidDrawingId(id)
    }
}

/** One bounded group-history page, with a cursor only when a subsequent result exists. */
data class CanvasSavedWorkPage(
    val works: List<CanvasSavedWorkSummary>,
    val nextCursor: CanvasSavedWorkCursor?,
)
