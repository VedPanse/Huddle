package com.kotlinfoundation.koko.domain.model.canvas

/** One proposed canonical value. It becomes visible only after the recovery group durably accepts it. */
data class CanvasReplicatedEdit(
    val operationId: String,
    val actorId: String,
    val previous: CanvasDocument,
    val next: CanvasDocument,
) {
    init {
        requireCanvasId(operationId)
        requireCanvasId(actorId)
        val nextRevision =
            next.revision == previous.revision ||
                (previous.revision < Long.MAX_VALUE && next.revision == previous.revision + 1)
        val nextGeneration =
            next.generation == previous.generation ||
                (previous.generation < Long.MAX_VALUE && next.generation == previous.generation + 1)
        require(previous.id == next.id && nextRevision && nextGeneration) {
            "A replicated edit must extend its exact canvas checkpoint."
        }
    }
}
