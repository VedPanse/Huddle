package com.kotlinfoundation.koko.domain.model.canvas

/** One proposed canonical value. It becomes visible only after the recovery group durably accepts it. */
data class CanvasReplicatedEdit(
    val operationId: String,
    val actorId: String,
    val previous: CanvasDocument,
    val next: CanvasDocument,
    val operationCount: Int = 1,
) {
    init {
        requireCanvasId(operationId)
        requireCanvasId(actorId)
        require(operationCount in 1..MAX_INK_BATCH)
        if (operationCount > 1) {
            require(previous.generation == next.generation && previous.title == next.title)
            require(next.elements.size == previous.elements.size + operationCount)
            require(next.elements.subList(0, previous.elements.size) == previous.elements)
            require(next.elements.takeLast(operationCount).all { it.authorId == actorId && it.content is CanvasContent.Ink })
        }
        val nextRevision =
            (operationCount == 1 && next.revision == previous.revision) ||
                next.revision - previous.revision == operationCount.toLong()
        val nextGeneration =
            next.generation == previous.generation ||
                (previous.generation < Long.MAX_VALUE && next.generation == previous.generation + 1)
        require(previous.id == next.id && nextRevision && nextGeneration) {
            "A replicated edit must extend its exact canvas checkpoint."
        }
    }

    companion object {
        internal const val MAX_INK_BATCH = 8
    }
}
