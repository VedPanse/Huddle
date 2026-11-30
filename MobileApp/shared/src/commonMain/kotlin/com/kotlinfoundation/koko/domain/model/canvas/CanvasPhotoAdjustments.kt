package com.kotlinfoundation.koko.domain.model.canvas

/** Bounded color instructions that preserve the original photo asset through editing and replay. */
data class CanvasPhotoAdjustments(
    val brightness: Double = 0.0,
    val contrast: Double = 1.0,
    val saturation: Double = 1.0,
    val warmth: Double = 0.0,
    val filter: CanvasPhotoFilter = CanvasPhotoFilter.ORIGINAL,
) {
    init {
        require(brightness.isFinite() && brightness in -1.0..1.0 && warmth.isFinite() && warmth in -1.0..1.0) {
            "Invalid photo brightness or warmth."
        }
        require(contrast.isFinite() && contrast in 0.0..2.0 && saturation.isFinite() && saturation in 0.0..2.0) {
            "Invalid photo contrast or saturation."
        }
    }
}

/** Named color treatments interpreted identically by the live renderer and PNG export. */
enum class CanvasPhotoFilter { ORIGINAL, MONO, SEPIA, VIVID, COOL, WARM }
