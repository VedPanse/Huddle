package com.kotlinfoundation.koko.domain.model.canvas

/** A deliberate decision about one private edit or one conflicting shared object. */
enum class CanvasMergeChoice { KEEP_REMOTE, USE_LOCAL }

/** Conflicts describe observed state, never a guess about another participant's intent. */
enum class CanvasMergeConflictKind {
    ADD_ADD,
    EDIT_EDIT,
    EDIT_DELETE,
    DELETE_EDIT,
    REMOTE_REVISION,
    UNSUPPORTED_CONTENT,
}

/** Whole-board decisions cannot be resolved by silently restoring individual pre-clear objects. */
enum class CanvasMergeDocumentConflictKind { GENERATION_CHANGED, RESOURCE_LIMIT }

data class CanvasMergeDocumentConflict(
    val kind: CanvasMergeDocumentConflictKind,
    val baseGeneration: Long,
    val localGeneration: Long,
    val remoteGeneration: Long,
)

/**
 * Proposed host edits. Absence in a snapshot is not proof that an identifier has never been used:
 * the host must validate Adds and Restores against its own bounded tombstone/version/author state.
 */
sealed interface CanvasMergeChange {
    val elementId: String

    data class Add(
        val element: CanvasElement,
    ) : CanvasMergeChange {
        override val elementId: String get() = element.id
    }

    data class Update(
        val expectedVersion: Long,
        val element: CanvasElement,
    ) : CanvasMergeChange {
        init {
            require(expectedVersion >= 0) { "Invalid merge version." }
        }

        override val elementId: String get() = element.id
    }

    data class Delete(
        override val elementId: String,
        val expectedVersion: Long,
    ) : CanvasMergeChange {
        init {
            requireCanvasId(elementId)
            require(expectedVersion >= 0) { "Invalid merge version." }
        }
    }

    /** Only an explicit conflict choice proposes restoration; unknown deleted IDs must be rejected by the host. */
    data class Restore(
        val baseVersion: Long,
        val element: CanvasElement,
    ) : CanvasMergeChange {
        init {
            require(baseVersion >= 0) { "Invalid merge base version." }
        }

        override val elementId: String get() = element.id
    }
}

/** A null [localChange] means the local payload cannot safely use an ordinary merge operation. */
data class CanvasMergeConflict(
    val elementId: String,
    val kind: CanvasMergeConflictKind,
    val base: CanvasElement?,
    val local: CanvasElement?,
    val remote: CanvasElement?,
    val localChange: CanvasMergeChange?,
) {
    init {
        requireCanvasId(elementId)
        val snapshots = listOfNotNull(base, local, remote)
        require(snapshots.isNotEmpty() && snapshots.all { it.id == elementId }) { "Invalid merge conflict snapshots." }
        require(localChange == null || localChange.elementId == elementId) { "Invalid merge conflict proposal." }
    }

    val canUseLocal: Boolean get() = localChange != null
}

/** Frozen review inputs; transient presence, ink previews, credentials and private game clues are absent. */
data class CanvasMergePlan(
    val base: CanvasDocument,
    val local: CanvasDocument,
    val remote: CanvasDocument,
    val automaticChanges: List<CanvasMergeChange>,
    val conflicts: List<CanvasMergeConflict>,
    val documentConflict: CanvasMergeDocumentConflict? = null,
) {
    val hasConflicts: Boolean get() = documentConflict != null || conflicts.isNotEmpty()
}

/**
 * A bounded review result, not accepted document state. The host applies the entire change list
 * atomically against these exact document/version preconditions and assigns canonical versions.
 */
data class CanvasMergeResolution(
    val documentId: String,
    val expectedGeneration: Long,
    val expectedRevision: Long,
    val changes: List<CanvasMergeChange>,
    val unresolvedConflicts: List<CanvasMergeConflict>,
    val documentConflict: CanvasMergeDocumentConflict?,
    val preview: CanvasDocument?,
) {
    val canApply: Boolean get() = documentConflict == null && unresolvedConflicts.isEmpty()
    val hasChanges: Boolean get() = changes.isNotEmpty()
}
