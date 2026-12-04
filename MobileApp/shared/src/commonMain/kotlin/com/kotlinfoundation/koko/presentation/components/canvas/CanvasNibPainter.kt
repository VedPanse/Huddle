package com.kotlinfoundation.koko.presentation.components.canvas

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.translate
import com.kotlinfoundation.koko.domain.model.canvas.CanvasContent
import com.kotlinfoundation.koko.domain.model.canvas.CanvasInkNib

/** Each run has continuous geometry. Singleton runs still leave a visible dab. */
internal class CanvasInkShape(val path: Path, val dabs: List<Offset>)

internal fun CanvasContent.Ink.shapeAt(extent: Size): CanvasInkShape {
    val path = Path()
    val dabs = mutableListOf<Offset>()
    var nextBreak = 0
    points.forEachIndexed { index, point ->
        val p = Offset(point.x.toFloat() * extent.width, point.y.toFloat() * extent.height)
        if (index == 0 || breaks.getOrNull(nextBreak) == index) {
            if (index > 0) nextBreak++
            path.moveTo(p.x, p.y)
            if (index + 1 == (breaks.getOrNull(nextBreak) ?: points.size)) dabs.add(p)
        } else {
            path.lineTo(p.x, p.y)
        }
    }
    return CanvasInkShape(path, dabs)
}

/** All live, preview and exported ink uses this nib in the same local drawing coordinates. */
internal fun DrawScope.paintCanvasNib(shape: CanvasInkShape, nib: CanvasInkNib, color: Color, width: Float) {
    fun stroke(widthFraction: Float, opacity: Float = 1f, cap: StrokeCap = StrokeCap.Round, dash: PathEffect? = null) {
        val diameter = width * widthFraction
        val ink = color.copy(alpha = color.alpha * opacity)
        drawPath(shape.path, ink, style = Stroke(diameter, cap = cap, join = StrokeJoin.Round, pathEffect = dash))
        shape.dabs.forEach { point ->
            if (cap == StrokeCap.Square) {
                drawRect(ink, point - Offset(diameter / 2, diameter / 2), Size(diameter, diameter))
            } else {
                drawCircle(ink, diameter / 2, point)
            }
        }
    }
    when (nib) {
        CanvasInkNib.PEN -> stroke(1f)
        CanvasInkNib.HIGHLIGHTER -> stroke(1f, cap = StrokeCap.Square)
        CanvasInkNib.PENCIL -> {
            // A fine graphite core with intermittent, softer edges.
            stroke(0.64f, 0.88f)
            stroke(1f, 0.36f, dash = PathEffect.dashPathEffect(floatArrayOf(width * 0.24f, width * 0.62f)))
        }
        CanvasInkNib.FOUNTAIN_PEN -> {
            // Sweeping a fixed oblique nib gives thick downstrokes and thin cross-strokes.
            for (filament in -2..2) {
                translate(width * 0.15f * filament, -width * 0.10f * filament) { stroke(0.31f) }
            }
        }
        CanvasInkNib.BRUSH -> {
            stroke(1f, 0.22f)
            stroke(0.78f, 0.52f)
            stroke(0.49f, 0.82f)
        }
    }
}
