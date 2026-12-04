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
    if (this == CanvasInkNib.HIGHLIGHTER) (colorArgb and INK_RGB_MASK) or HIGHLIGHTER_ALPHA_MASK else colorArgb

internal fun CanvasInkNib.width(strokeWidth: Double): Double =
    strokeWidth *
        when (this) {
            CanvasInkNib.HIGHLIGHTER -> HIGHLIGHTER_WIDTH_SCALE
            CanvasInkNib.BRUSH -> BRUSH_WIDTH_SCALE
            CanvasInkNib.FOUNTAIN_PEN -> 2.0
            CanvasInkNib.PENCIL, CanvasInkNib.PEN -> 1.0
        }

private const val INK_RGB_MASK = 0x00FFFFFFL
private const val HIGHLIGHTER_ALPHA_MASK = 0x55000000L
private const val HIGHLIGHTER_WIDTH_SCALE = 5.0
private const val BRUSH_WIDTH_SCALE = 3.0
