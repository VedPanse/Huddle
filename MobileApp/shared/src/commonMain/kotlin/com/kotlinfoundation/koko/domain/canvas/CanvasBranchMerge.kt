package com.kotlinfoundation.koko.domain.canvas

import com.kotlinfoundation.koko.domain.model.CanvasBranch
import com.kotlinfoundation.koko.domain.model.canvas.CanvasBranchMergeTarget
import com.kotlinfoundation.koko.domain.model.canvas.CanvasDocument
import com.kotlinfoundation.koko.domain.model.canvas.CanvasMergePlan
import com.kotlinfoundation.koko.domain.model.drawing.Participant

/**
 * Rebinds only the comparison identity after authenticated ancestry and original membership checks.
 * The persisted private copy, frozen source JSON/hash, element versions and Clear generations never change.
 */
fun planCanvasBranchMerge(
    branch: CanvasBranch,
    base: CanvasDocument,
    local: CanvasDocument,
    target: CanvasBranchMergeTarget,
    originalParticipants: List<Participant>,
): CanvasMergePlan {
    require(branch.ownerId == target.ownerId && base.id == branch.sourceDocumentId && local.id == branch.id) {
        "This private copy does not belong to the current local profile or source."
    }
    require(originalParticipants.any { it.id == target.ownerId } && originalParticipants.any { it.id == target.hostProfileId }) {
        "Only an original huddle participant can host this private copy's merge."
    }
    require(local.id != target.document.id) { "The live canvas cannot be edited under a private checkpoint identity." }
    if (base.id == target.document.id) {
        require(branch.sourceHostProfileId == target.hostProfileId) {
            "Rejoin the original admitted host before merging this private copy."
        }
    } else {
        val ancestor = target.lineage?.ancestor(base.id) ?: error("This huddle did not restart the private copy's source archive.")
        require(base.generation <= ancestor.generation && base.revision <= ancestor.revision) {
            "This huddle restarted an archive older than the private copy's accepted base."
        }
        require(base.revision != ancestor.revision || branch.baseSha256 == ancestor.checkpointSha256) {
            "The restarted source checkpoint does not match the private copy's frozen base."
        }
    }
    return CanvasMergePlanner.plan(base.copy(id = target.document.id), local, target.document)
}
