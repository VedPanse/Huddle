package com.kotlinfoundation.koko.domain.model.canvas

import com.kotlinfoundation.koko.domain.model.CanvasHuddleLineage
import com.kotlinfoundation.koko.domain.model.drawing.requireValidDrawingId

/** Accepted native target context; neither a public profile nor a private draft can supply this authority. */
data class CanvasBranchMergeTarget(
    val document: CanvasDocument,
    val ownerId: String,
    val hostProfileId: String,
    val lineage: CanvasHuddleLineage?,
) {
    init {
        requireValidDrawingId(ownerId)
        requireValidDrawingId(hostProfileId)
        require(lineage == null || (lineage.id == document.id && lineage.ownerId == ownerId && lineage.hostProfileId == hostProfileId)) {
            "The recorded huddle ancestry does not belong to this admitted target."
        }
        lineage?.requireCompatible(document)
    }
}
