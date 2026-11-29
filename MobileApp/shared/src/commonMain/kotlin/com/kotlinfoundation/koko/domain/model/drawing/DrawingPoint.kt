package com.kotlinfoundation.koko.domain.model.drawing

/** A point in the board's unit square, independent of screen size and pixel density. */
data class DrawingPoint(
    val x: Float,
    val y: Float,
) {
    init {
        require(x.isFinite() && y.isFinite() && x in 0f..1f && y in 0f..1f) {
            "Drawing coordinates must be finite and inside the board."
        }
    }
}
