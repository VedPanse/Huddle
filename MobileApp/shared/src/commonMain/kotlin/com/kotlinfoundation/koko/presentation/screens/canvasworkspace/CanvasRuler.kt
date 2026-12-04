package com.kotlinfoundation.koko.presentation.screens.canvasworkspace

import com.kotlinfoundation.koko.domain.model.canvas.CanvasPoint
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.sin

/** A local straightedge in viewport dp. Only the ink drawn along an edge enters the document. */
data class CanvasRuler(
    val center: CanvasPoint,
    val angleDegrees: Double = 0.0,
) {
    private val radians = angleDegrees * PI / 180.0
    private val normalX = -sin(radians)
    private val normalY = cos(radians)

    private fun distanceFromAxis(point: CanvasPoint) = (point.x - center.x) * normalX + (point.y - center.y) * normalY

    internal fun contains(point: CanvasPoint) = abs(distanceFromAxis(point)) <= HALF_WIDTH_DP

    internal fun grabsBody(point: CanvasPoint) = abs(distanceFromAxis(point)) < HALF_WIDTH_DP - EDGE_TOLERANCE_DP

    internal fun nearbyEdge(point: CanvasPoint): Double? {
        val distance = distanceFromAxis(point)
        if (abs(abs(distance) - HALF_WIDTH_DP) > EDGE_TOLERANCE_DP) return null
        return if (distance >= 0) HALF_WIDTH_DP else -HALF_WIDTH_DP
    }

    internal fun project(
        point: CanvasPoint,
        edge: Double,
    ): CanvasPoint {
        val adjustment = edge - distanceFromAxis(point)
        return CanvasPoint(point.x + normalX * adjustment, point.y + normalY * adjustment)
    }

    /** Keep the originally touched point under the moving fingers, including off-center twists. */
    internal fun transformed(
        from: CanvasPoint,
        to: CanvasPoint,
        degrees: Double,
    ): CanvasRuler {
        val rotation = degrees * PI / 180.0
        val dx = center.x - from.x
        val dy = center.y - from.y
        val newCenter = CanvasPoint(to.x + dx * cos(rotation) - dy * sin(rotation), to.y + dx * sin(rotation) + dy * cos(rotation))
        return CanvasRuler(newCenter, (angleDegrees + degrees) % FULL_RULER_TURN_DEGREES)
    }

    internal fun rotatedWithMouse(
        from: CanvasPoint,
        to: CanvasPoint,
    ): CanvasRuler {
        fun bearing(point: CanvasPoint) = atan2(point.y - center.y, point.x - center.x)
        return transformed(center, center, (bearing(to) - bearing(from)) * HALF_RULER_TURN_DEGREES / PI)
    }

    companion object {
        const val HALF_WIDTH_DP = 54.0
        private const val EDGE_TOLERANCE_DP = 16.0
    }
}

private const val FULL_RULER_TURN_DEGREES = 360.0
private const val HALF_RULER_TURN_DEGREES = 180.0
