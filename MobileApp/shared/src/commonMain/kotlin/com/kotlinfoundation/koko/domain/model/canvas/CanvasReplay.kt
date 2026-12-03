package com.kotlinfoundation.koko.domain.model.canvas

/** A local, bounded sequence of accepted states. Private game projections never enter this journal. */
data class CanvasReplay(
    val base: CanvasDocument,
    val steps: List<CanvasReplayStep> = emptyList(),
) {
    init {
        require(steps.size <= MAX_STEPS) { "The canvas replay is too long." }
        require(steps.zipWithNext().all { (a, b) -> b.revision > a.revision }) { "Replay changes are out of order." }
        require(steps.firstOrNull()?.let { it.revision > base.revision } != false) { "Replay changes precede their checkpoint." }
    }

    val frameCount: Int get() = steps.size + 1

    fun frame(index: Int): CanvasDocument {
        require(index in 0 until frameCount)
        return steps.take(index).fold(base) { document, change -> change.applyTo(document) }
    }

    /** Conflated observations remain valid checkpoints; unobserved intermediate states are not invented. */
    fun append(document: CanvasDocument): CanvasReplay =
        if (document.id != base.id || document.revision < frame(frameCount - 1).revision) {
            CanvasReplay(document)
        } else {
            val previous = frame(frameCount - 1)
            when {
                previous == document -> this
                previous.revision == document.revision -> CanvasReplay(document)
                else -> appendChange(document, previous)
            }
        }

    private fun appendChange(
        document: CanvasDocument,
        previous: CanvasDocument,
    ): CanvasReplay {
        val previousById = previous.elements.associateBy { it.id }
        val nextIds = document.elements.map { it.id }.toSet()
        val step =
            CanvasReplayStep(
                document.revision,
                document.generation,
                document.elements.filter { previousById[it.id] != it },
                previousById.keys - nextIds,
                document.title.takeIf { it != previous.title },
            )
        return if (steps.size < MAX_STEPS) copy(steps = steps + step) else CanvasReplay(steps.first().applyTo(base), steps.drop(1) + step)
    }

    /** Discards the oldest transition while preserving an exact starting checkpoint. */
    fun trimFirst(): CanvasReplay = if (steps.isEmpty()) this else CanvasReplay(steps.first().applyTo(base), steps.drop(1))

    companion object {
        const val MAX_STEPS = 256
    }
}

data class CanvasReplayStep(
    val revision: Long,
    val generation: Long,
    val changed: List<CanvasElement>,
    val deleted: Set<String>,
    val title: String? = null,
) {
    fun applyTo(document: CanvasDocument): CanvasDocument {
        require(revision > document.revision && generation >= document.generation && generation <= revision) { "Invalid replay revision." }
        val byId = changed.associateBy { it.id }
        require(byId.size == changed.size && deleted.none { it in byId }) { "Invalid replay object changes." }
        val existing = document.elements.map { it.id }.toSet()
        return document.copy(
            revision = revision,
            generation = generation,
            title = title ?: document.title,
            elements =
                document.elements.mapNotNull { element -> if (element.id in deleted) null else byId[element.id] ?: element } +
                    changed.filterNot { it.id in existing },
        )
    }
}
