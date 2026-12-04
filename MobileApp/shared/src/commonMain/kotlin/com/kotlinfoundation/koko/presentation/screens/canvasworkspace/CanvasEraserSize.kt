package com.kotlinfoundation.koko.presentation.screens.canvasworkspace

/** Screen-space eraser radii shared by the pixel and object erasers. */
enum class CanvasEraserSize(val radiusDp: Int) {
    SMALL(8),
    MEDIUM_SMALL(12),
    MEDIUM(16),
    LARGE(22),
    EXTRA_LARGE(30),
}
