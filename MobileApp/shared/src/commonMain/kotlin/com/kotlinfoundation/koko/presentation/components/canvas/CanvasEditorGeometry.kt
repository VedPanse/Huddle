package com.kotlinfoundation.koko.presentation.components.canvas

import com.kotlinfoundation.koko.domain.model.canvas.CanvasBounds
import com.kotlinfoundation.koko.domain.model.canvas.CanvasContent
import com.kotlinfoundation.koko.domain.model.canvas.CanvasElement
import com.kotlinfoundation.koko.domain.model.canvas.CanvasLimits
import com.kotlinfoundation.koko.domain.model.canvas.CanvasPoint
import com.kotlinfoundation.koko.domain.model.canvas.CanvasTransform
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.sin

/** Resolves the frontmost visible hit, accounting for rotation, ink width and frame borders. */
internal fun hitTest(
    elements: List<CanvasElement>,
    point: CanvasPoint,
    tolerance: Double,
    erasing: Boolean = false,
): CanvasElement? =
    elements.sortedByDescending { it.zIndex }.firstOrNull { element ->
        val radians = -element.rotationDegrees * kotlin.math.PI / 180
        val dx = point.x - element.bounds.center.x
        val dy = point.y - element.bounds.center.y
        val local =
            point(
                element.bounds.center.x + dx * cos(radians) - dy * sin(radians),
                element.bounds.center.y + dx * sin(radians) + dy * cos(radians),
            )
        val outsideX = maxOf(element.bounds.x - local.x, local.x - element.bounds.x - element.bounds.width, 0.0)
        val outsideY = maxOf(element.bounds.y - local.y, local.y - element.bounds.y - element.bounds.height, 0.0)
        val touchesBounds = if (erasing) hypot(outsideX, outsideY) <= tolerance else element.bounds.contains(local)
        when (val content = element.content) {
            is CanvasContent.Ink -> {
                val points = content.points.map { element.bounds.world(it) }
                val radius = content.width / 2 + tolerance
                points.indices.any { index ->
                    val end = points[index]
                    val start = if (index == 0 || content.breaks.binarySearch(index) >= 0) end else points[index - 1]
                    segmentDistance(local, start, end) <= radius
                }
            }

            is CanvasContent.Frame -> {
                touchesBounds &&
                    minOf(
                        abs(local.x - element.bounds.x),
                        abs(local.x - element.bounds.x - element.bounds.width),
                        abs(local.y - element.bounds.y),
                        abs(local.y - element.bounds.y - element.bounds.height),
                    ) <= if (erasing) tolerance else tolerance * 2
            }

            else -> {
                touchesBounds
            }
        }
    }

private fun segmentDistance(
    p: CanvasPoint,
    a: CanvasPoint,
    b: CanvasPoint,
): Double {
    val dx = b.x - a.x
    val dy = b.y - a.y
    val length = dx * dx + dy * dy
    val t = if (length == 0.0) 0.0 else (((p.x - a.x) * dx + (p.y - a.y) * dy) / length).coerceIn(0.0, 1.0)
    return hypot(p.x - a.x - t * dx, p.y - a.y - t * dy)
}

/** Empty selections have no bounds; nonempty bounds share the editor's bounded world geometry. */
internal fun unionBounds(bounds: List<CanvasBounds>): CanvasBounds? =
    if (bounds.isEmpty()) {
        null
    } else {
        safeBounds(
            bounds.minOf { it.x },
            bounds.minOf { it.y },
            bounds.maxOf { it.x + it.width } - bounds.minOf { it.x },
            bounds.maxOf { it.y + it.height } - bounds.minOf { it.y },
        )
    }

internal fun transformed(
    element: CanvasElement,
    transform: CanvasTransform,
): CanvasElement =
    element.copy(
        bounds = transform.apply(element.bounds),
        rotationDegrees = (element.rotationDegrees + transform.rotationDegrees) % 360,
        content = (element.content as? CanvasContent.Ink)?.let { it.copy(width = it.width * transform.scale) } ?: element.content,
    )

internal fun boundsOf(points: List<CanvasPoint>): CanvasBounds =
    safeBounds(
        points.minOf { it.x },
        points.minOf { it.y },
        max(MIN_ELEMENT_EXTENT, points.maxOf { it.x } - points.minOf { it.x }),
        max(MIN_ELEMENT_EXTENT, points.maxOf { it.y } - points.minOf { it.y }),
    )

internal fun safeBounds(
    x: Double,
    y: Double,
    width: Double,
    height: Double,
): CanvasBounds {
    val w = width.coerceIn(MIN_ELEMENT_EXTENT, CanvasLimits.WORLD_LIMIT)
    val h = height.coerceIn(MIN_ELEMENT_EXTENT, CanvasLimits.WORLD_LIMIT)
    return CanvasBounds(
        x = x.coerceIn(-CanvasLimits.WORLD_LIMIT, CanvasLimits.WORLD_LIMIT - w),
        y = y.coerceIn(-CanvasLimits.WORLD_LIMIT, CanvasLimits.WORLD_LIMIT - h),
        width = w,
        height = h,
    )
}

internal fun point(
    x: Double,
    y: Double,
): CanvasPoint =
    CanvasPoint(x = x.coerceIn(-MAX_POINT_COORDINATE, MAX_POINT_COORDINATE), y = y.coerceIn(-MAX_POINT_COORDINATE, MAX_POINT_COORDINATE))

private const val MAX_POINT_COORDINATE = 900_000.0
private const val MIN_ELEMENT_EXTENT = 0.01
