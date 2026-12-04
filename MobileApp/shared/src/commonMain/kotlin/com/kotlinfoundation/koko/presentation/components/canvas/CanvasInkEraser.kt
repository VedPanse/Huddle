package com.kotlinfoundation.koko.presentation.components.canvas

import com.kotlinfoundation.koko.domain.model.canvas.CanvasContent
import com.kotlinfoundation.koko.domain.model.canvas.CanvasElement
import com.kotlinfoundation.koko.domain.model.canvas.CanvasLimits
import com.kotlinfoundation.koko.domain.model.canvas.CanvasPoint
import com.kotlinfoundation.koko.domain.model.canvas.subsampleInk
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.sin
import kotlin.math.sqrt

/** Clips ink centerlines against a swept eraser, retaining normalized coordinates and pen-up boundaries. */
internal fun eraseInkBetween(
    element: CanvasElement,
    from: CanvasPoint,
    to: CanvasPoint,
    radius: Double,
): CanvasElement? {
    val ink = element.content as? CanvasContent.Ink ?: return element
    val bounds = element.bounds
    val angle = -element.rotationDegrees * PI / 180
    val cx = bounds.center.x
    val cy = bounds.center.y
    val cosine = cos(angle)
    val sine = sin(angle)

    fun local(p: CanvasPoint) =
        Vec(
            (p.x - cx) * cosine - (p.y - cy) * sine + bounds.width / 2,
            (p.x - cx) * sine + (p.y - cy) * cosine + bounds.height / 2,
        )
    val start = local(from)
    val end = local(to)
    val reach = radius + ink.width / 2
    val outsideX = minOf(start.x, end.x) > bounds.width + reach || maxOf(start.x, end.x) < -reach
    return if (outsideX || minOf(start.y, end.y) > bounds.height + reach || maxOf(start.y, end.y) < -reach) {
        element
    } else {
        InkEraserClip(element, ink, EraserSweep(start, end, reach)).trim()
    }
}

/** Keeps the ordered surviving runs and pen-up boundaries for one swept eraser operation. */
private class InkEraserClip(
    private val element: CanvasElement,
    private val ink: CanvasContent.Ink,
    private val sweep: EraserSweep,
) {
    private val bounds = element.bounds
    private val result = mutableListOf<CanvasPoint>()
    private val breaks = mutableListOf<Int>()
    private var interrupted = true
    private var changed = false

    fun trim(): CanvasElement? {
        var first = 0
        for (run in 0..ink.breaks.size) {
            val last = (ink.breaks.getOrNull(run) ?: ink.points.size) - 1
            interrupted = true
            if (last == first) clipPoint(ink.points[first])
            for (i in first until last) clipSegment(ink.points[i], ink.points[i + 1])
            first = last + 1
        }
        return when {
            !changed -> {
                element
            }

            result.isEmpty() -> {
                null
            }

            else -> {
                // A densely sampled stroke can gain vertices at each cut. Thin only at its existing point budget.
                val sample = subsampleInk(result, breaks, CanvasLimits.MAX_POINTS_PER_INK)
                element.copy(content = ink.copy(points = sample.first, breaks = sample.second))
            }
        }
    }

    private fun append(point: CanvasPoint) {
        if (interrupted) {
            if (result.isNotEmpty()) breaks += result.size
            result += point
            interrupted = false
        } else if (result.last() != point) {
            result += point
        }
    }

    private fun scaled(p: CanvasPoint): Vec = Vec(p.x * bounds.width, p.y * bounds.height)

    private fun clipPoint(point: CanvasPoint) {
        if (sweep.cut(scaled(point), scaled(point)) != null) changed = true else append(point)
    }

    private fun clipSegment(
        a: CanvasPoint,
        b: CanvasPoint,
    ) {
        val cut = sweep.cut(scaled(a), scaled(b))
        if (cut == null) {
            append(a)
            append(b)
        } else {
            changed = true
            if (cut.first > 0.0) {
                append(a)
                append(interpolate(a, b, cut.first))
            }
            interrupted = true
            if (cut.second < 1.0) {
                append(interpolate(a, b, cut.second))
                append(b)
            }
        }
    }
}

private data class Vec(
    val x: Double,
    val y: Double,
)

private fun interpolate(
    a: CanvasPoint,
    b: CanvasPoint,
    t: Double,
) = CanvasPoint((a.x + (b.x - a.x) * t).coerceIn(0.0, 1.0), (a.y + (b.y - a.y) * t).coerceIn(0.0, 1.0))

/** A capsule is the union of its end disks and the strip bounded by their perpendicular diameters. */
private class EraserSweep(
    private val start: Vec,
    private val end: Vec,
    private val radius: Double,
) {
    private val length = hypot(end.x - start.x, end.y - start.y)
    private val ux = if (length > 0) (end.x - start.x) / length else 0.0
    private val uy = if (length > 0) (end.y - start.y) / length else 0.0

    private val left = minOf(start.x, end.x) - radius
    private val right = maxOf(start.x, end.x) + radius
    private val top = minOf(start.y, end.y) - radius
    private val bottom = maxOf(start.y, end.y) + radius

    fun cut(
        a: Vec,
        b: Vec,
    ): Pair<Double, Double>? {
        if (outsideBounds(a, b)) return null
        val dx = b.x - a.x
        val dy = b.y - a.y
        val denominator = dx * dx + dy * dy

        fun disk(c: Vec): Pair<Double, Double>? {
            val x = a.x - c.x
            val y = a.y - c.y
            val distance = x * x + y * y - radius * radius
            if (denominator == 0.0) return if (distance <= 0.0) 0.0 to 1.0 else null
            val dot = x * dx + y * dy
            val discriminant = dot * dot - denominator * distance
            return if (discriminant < 0.0) {
                null
            } else {
                val root = sqrt(discriminant)
                overlap((-dot - root) / denominator, (-dot + root) / denominator)
            }
        }
        val tip = disk(start)
        return if (length == 0.0) {
            tip
        } else {
            val x = a.x - start.x
            val y = a.y - start.y
            val along = interval(x * ux + y * uy, dx * ux + dy * uy, 0.0, length)
            val across = interval(y * ux - x * uy, dy * ux - dx * uy, -radius, radius)
            val strip =
                if (along != null && across != null) {
                    overlap(maxOf(along.first, across.first), minOf(along.second, across.second))
                } else {
                    null
                }
            val cuts = listOfNotNull(tip, strip, disk(end))
            if (cuts.isEmpty()) null else cuts.minOf { it.first } to cuts.maxOf { it.second }
        }
    }

    private fun outsideBounds(
        a: Vec,
        b: Vec,
    ): Boolean = maxOf(a.x, b.x) < left || minOf(a.x, b.x) > right || maxOf(a.y, b.y) < top || minOf(a.y, b.y) > bottom

    private fun interval(
        origin: Double,
        delta: Double,
        low: Double,
        high: Double,
    ): Pair<Double, Double>? {
        if (delta == 0.0) return if (origin in low..high) 0.0 to 1.0 else null
        val t0 = (low - origin) / delta
        val t1 = (high - origin) / delta
        return overlap(minOf(t0, t1), maxOf(t0, t1))
    }

    private fun overlap(
        low: Double,
        high: Double,
    ): Pair<Double, Double>? {
        val first = maxOf(0.0, low)
        val last = minOf(1.0, high)
        return if (last > first) first to last else null
    }
}
