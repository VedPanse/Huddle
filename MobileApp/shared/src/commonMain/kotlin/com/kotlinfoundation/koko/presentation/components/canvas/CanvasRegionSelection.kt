package com.kotlinfoundation.koko.presentation.components.canvas

import com.kotlinfoundation.koko.domain.model.canvas.CanvasElement
import com.kotlinfoundation.koko.domain.model.canvas.CanvasPoint

/** Selects object centers within a closed freehand region and keeps existing groups intact. */
internal fun regionSelection(
    elements: List<CanvasElement>,
    path: List<CanvasPoint>,
): Set<String> {
    if (path.size < MIN_REGION_VERTICES) return emptySet()
    val enclosed =
        elements.filter { element ->
            val point = element.bounds.center
            var inside = false
            var previous = path.last()
            for (current in path) {
                if ((previous.y > point.y) != (current.y > point.y)) {
                    val crossing = previous.x + (current.x - previous.x) * (point.y - previous.y) / (current.y - previous.y)
                    if (point.x < crossing) inside = !inside
                }
                previous = current
            }
            inside
        }
    val groups = enclosed.mapNotNullTo(mutableSetOf()) { it.groupId }
    return (enclosed.asSequence() + elements.asSequence().filter { it.groupId in groups }).mapTo(mutableSetOf()) { it.id }
}

private const val MIN_REGION_VERTICES = 3
