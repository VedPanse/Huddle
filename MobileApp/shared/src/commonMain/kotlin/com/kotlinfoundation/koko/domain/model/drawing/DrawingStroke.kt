package com.kotlinfoundation.koko.domain.model.drawing

/**
 * An immutable stroke in normalized board coordinates. [width] is a fraction of board width.
 * A stroke identifier remains stable while its author appends points during a gesture.
 */
data class DrawingStroke(
    val id: String,
    val authorId: String,
    val colorArgb: Long,
    val width: Float,
    val points: List<DrawingPoint>,
) {
    init {
        requireValidDrawingId(id)
        requireValidDrawingId(authorId)
        require(colorArgb in 0L..MAX_ARGB_COLOR) { "Stroke color must be a 32-bit ARGB value." }
        require(width.isFinite() && width in DrawingLimits.MIN_WIDTH..DrawingLimits.MAX_WIDTH) {
            "Stroke width is outside the supported range."
        }
        require(points.size in 1..DrawingLimits.MAX_POINTS_PER_STROKE) {
            "A stroke must have between 1 and ${DrawingLimits.MAX_POINTS_PER_STROKE} points."
        }
    }
}

/** Resource limits shared by the host, clients, and input validation. */
object DrawingLimits {
    const val MAX_STROKES = 500
    const val MAX_POINTS_PER_STROKE = 2048
    const val MAX_ID_LENGTH = 96
    const val MAX_NAME_LENGTH = 48
    const val MIN_WIDTH = 0.001f
    const val MAX_WIDTH = 0.03f
}

internal fun requireValidDrawingId(id: String) {
    require(id.isNotEmpty() && id.length <= DrawingLimits.MAX_ID_LENGTH) {
        "Drawing identifiers must have between 1 and ${DrawingLimits.MAX_ID_LENGTH} characters."
    }
    require(id.all { it in 'a'..'z' || it in 'A'..'Z' || it in '0'..'9' || it == '-' || it == '_' }) {
        "Drawing identifiers contain unsupported characters."
    }
}

private const val MAX_ARGB_COLOR = 0xFFFFFFFFL
