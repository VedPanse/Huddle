package com.kotlinfoundation.koko.presentation.screens.canvasworkspace

/** Screen-space eraser radii shared by the pixel and object erasers. */
enum class CanvasEraserSize(
    val radiusDp: Int,
) {
    SMALL(SMALL_ERASER_RADIUS_DP),
    MEDIUM_SMALL(MEDIUM_SMALL_ERASER_RADIUS_DP),
    MEDIUM(MEDIUM_ERASER_RADIUS_DP),
    LARGE(LARGE_ERASER_RADIUS_DP),
    EXTRA_LARGE(EXTRA_LARGE_ERASER_RADIUS_DP),
}

private const val SMALL_ERASER_RADIUS_DP = 8
private const val MEDIUM_SMALL_ERASER_RADIUS_DP = 12
private const val MEDIUM_ERASER_RADIUS_DP = 16
private const val LARGE_ERASER_RADIUS_DP = 22
private const val EXTRA_LARGE_ERASER_RADIUS_DP = 30
