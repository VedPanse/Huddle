package com.kotlinfoundation.koko.domain.canvas

import com.kotlinfoundation.koko.domain.model.canvas.CanvasCommand
import com.kotlinfoundation.koko.domain.model.canvas.CanvasContent
import com.kotlinfoundation.koko.domain.model.canvas.CanvasDocument
import com.kotlinfoundation.koko.domain.model.canvas.CanvasElement
import com.kotlinfoundation.koko.domain.model.canvas.CanvasLease
import com.kotlinfoundation.koko.domain.model.canvas.CanvasLimits
import com.kotlinfoundation.koko.domain.model.canvas.CanvasMergeChange
import kotlin.reflect.KClass

/** Host-owned lookup views. These maps are serialized by CanvasHost and never sent or persisted. */
internal data class CanvasMergeAuthority(
    val versions: Map<String, Long>,
    val authors: Map<String, String>,
    val contentKinds: Map<String, KClass<out CanvasContent>>,
    val deletedGenerations: Map<String, Long>,
    val leases: Map<String, CanvasLease>,
)

/** Prepares every change before the host commits any of them; stale or forged batches are wholly rejected. */
internal object CanvasMergePolicy {
    fun prepare(
        command: CanvasCommand.Merge,
        document: CanvasDocument,
        actorId: String,
        authority: CanvasMergeAuthority,
    ): Map<String, CanvasElement?> {
        require(command.documentId == document.id && command.expectedGeneration == document.generation) {
            "The shared canvas changed. Review this offline copy again."
        }
        require(command.expectedRevision == document.revision) { "The board changed after review. Refresh the merge preview." }
        val current = document.elements.associateBy { it.id }
        val additions = command.changes.count { it is CanvasMergeChange.Add }
        require(authority.versions.size.toLong() + additions <= MAX_TRACKED_CANVAS_IDS) { "Save this board and start a new huddle." }
        var nextLayer = (document.elements.maxOfOrNull { it.zIndex }?.toLong() ?: -1L) + 1
        return command.changes.associate { change ->
            val result =
                when (change) {
                    is CanvasMergeChange.Add -> {
                        require(change.elementId !in authority.versions) { "An added object identifier was already used." }
                        require(
                            CanvasMergeContentPolicy.canAdd(change.element.content),
                        ) { "Game and widget state must use their own actions." }
                        CanvasWidgetPolicy.validateNew(change.element.content)
                        require(nextLayer <= Int.MAX_VALUE) { "The canvas layer limit was reached." }
                        change.element.copy(authorId = actorId, version = 0, zIndex = (nextLayer++).toInt())
                    }

                    is CanvasMergeChange.Update -> {
                        val previous = editable(change.elementId, change.expectedVersion, current, actorId, authority)
                        require(CanvasMergeContentPolicy.canEdit(previous.content, change.element.content)) {
                            "Game and widget state must use their own actions."
                        }
                        change.element.copy(authorId = previous.authorId)
                    }

                    is CanvasMergeChange.Delete -> {
                        val previous = editable(change.elementId, change.expectedVersion, current, actorId, authority)
                        require(
                            CanvasMergeContentPolicy.canDelete(previous.content),
                        ) { "Remove active game tables from the shared board directly." }
                        null
                    }

                    is CanvasMergeChange.Restore -> {
                        require(change.elementId !in current && authority.deletedGenerations[change.elementId] == document.generation) {
                            "This deleted object cannot be restored in the current canvas."
                        }
                        val version = requireNotNull(authority.versions[change.elementId]) { "The host does not know this deleted object." }
                        require(version > change.baseVersion) { "The deleted object version is inconsistent." }
                        require(authority.contentKinds[change.elementId] == change.element.content::class) {
                            "A restored object must retain its original content type."
                        }
                        require(change.element.content !is CanvasContent.Widget && change.element.content !is CanvasContent.Activity) {
                            "Game and widget state must use their own actions."
                        }
                        val author = requireNotNull(authority.authors[change.elementId]) { "The original author is unavailable." }
                        change.element.copy(authorId = author)
                    }
                }
            change.elementId to result
        }
    }

    private fun editable(
        id: String,
        version: Long,
        current: Map<String, CanvasElement>,
        actorId: String,
        authority: CanvasMergeAuthority,
    ): CanvasElement {
        val element = requireNotNull(current[id]) { "An object changed after merge review." }
        require(element.version == version) { "An object changed after merge review." }
        require(authority.leases[id]?.actorId.let { it == null || it == actorId }) { "Someone else is editing an object in this merge." }
        return element
    }
}

internal const val MAX_TRACKED_CANVAS_IDS = CanvasLimits.MAX_OPERATIONS + CanvasLimits.MAX_ELEMENTS
