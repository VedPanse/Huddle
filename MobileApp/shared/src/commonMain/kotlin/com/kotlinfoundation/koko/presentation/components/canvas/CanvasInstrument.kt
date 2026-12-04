package com.kotlinfoundation.koko.presentation.components.canvas

import androidx.compose.foundation.Canvas
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.withTransform
import com.kotlinfoundation.koko.presentation.screens.canvasworkspace.CanvasTool
import kotlin.math.min

private const val INSTRUMENT_WIDTH = 30f
private const val INSTRUMENT_HEIGHT = 110f

/** All instruments share the same baseline. The parent clips the handles at the edge of the tray. */
@Composable
internal fun CanvasInstrument(
    tool: CanvasTool,
    ink: Color,
    modifier: Modifier = Modifier,
) {
    Canvas(modifier) {
        val scale = min(size.width / INSTRUMENT_WIDTH, size.height / INSTRUMENT_HEIGHT)
        withTransform({
            translate((size.width - INSTRUMENT_WIDTH * scale) / 2f, size.height - INSTRUMENT_HEIGHT * scale)
            scale(scale, scale, Offset.Zero)
        }) {
            when (tool) {
                CanvasTool.DRAW -> drawInstrumentPencil(ink)
                CanvasTool.PEN -> drawInstrumentFineliner(ink)
                CanvasTool.HIGHLIGHTER -> drawInstrumentMarker(ink)
                CanvasTool.ERASER, CanvasTool.PIXEL_ERASER -> drawInstrumentEraser()
                CanvasTool.REGION_SELECT -> drawInstrumentSelector()
                CanvasTool.RULER -> drawInstrumentRuler()
                CanvasTool.FOUNTAIN_PEN -> drawInstrumentFountain(ink)
                CanvasTool.BRUSH -> drawInstrumentBrush(ink)
                CanvasTool.SELECT, CanvasTool.HAND -> Unit
            }
        }
    }
}
