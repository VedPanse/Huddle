package com.kotlinfoundation.koko.domain.model.drawing

/**
 * Accepted board state, ordered by the host's monotonically increasing [revision].
 * [generation] changes on clear, preventing delayed gestures from restoring a cleared board.
 * Only append-only updates to an author's existing stroke are accepted.
 */
data class DrawingBoard(
    val revision: Long = 0,
    val strokes: List<DrawingStroke> = emptyList(),
    val generation: Long = 0,
) {
    init {
        require(revision >= 0 && generation in 0..revision) { "Invalid board revision or generation." }
        require(strokes.size <= DrawingLimits.MAX_STROKES) { "The board has reached its stroke limit." }
        require(strokes.map { it.id }.distinct().size == strokes.size) { "Stroke identifiers must be unique." }
    }

    /** Accept a new stroke or a longer matching prefix; duplicate/retried prefixes are no-ops. */
    fun update(stroke: DrawingStroke): DrawingBoard {
        val index = strokes.indexOfFirst { it.id == stroke.id }
        return if (index < 0) {
            require(strokes.size < DrawingLimits.MAX_STROKES) { "The board has reached its stroke limit." }
            copy(revision = nextRevision(), strokes = strokes + stroke)
        } else {
            val existing = strokes[index]
            require(existing.authorId == stroke.authorId) { "Only the author can extend a stroke." }
            require(existing.colorArgb == stroke.colorArgb && existing.width == stroke.width) {
                "A stroke's color and width cannot change after it starts."
            }
            val sharedPointCount = minOf(existing.points.size, stroke.points.size)
            require((0 until sharedPointCount).all { existing.points[it] == stroke.points[it] }) {
                "A stroke can only append points, not replace accepted points."
            }
            if (stroke.points.size <= existing.points.size) {
                this
            } else {
                copy(
                    revision = nextRevision(),
                    strokes = strokes.toMutableList().apply { this[index] = stroke }.toList(),
                )
            }
        }
    }

    /** Clear accepted work and invalidate outstanding requests from the previous generation. */
    fun clear(): DrawingBoard =
        copy(
            revision = nextRevision(),
            strokes = emptyList(),
            generation = generation + 1,
        )

    /**
     * Apply the next ordered host update. Old events are harmless; gaps require a fresh snapshot.
     * A fresh event from a different generation is rejected rather than reviving cleared content.
     */
    fun applyRemoteStroke(
        revision: Long,
        stroke: DrawingStroke,
        generation: Long = this.generation,
    ): DrawingBoard {
        if (revision <= this.revision) return this
        require(revision == nextRevision()) { "A board update is missing; reconnect to refresh the board." }
        require(generation == this.generation) { "The board was cleared; reconnect to refresh the board." }
        val updated = update(stroke)
        require(updated.revision == revision) { "A newer host revision must contain a new contribution." }
        return updated
    }

    /** Apply the next host clear without accepting a skipped or inconsistent generation. */
    fun applyRemoteClear(
        revision: Long,
        generation: Long,
    ): DrawingBoard {
        if (revision <= this.revision) return this
        require(revision == nextRevision() && generation == this.generation + 1) {
            "A board update is missing; reconnect to refresh the board."
        }
        return clear()
    }

    private fun nextRevision(): Long {
        check(revision < Long.MAX_VALUE) { "The room has exhausted its revision counter." }
        return revision + 1
    }
}
