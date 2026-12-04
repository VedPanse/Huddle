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
