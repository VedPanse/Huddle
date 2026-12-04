package com.kotlinfoundation.koko.domain.model.canvas

/** Retains pen-up transitions between sampled vertices, even if a whole intervening run is skipped. */
internal fun subsampleInk(
    points: List<CanvasPoint>,
    breaks: List<Int>,
    limit: Int,
): Pair<List<CanvasPoint>, List<Int>> {
    if (points.size <= limit) return points to breaks
    require(limit >= 2)
    val retained = ArrayList<CanvasPoint>(limit)
    val newBreaks = mutableListOf<Int>()
    var nextBreak = 0
    repeat(limit) { index ->
        val source = index * points.lastIndex / (limit - 1)
        if (nextBreak < breaks.size && breaks[nextBreak] <= source) {
            newBreaks += index
            while (nextBreak < breaks.size && breaks[nextBreak] <= source) nextBreak++
        }
        retained += points[source]
    }
    return retained to newBreaks
}

/** Keeps bends with the largest remaining world-space error, including loops with coincident endpoints. */
internal fun sampleInkOutline(
    points: List<CanvasPoint>,
    limit: Int,
    width: Double = 1.0,
    height: Double = 1.0,
): List<CanvasPoint> {
    require(limit >= 2)
    if (points.size <= limit) return points

    data class Span(
        val start: Int,
        val end: Int,
        val split: Int,
        val error: Double,
    )

    fun span(
        start: Int,
        end: Int,
    ): Span {
        val origin = points[start]
        val dx = (points[end].x - origin.x) * width
        val dy = (points[end].y - origin.y) * height
        val lengthSquared = dx * dx + dy * dy
        var split = (start + end) / 2
        var largest = 0.0
        for (i in start + 1 until end) {
            val x = (points[i].x - origin.x) * width
            val y = (points[i].y - origin.y) * height
            val t = if (lengthSquared == 0.0) 0.0 else ((x * dx + y * dy) / lengthSquared).coerceIn(0.0, 1.0)
            val ex = x - t * dx
            val ey = y - t * dy
            val error = ex * ex + ey * ey
            if (error > largest) {
                largest = error
                split = i
            }
        }
        return Span(start, end, split, largest)
    }
    val spans = mutableListOf(span(0, points.lastIndex))
    val indices = mutableListOf(0, points.lastIndex)
    val priority = compareBy<Span> { it.error }.thenBy { it.end - it.start }
    while (indices.size < limit) {
        val best = spans.maxWith(priority)
        spans.remove(best)
        indices += best.split
        if (best.split - best.start > 1) spans += span(best.start, best.split)
        if (best.end - best.split > 1) spans += span(best.split, best.end)
    }
    return indices.sorted().map(points::get)
}
