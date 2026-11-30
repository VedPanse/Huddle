package com.kotlinfoundation.koko.domain.model

import com.kotlinfoundation.koko.domain.model.canvas.CanvasDocument
import com.kotlinfoundation.koko.domain.model.canvas.CanvasLimits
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
        require(
            title.isNotBlank() && title.length <= SavedWorkLimits.MAX_TITLE_LENGTH && title.none { it < ' ' },
        ) { "Invalid saved canvas title." }
        require(
            participants.size in 1..SavedWorkLimits.MAX_PARTICIPANTS && participants
                .map {
                    it.id
                }.distinct()
                .size == participants.size,
        ) { "Invalid saved canvas participants." }
        require(
            documentJson.isNotBlank() && documentJson.length <= SavedWorkLimits.MAX_DOCUMENT_CHARACTERS,
        ) { "The saved canvas is too large." }
        require(startedAtEpochMillis in 0..updatedAtEpochMillis) { "Invalid saved canvas dates." }
        require(assetIds.size <= SavedWorkLimits.MAX_ASSETS && assetIds.distinct().size == assetIds.size) { "Too many canvas assets." }
        assetIds.forEach(::requireValidDrawingId)
        require(replayJson.length <= SavedWorkLimits.MAX_REPLAY_CHARACTERS) { "The saved replay is too large." }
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

/** Local checkpoint limits retain full records while bounding any single decoded value. */
object SavedWorkLimits {
    const val MAX_TITLE_LENGTH = 160
    const val MAX_PARTICIPANTS = 48
    const val MAX_DOCUMENT_CHARACTERS = 8 * 1024 * 1024
    const val MAX_REPLAY_CHARACTERS = 8 * 1024 * 1024
    const val MAX_ASSETS = CanvasLimits.MAX_ASSETS
}
