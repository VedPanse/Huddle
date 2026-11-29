package com.kotlinfoundation.koko.domain.model

import com.kotlinfoundation.koko.domain.model.canvas.CanvasDocument
import com.kotlinfoundation.koko.domain.model.drawing.Participant
import com.kotlinfoundation.koko.domain.model.drawing.requireValidDrawingId

/** Local document checkpoint. No native endpoints, credentials, or discovered profiles are saved. */
data class CanvasSavedWork(
    val id: String,
    val title: String,
    val kind: CanvasSavedWorkKind,
    val ownerId: String,
    val participants: List<Participant>,
    val documentJson: String,
    val startedAtEpochMillis: Long,
    val updatedAtEpochMillis: Long,
    val assetIds: List<String> = emptyList(),
    val replayJson: String = "",
) {
    init {
        requireValidDrawingId(id)
        requireValidDrawingId(ownerId)
        require(title.isNotBlank() && title.length <= 160 && title.none { it < ' ' }) { "Invalid saved canvas title." }
        require(
            participants.size in 1..48 && participants
                .map {
                    it.id
                }.distinct()
                .size == participants.size,
        ) { "Invalid saved canvas participants." }
        require(documentJson.isNotBlank() && documentJson.length <= 8 * 1024 * 1024) { "The saved canvas is too large." }
        require(startedAtEpochMillis >= 0 && updatedAtEpochMillis >= startedAtEpochMillis) { "Invalid saved canvas dates." }
        require(assetIds.size <= 256 && assetIds.distinct().size == assetIds.size) { "Too many canvas assets." }
        assetIds.forEach(::requireValidDrawingId)
        require(replayJson.length <= 8 * 1024 * 1024) { "The saved replay is too large." }
    }
}

enum class CanvasSavedWorkKind { DRAFT, HUDDLE }

/** Paging metadata deliberately excludes the potentially large document and asset bytes. */
data class CanvasSavedWorkSummary(
    val id: String,
    val title: String,
    val kind: CanvasSavedWorkKind,
    val ownerId: String,
    val participants: List<Participant>,
    val elementCount: Int,
    val startedAtEpochMillis: Long,
    val updatedAtEpochMillis: Long,
    val preview: CanvasDocument? = null,
)
