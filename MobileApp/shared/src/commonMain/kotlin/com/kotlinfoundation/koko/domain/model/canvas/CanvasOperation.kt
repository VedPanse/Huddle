package com.kotlinfoundation.koko.domain.model.canvas

/** A client intent. The admitted endpoint supplies the actor separately at the host boundary. */
data class CanvasOperation(
    val id: String,
    val generation: Long,
    val command: CanvasCommand,
) {
    init {
        requireCanvasId(id)
        require(generation >= 0) { "Invalid operation generation." }
    }
}

/** Expected object versions allow independent concurrent edits without rewinding shared state. */
data class CanvasVersion(
    val elementId: String,
    val version: Long,
) {
    init {
        requireCanvasId(elementId)
        require(version >= 0) { "Invalid element version." }
    }
}

sealed interface CanvasCommand {
    /** Compare titles independently of concurrent drawing revisions. */
    data class Rename(
        val expectedTitle: String,
        val title: String,
    ) : CanvasCommand {
        init {
            require(expectedTitle.isEmpty() || CanvasDocument.isValidTitle(expectedTitle)) { "Invalid previous huddle name." }
            require(CanvasDocument.isValidTitle(title)) { "Invalid huddle name." }
        }
    }

    data class Add(
        val element: CanvasElement,
    ) : CanvasCommand

    data class Update(
        val elementId: String,
        val expectedVersion: Long,
        val element: CanvasElement,
    ) : CanvasCommand

    data class Delete(
        val elementId: String,
        val expectedVersion: Long,
    ) : CanvasCommand

    data class Transform(
        val targets: List<CanvasVersion>,
        val transform: CanvasTransform,
    ) : CanvasCommand

    data class AcquireLease(
        val elementId: String,
    ) : CanvasCommand

    data class ReleaseLease(
        val elementId: String,
    ) : CanvasCommand

    data class WidgetAction(
        val elementId: String,
        val expectedVersion: Long,
        val action: CanvasWidgetAction,
    ) : CanvasCommand

    /** One reviewed offline merge, accepted atomically and recorded as one conditional undo action. */
    data class Merge(
        val documentId: String,
        val expectedGeneration: Long,
        val expectedRevision: Long,
        val changes: List<CanvasMergeChange>,
    ) : CanvasCommand {
        init {
            requireCanvasId(documentId)
            require(expectedGeneration in 0..expectedRevision) { "Invalid merge checkpoint." }
            require(changes.size in 1..CanvasLimits.MAX_ELEMENTS && changes.map { it.elementId }.distinct().size == changes.size) {
                "A merge needs a bounded set of distinct changes."
            }
        }
    }

    data object Clear : CanvasCommand

    data object Undo : CanvasCommand

    data object Redo : CanvasCommand
}

sealed interface CanvasWidgetAction {
    data class Vote(
        val optionIndex: Int,
    ) : CanvasWidgetAction

    data object StartTimer : CanvasWidgetAction

    data object ResetTimer : CanvasWidgetAction

    data object RollDice : CanvasWidgetAction

    data object JoinConnectFour : CanvasWidgetAction

    data class PlayConnectFour(
        val column: Int,
    ) : CanvasWidgetAction {
        init {
            require(column in 0 until CanvasConnectFour.COLUMNS) { "Invalid Connect Four column." }
        }
    }

    data object ResetConnectFour : CanvasWidgetAction
}

/** Ephemeral host ownership of an edit focus. Leases never become saved document content. */
data class CanvasLease(
    val elementId: String,
    val actorId: String,
    val expiresAtMillis: Long,
)
