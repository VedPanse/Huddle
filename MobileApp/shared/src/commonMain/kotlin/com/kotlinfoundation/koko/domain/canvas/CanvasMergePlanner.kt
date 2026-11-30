package com.kotlinfoundation.koko.domain.canvas

import com.kotlinfoundation.koko.domain.model.canvas.CanvasContent
import com.kotlinfoundation.koko.domain.model.canvas.CanvasDocument
import com.kotlinfoundation.koko.domain.model.canvas.CanvasElement
import com.kotlinfoundation.koko.domain.model.canvas.CanvasLimits
import com.kotlinfoundation.koko.domain.model.canvas.CanvasMergeChange
import com.kotlinfoundation.koko.domain.model.canvas.CanvasMergeChoice
import com.kotlinfoundation.koko.domain.model.canvas.CanvasMergeConflict
import com.kotlinfoundation.koko.domain.model.canvas.CanvasMergeConflictKind
import com.kotlinfoundation.koko.domain.model.canvas.CanvasMergeDocumentConflict
import com.kotlinfoundation.koko.domain.model.canvas.CanvasMergeDocumentConflictKind
import com.kotlinfoundation.koko.domain.model.canvas.CanvasMergePlan
import com.kotlinfoundation.koko.domain.model.canvas.CanvasMergeResolution
import com.kotlinfoundation.koko.domain.model.canvas.canvasAssetIds

/** Pure three-way comparison. Stored lineage and admitted, atomic host application belong to its callers. */
object CanvasMergePlanner {
    /** The private fork starts as base.copy(id = freshId), preserving accepted revisions and generation. */
    fun plan(
        base: CanvasDocument,
        local: CanvasDocument,
        remote: CanvasDocument,
    ): CanvasMergePlan {
        validateLineage(base, local, remote)
        if (base.generation != local.generation || base.generation != remote.generation) {
            return CanvasMergePlan(
                base,
                local,
                remote,
                emptyList(),
                emptyList(),
                documentConflict(base, local, remote, CanvasMergeDocumentConflictKind.GENERATION_CHANGED),
            )
        }
        val before = base.elements.associateBy { it.id }
        val forkElements = local.elements.associateBy { it.id }
        val shared = remote.elements.associateBy { it.id }
        val changes = mutableListOf<CanvasMergeChange>()
        val conflicts = mutableListOf<CanvasMergeConflict>()
        val ids =
            buildList {
                addAll(remote.elements)
                addAll(base.elements)
                addAll(local.elements)
            }.map { it.id }.distinct()
        ids.forEach { id ->
            val decision = compare(before[id], forkElements[id], shared[id])
            decision.change?.let(changes::add)
            decision.conflict?.let(conflicts::add)
        }
        return CanvasMergePlan(base, local, remote, MergePreview.order(changes, local, remote), conflicts.toList())
    }

    /** KEEP_REMOTE can also exclude an automatic change, allowing an explicit smaller bounded merge. */
    fun resolve(
        plan: CanvasMergePlan,
        choices: Map<String, CanvasMergeChoice> = emptyMap(),
    ): CanvasMergeResolution {
        val knownIds = plan.automaticChanges.map { it.elementId }.toSet() + plan.conflicts.map { it.elementId }
        require(choices.keys.all { it in knownIds }) { "A merge choice does not belong to this review." }
        if (plan.documentConflict != null) return resolution(plan, emptyList(), emptyList(), plan.documentConflict, null)
        val selected = plan.automaticChanges.filter { choices[it.elementId] != CanvasMergeChoice.KEEP_REMOTE }.toMutableList()
        val unresolved = mutableListOf<CanvasMergeConflict>()
        plan.conflicts.forEach { conflict ->
            when (choices[conflict.elementId]) {
                CanvasMergeChoice.KEEP_REMOTE -> {}

                CanvasMergeChoice.USE_LOCAL -> {
                    selected +=
                        requireNotNull(conflict.localChange) { "This local change cannot be merged safely." }
                }

                null -> {
                    unresolved += conflict
                }
            }
        }
        val changes = MergePreview.order(selected, plan.local, plan.remote)
        val elements = MergePreview.previewElements(plan.remote, changes)
        return if (!MergePreview.withinBudgets(elements)) {
            val conflict = documentConflict(plan.base, plan.local, plan.remote, CanvasMergeDocumentConflictKind.RESOURCE_LIMIT)
            resolution(plan, emptyList(), unresolved.toList(), conflict, null)
        } else {
            resolution(plan, changes, unresolved.toList(), null, plan.remote.copy(elements = elements))
        }
    }
}

private data class MergeDecision(
    val change: CanvasMergeChange? = null,
    val conflict: CanvasMergeConflict? = null,
)

private fun compare(
    base: CanvasElement?,
    local: CanvasElement?,
    remote: CanvasElement?,
): MergeDecision =
    if (base == null) {
        compareNew(local, remote)
    } else if (local == null) {
        if (remote == null) MergeDecision() else compareDeleted(base, remote)
    } else if (remote == null) {
        if (sameVisibleContent(base, local)) {
            MergeDecision()
        } else {
            conflict(base, local, null, CanvasMergeConflictKind.EDIT_DELETE, CanvasMergeContentPolicy.restore(base, local))
        }
    } else {
        compareExisting(base, local, remote)
    }

private fun compareNew(
    local: CanvasElement?,
    remote: CanvasElement?,
): MergeDecision {
    if (local == null || (remote != null && sameVisibleContent(local, remote))) return MergeDecision()
    return if (remote == null) {
        if (CanvasMergeContentPolicy.canAdd(local.content)) {
            MergeDecision(change = CanvasMergeChange.Add(local.copy(version = 0)))
        } else {
            conflict(null, local, null, CanvasMergeConflictKind.UNSUPPORTED_CONTENT, null)
        }
    } else {
        conflict(
            null,
            local,
            remote,
            CanvasMergeConflictKind.ADD_ADD,
            CanvasMergeContentPolicy.update(null, local, remote, conflicting = true),
        )
    }
}

private fun compareDeleted(
    base: CanvasElement,
    remote: CanvasElement,
): MergeDecision {
    if (!CanvasMergeContentPolicy.canDelete(base.content) || !CanvasMergeContentPolicy.canDelete(remote.content)) {
        return conflict(base, null, remote, CanvasMergeConflictKind.UNSUPPORTED_CONTENT, null)
    }
    val deletion = CanvasMergeChange.Delete(remote.id, remote.version)
    return if (base == remote) {
        MergeDecision(change = deletion)
    } else {
        conflict(
            base,
            null,
            remote,
            CanvasMergeConflictKind.DELETE_EDIT,
            deletion.takeIf { CanvasMergeContentPolicy.ordinary(remote.content) },
        )
    }
}

private fun compareExisting(
    base: CanvasElement,
    local: CanvasElement,
    remote: CanvasElement,
): MergeDecision {
    if (sameVisibleContent(base, local) || sameVisibleContent(local, remote)) return MergeDecision()
    return when {
        !CanvasMergeContentPolicy.canEdit(base.content, local.content) -> {
            conflict(base, local, remote, CanvasMergeConflictKind.UNSUPPORTED_CONTENT, null)
        }

        base == remote -> {
            val edit = CanvasMergeContentPolicy.update(base, local, remote, conflicting = false)
            if (edit == null) conflict(base, local, remote, CanvasMergeConflictKind.UNSUPPORTED_CONTENT, null) else MergeDecision(edit)
        }

        else -> {
            val kind = if (sameVisibleContent(base, remote)) CanvasMergeConflictKind.REMOTE_REVISION else CanvasMergeConflictKind.EDIT_EDIT
            conflict(base, local, remote, kind, CanvasMergeContentPolicy.update(base, local, remote, conflicting = true))
        }
    }
}

private fun sameVisibleContent(
    first: CanvasElement,
    second: CanvasElement,
): Boolean =
    first.id == second.id && first.bounds == second.bounds && first.content == second.content &&
        first.rotationDegrees == second.rotationDegrees && first.zIndex == second.zIndex && first.groupId == second.groupId

private fun conflict(
    base: CanvasElement?,
    local: CanvasElement?,
    remote: CanvasElement?,
    kind: CanvasMergeConflictKind,
    change: CanvasMergeChange?,
): MergeDecision {
    val id = requireNotNull(base ?: local ?: remote).id
    return MergeDecision(conflict = CanvasMergeConflict(id, kind, base, local, remote, change))
}

private fun validateLineage(
    base: CanvasDocument,
    local: CanvasDocument,
    remote: CanvasDocument,
) {
    require(base.id == remote.id && local.id != base.id) { "These canvases do not share the same source." }
    require(local.revision >= base.revision && remote.revision >= base.revision) { "The merge source is older than its frozen base." }
    require(local.generation >= base.generation && remote.generation >= base.generation) { "The merge generation regressed." }
    require(remote.revision != base.revision || remote == base) { "The shared revision does not match its source." }
    listOf(
        base,
        local,
        remote,
    ).forEach { require(MergePreview.withinBudgets(it.elements)) { "The merge input exceeds the canvas budget." } }
}

private fun documentConflict(
    base: CanvasDocument,
    local: CanvasDocument,
    remote: CanvasDocument,
    kind: CanvasMergeDocumentConflictKind,
) = CanvasMergeDocumentConflict(kind, base.generation, local.generation, remote.generation)

private fun resolution(
    plan: CanvasMergePlan,
    changes: List<CanvasMergeChange>,
    unresolved: List<CanvasMergeConflict>,
    documentConflict: CanvasMergeDocumentConflict?,
    preview: CanvasDocument?,
) = CanvasMergeResolution(plan.remote.id, plan.remote.generation, plan.remote.revision, changes, unresolved, documentConflict, preview)

private object MergePreview {
    fun order(
        changes: List<CanvasMergeChange>,
        local: CanvasDocument,
        remote: CanvasDocument,
    ): List<CanvasMergeChange> {
        val remoteOrder = remote.elements.mapIndexed { index, element -> element.id to index }.toMap()
        val localOrder = local.elements.mapIndexed { index, element -> element.id to index }.toMap()
        val comparator =
            compareBy<CanvasMergeChange> { if (it.elementId in remoteOrder) 0 else 1 }
                .thenBy { remoteOrder[it.elementId] ?: localOrder[it.elementId] ?: Int.MAX_VALUE }
                .thenBy { it.elementId }
        return changes.sortedWith(comparator)
    }

    fun previewElements(
        remote: CanvasDocument,
        changes: List<CanvasMergeChange>,
    ): List<CanvasElement> {
        val changed = changes.associateBy { it.elementId }
        val existing = remote.elements.map { it.id }.toSet()
        val retained =
            remote.elements.mapNotNull { element ->
                val change = changed[element.id]
                if (change == null) element else after(change)
            }
        return retained + changes.filter { it.elementId !in existing }.mapNotNull(::after)
    }

    private fun after(change: CanvasMergeChange): CanvasElement? =
        when (change) {
            is CanvasMergeChange.Add -> change.element
            is CanvasMergeChange.Update -> change.element
            is CanvasMergeChange.Delete -> null
            is CanvasMergeChange.Restore -> change.element
        }

    fun withinBudgets(elements: List<CanvasElement>): Boolean {
        val validObjects = elements.size <= CanvasLimits.MAX_ELEMENTS && elements.map { it.id }.distinct().size == elements.size
        val validInk = elements.sumOf { (it.content as? CanvasContent.Ink)?.points?.size ?: 0 } <= CanvasLimits.MAX_TOTAL_POINTS
        return validObjects && validInk && elements.canvasAssetIds.size <= CanvasLimits.MAX_ASSETS
    }
}
