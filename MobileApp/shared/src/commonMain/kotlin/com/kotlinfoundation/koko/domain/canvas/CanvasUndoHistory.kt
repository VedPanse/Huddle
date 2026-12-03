package com.kotlinfoundation.koko.domain.canvas

import com.kotlinfoundation.koko.domain.model.canvas.CanvasElement
import com.kotlinfoundation.koko.domain.model.canvas.CanvasLimits

/** Conditional per-person history; the host supplies its current versions, leases and commit boundary. */
internal class CanvasUndoHistory(
    private val versions: Map<String, Long>,
    private val leaseAvailable: (String, String) -> Boolean,
    private val commit: (Map<String, CanvasElement?>, String, Long) -> Unit,
) {
    private val undo = mutableMapOf<String, MutableList<HistoryAction>>()
    private val redo = mutableMapOf<String, MutableList<HistoryAction>>()

    fun canUndo(actorId: String): Boolean = canRestore(undo[actorId]?.lastOrNull())

    fun canRedo(actorId: String): Boolean = canRestore(redo[actorId]?.lastOrNull())

    fun record(
        actorId: String,
        before: Map<String, CanvasElement?>,
        after: Map<String, CanvasElement?>,
        nextVersions: Map<String, Long>,
    ) {
        // Host commits advance each changed object's version once, including deletion tombstones.
        val beforeVersions = nextVersions.mapValues { (_, version) -> version - 1 }
        push(undo, actorId, HistoryAction(before, after, beforeVersions, nextVersions))
        redo.remove(actorId)
    }

    fun restore(
        actorId: String,
        nowMillis: Long,
        undoing: Boolean,
    ) {
        val source = if (undoing) undo else redo
        val destination = if (undoing) redo else undo
        val action = requireNotNull(source[actorId]?.lastOrNull()) { "There is no action to undo or redo." }
        require(canRestore(action)) { "This action changed since you made it and cannot be undone safely." }
        action.restore.keys.forEach { id ->
            require(leaseAvailable(id, actorId)) { "Someone else is editing this object. Try again shortly." }
        }
        commit(action.restore, actorId, nowMillis)
        val stack = source.getValue(actorId)
        stack.removeAt(stack.lastIndex)
        val committedVersions = action.restore.keys.associateWith { versions.getValue(it) }
        rebaseRestoredState(stack, action.restoreVersions, committedVersions)
        push(
            destination,
            actorId,
            HistoryAction(action.reverse, action.restore, action.expectedVersions, committedVersions),
        )
    }

    /** Reconnects this person's history only at the exact restored revision, including deleted objects. */
    private fun rebaseRestoredState(
        stack: MutableList<HistoryAction>,
        restoredVersions: Map<String, Long>,
        committedVersions: Map<String, Long>,
    ) {
        stack.forEachIndexed { index, earlier ->
            val expected =
                earlier.expectedVersions.mapValues { (id, version) ->
                    if (version == restoredVersions[id]) committedVersions.getValue(id) else version
                }
            stack[index] = earlier.copy(expectedVersions = expected)
        }
    }

    fun clear() {
        undo.clear()
        redo.clear()
    }

    /** History entries are immutable; independent stacks retain the exact conditional restore links. */
    fun copyTo(target: CanvasUndoHistory) {
        target.undo.clear()
        target.redo.clear()
        target.undo.putAll(undo.mapValues { (_, stack) -> stack.toMutableList() })
        target.redo.putAll(redo.mapValues { (_, stack) -> stack.toMutableList() })
    }

    private fun canRestore(action: HistoryAction?): Boolean =
        action != null && action.expectedVersions.all { (id, version) -> versions[id] == version }

    private fun push(
        stacks: MutableMap<String, MutableList<HistoryAction>>,
        actorId: String,
        action: HistoryAction,
    ) {
        val stack = stacks.getOrPut(actorId) { mutableListOf() }
        if (stack.size >= CanvasLimits.MAX_UNDO_ACTIONS) stack.removeAt(0)
        stack += action
    }

    private data class HistoryAction(
        val restore: Map<String, CanvasElement?>,
        val reverse: Map<String, CanvasElement?>,
        val restoreVersions: Map<String, Long>,
        val expectedVersions: Map<String, Long>,
    )
}
