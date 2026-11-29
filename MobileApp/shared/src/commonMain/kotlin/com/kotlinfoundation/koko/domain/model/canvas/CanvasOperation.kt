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
}

/** Ephemeral host ownership of an edit focus. Leases never become saved document content. */
data class CanvasLease(
    val elementId: String,
    val actorId: String,
    val expiresAtMillis: Long,
)
