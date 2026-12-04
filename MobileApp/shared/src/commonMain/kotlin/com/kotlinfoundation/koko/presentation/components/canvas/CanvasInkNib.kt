package com.kotlinfoundation.koko.presentation.components.canvas

import com.kotlinfoundation.koko.domain.model.canvas.CanvasInkNib
import com.kotlinfoundation.koko.presentation.screens.canvasworkspace.CanvasTool

internal fun CanvasTool.inkNib(): CanvasInkNib =
    when (this) {
        CanvasTool.DRAW -> CanvasInkNib.PENCIL
        CanvasTool.PEN -> CanvasInkNib.PEN
        CanvasTool.FOUNTAIN_PEN -> CanvasInkNib.FOUNTAIN_PEN
        CanvasTool.HIGHLIGHTER -> CanvasInkNib.HIGHLIGHTER
        CanvasTool.BRUSH -> CanvasInkNib.BRUSH
        else -> error("Only drawing tools create ink.")
    }

internal fun CanvasInkNib.color(colorArgb: Long): Long =
    if (this == CanvasInkNib.HIGHLIGHTER) (colorArgb and 0x00FFFFFF) or 0x55000000 else colorArgb

internal fun CanvasInkNib.width(strokeWidth: Double): Double =
    strokeWidth * when (this) {
        CanvasInkNib.HIGHLIGHTER -> 5.0
        CanvasInkNib.BRUSH -> 3.0
        CanvasInkNib.FOUNTAIN_PEN -> 2.0
        CanvasInkNib.PENCIL, CanvasInkNib.PEN -> 1.0
    }
