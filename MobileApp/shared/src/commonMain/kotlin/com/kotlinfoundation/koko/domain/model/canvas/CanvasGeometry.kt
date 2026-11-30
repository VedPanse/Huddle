package com.kotlinfoundation.koko.domain.model.canvas

import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin

/** Finite document coordinates, independent of any participant's local camera. */
data class CanvasPoint(
    val x: Double,
    val y: Double,
) {
    init {
        require(
            x.isFinite() && y.isFinite() &&
                abs(x) <= CanvasLimits.WORLD_LIMIT && abs(y) <= CanvasLimits.WORLD_LIMIT,
        ) { "Canvas coordinates are outside the supported area." }
    }
}

/** Unrotated element extent in world units; rotation is stored on its element. */
data class CanvasBounds(
    val x: Double,
    val y: Double,
    val width: Double,
    val height: Double,
) {
    init {
        CanvasPoint(x, y)
        require(
            width.isFinite() && height.isFinite() && width > 0.0 && height > 0.0 &&
                width <= CanvasLimits.WORLD_LIMIT && height <= CanvasLimits.WORLD_LIMIT,
        ) { "Canvas dimensions are outside the supported range." }
        CanvasPoint(x + width, y + height)
    }

    val center: CanvasPoint get() = CanvasPoint(x + width / 2, y + height / 2)

    fun contains(point: CanvasPoint): Boolean = point.x in x..x + width && point.y in y..y + height

    fun local(point: CanvasPoint): CanvasPoint = CanvasPoint((point.x - x) / width, (point.y - y) / height)

    fun world(point: CanvasPoint): CanvasPoint = CanvasPoint(x + point.x * width, y + point.y * height)
}

/** A uniform group transform around a world-space pivot; camera transforms never enter documents. */
data class CanvasTransform(
    val translationX: Double = 0.0,
    val translationY: Double = 0.0,
    val scale: Double = 1.0,
    val rotationDegrees: Double = 0.0,
    val pivot: CanvasPoint = CanvasPoint(0.0, 0.0),
) {
    init {
        require(
            translationX.isFinite() && translationY.isFinite() && rotationDegrees.isFinite() &&
                scale.isFinite() && scale in MIN_TRANSFORM_SCALE..MAX_TRANSFORM_SCALE,
        ) { "Invalid canvas transform." }
    }

    fun apply(point: CanvasPoint): CanvasPoint {
        val angle = rotationDegrees * kotlin.math.PI / HALF_TURN_DEGREES
        val dx = (point.x - pivot.x) * scale
        val dy = (point.y - pivot.y) * scale
        return CanvasPoint(
            pivot.x + dx * cos(angle) - dy * sin(angle) + translationX,
            pivot.y + dx * sin(angle) + dy * cos(angle) + translationY,
        )
    }

    fun apply(bounds: CanvasBounds): CanvasBounds {
        val center = apply(bounds.center)
        val width = bounds.width * scale
        val height = bounds.height * scale
        return CanvasBounds(center.x - width / 2, center.y - height / 2, width, height)
    }
}

/** Non-destructive normalized source crop. Original assets remain immutable. */
data class CanvasCrop(
    val left: Double = 0.0,
    val top: Double = 0.0,
    val right: Double = 1.0,
    val bottom: Double = 1.0,
) {
    init {
        require(
            listOf(left, top, right, bottom).all { it.isFinite() && it in 0.0..1.0 } && left < right && top < bottom,
        ) { "Invalid photo crop." }
    }
}

/** Resource budgets apply to local, imported, and remote documents alike. */
object CanvasLimits {
    const val WORLD_LIMIT = 1_000_000.0
    const val MAX_ELEMENTS = 2_000
    const val MAX_ASSETS = 256
    const val MAX_POINTS_PER_INK = 2_048
    const val MAX_TOTAL_POINTS = 100_000
    const val MAX_TEXT_LENGTH = 4_096
    const val MAX_CHECKPOINT_BYTES = 8 * 1024 * 1024
    const val MAX_OPERATION_BYTES = 256 * 1024
    const val MAX_OPERATIONS = 50_000
    const val MAX_UNDO_ACTIONS = 100
    const val LEASE_MILLIS = 5_000L
}

internal fun requireCanvasId(value: String) {
    require(
        value.length in 1..MAX_IDENTIFIER_LENGTH && value.all { it.isLetterOrDigit() || it == '-' || it == '_' || it == '.' },
    ) { "Invalid canvas identifier." }
}

internal fun requireCanvasColor(value: Long) {
    require(value in 0..MAX_ARGB_COLOR) { "Invalid canvas color." }
}

private const val MIN_TRANSFORM_SCALE = 0.01
private const val MAX_TRANSFORM_SCALE = 100.0
private const val HALF_TURN_DEGREES = 180.0
private const val MAX_IDENTIFIER_LENGTH = 128
private const val MAX_ARGB_COLOR = 0xFFFFFFFFL
