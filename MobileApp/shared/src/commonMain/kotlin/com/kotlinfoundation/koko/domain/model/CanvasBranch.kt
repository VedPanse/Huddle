package com.kotlinfoundation.koko.domain.model

import com.kotlinfoundation.koko.domain.model.canvas.CanvasDocument
import com.kotlinfoundation.koko.domain.model.drawing.Participant
import com.kotlinfoundation.koko.domain.model.drawing.requireValidDrawingId

/** Immutable accepted-base provenance for a saved private fork; credentials and clues are excluded. */
data class CanvasBranch(
    val id: String,
    val sourceActivityId: String,
    val sourceDocumentId: String,
    val sourceHostProfileId: String,
    val ownerId: String,
    val baseDocumentJson: String,
    val baseSha256: String,
    val createdAtEpochMillis: Long,
    val mergedLocalRevision: Long? = null,
    val mergedSharedRevision: Long? = null,
    val mergedTargetDocumentId: String? = null,
) {
    init {
        listOf(id, sourceActivityId, sourceDocumentId, sourceHostProfileId, ownerId).forEach(::requireValidDrawingId)
        require(id != sourceDocumentId) { "Offline work needs its own saved identity." }
        require(baseDocumentJson.isNotBlank() && baseDocumentJson.length <= SavedWorkLimits.MAX_DOCUMENT_CHARACTERS) {
            "The offline merge base is too large."
        }
        require(baseSha256.length == CanvasAssetLimits.SHA256_HEX_LENGTH && baseSha256.all { it in '0'..'9' || it in 'a'..'f' }) {
            "Invalid offline merge-base digest."
        }
        require(
            createdAtEpochMillis >= 0 && (mergedLocalRevision == null || mergedLocalRevision >= 0) &&
                (mergedSharedRevision == null || mergedSharedRevision >= 0),
        ) { "Invalid offline branch metadata." }
        require((mergedLocalRevision == null) == (mergedSharedRevision == null)) { "Incomplete offline merge receipt." }
        mergedTargetDocumentId?.let(::requireValidDrawingId)
        require(mergedTargetDocumentId == null || mergedLocalRevision != null) { "A target merge receipt needs its accepted revisions." }
    }
}

/** Lightweight branch lists exclude the base and private document payloads. */
data class CanvasBranchSummary(
    val id: String,
    val title: String,
    val sourceActivityId: String,
    val sourceDocumentId: String,
    val sourceHostProfileId: String,
    val ownerId: String,
    val updatedAtEpochMillis: Long,
    val localRevision: Long,
    val mergedLocalRevision: Long?,
    val mergedTargetDocumentId: String? = null,
)

object CanvasBranchLimits {
    const val MAX_PENDING_PER_SOURCE = 32
}

/** An accepted base and optional pending local intents captured together before opening a private fork. */
data class CanvasBranchSource(
    val base: CanvasDocument,
    val sourceActivityId: String,
    val sourceHostProfileId: String,
    val ownerId: String,
    val title: String,
    val participants: List<Participant>,
    val local: CanvasDocument = base,
) {
    init {
        require(local.id == base.id && local.generation == base.generation && local.revision >= base.revision) {
            "Offline work must retain its captured source and generation."
        }
        require(participants.any { it.id == ownerId }) { "Offline work must belong to its local participant." }
    }

    /** A private copy has its own name; the shared name stays in the immutable merge base. */
    internal fun draftDocument(id: String): CanvasDocument =
        local.copy(id = id, title = if (local.title.isNotEmpty() && CanvasDocument.isValidTitle(title)) title else "")
}
