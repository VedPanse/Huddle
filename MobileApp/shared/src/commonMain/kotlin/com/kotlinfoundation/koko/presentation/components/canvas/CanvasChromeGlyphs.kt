package com.kotlinfoundation.koko.presentation.components.canvas

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.unit.dp

internal enum class CanvasChromeIcon {
    BACK,
    CHEVRON_DOWN,
    DRAW,
    NOTE,
    SHAPES,
    TEXT,
    PHOTO,
    ADD,
    UNDO,
    REDO,
    SELECT,
    HAND,
    PEOPLE,
    SHARE,
    MORE,
    PLUS,
    MINUS,
    FIT,
    CLOSE,
    SIDEBAR,
    HISTORY,
}

/** Decorative glyph only; its containing control supplies the accessible label and click action. */
@Composable
internal fun CanvasChromeGlyph(
    icon: CanvasChromeIcon,
    tint: Color,
    modifier: Modifier = Modifier.size(22.dp),
) {
    Canvas(modifier) {
        withTransform({ scale(size.width / 24f, size.height / 24f, pivot = Offset.Zero) }) {
            drawChromeGlyph(icon, tint)
        }
    }
}

private fun DrawScope.drawChromeGlyph(
    icon: CanvasChromeIcon,
    tint: Color,
) {
    val stroke = Stroke(width = 1.55f, cap = StrokeCap.Round, join = StrokeJoin.Round)
    when (icon) {
        CanvasChromeIcon.BACK -> {
            chromePath(tint) {
                moveTo(14.5f, 5.5f)
                lineTo(8f, 12f)
                lineTo(14.5f, 18.5f)
            }
        }

        CanvasChromeIcon.CHEVRON_DOWN -> {
            chromePath(tint) {
                moveTo(7f, 10f)
                lineTo(12f, 15f)
                lineTo(17f, 10f)
            }
        }

        CanvasChromeIcon.DRAW -> {
            drawCircle(tint, 9.4f, Offset(12f, 12f), style = stroke)
            chromePath(tint) {
                moveTo(7.7f, 16.3f)
                lineTo(9.2f, 10.7f)
                lineTo(14.7f, 5.2f)
                lineTo(18.8f, 9.3f)
                lineTo(13.3f, 14.8f)
                close()
                moveTo(9.2f, 10.7f)
                lineTo(13.3f, 14.8f)
                moveTo(7.7f, 16.3f)
                lineTo(6.7f, 17.3f)
            }
        }

        CanvasChromeIcon.NOTE -> {
            chromePath(tint) {
                moveTo(6f, 3.5f)
                lineTo(18f, 3.5f)
                quadraticTo(20.5f, 3.5f, 20.5f, 6f)
                lineTo(20.5f, 15f)
                lineTo(15f, 20.5f)
                lineTo(6f, 20.5f)
                quadraticTo(3.5f, 20.5f, 3.5f, 18f)
                lineTo(3.5f, 6f)
                quadraticTo(3.5f, 3.5f, 6f, 3.5f)
                moveTo(15f, 20f)
                lineTo(15f, 17f)
                quadraticTo(15f, 15f, 17f, 15f)
                lineTo(20f, 15f)
            }
        }

        CanvasChromeIcon.SHAPES -> {
            drawRoundRect(tint, Offset(3f, 3.5f), Size(12f, 12f), CornerRadius(2f), style = stroke)
            drawCircle(tint, 5.3f, Offset(15.5f, 15.5f), style = stroke)
        }

        CanvasChromeIcon.TEXT -> {
            drawRoundRect(tint, Offset(3f, 4f), Size(18f, 16f), CornerRadius(2f), style = stroke)
            chromePath(tint) {
                moveTo(8f, 9f)
                lineTo(8f, 8f)
                lineTo(16f, 8f)
                lineTo(16f, 9f)
                moveTo(12f, 8f)
                lineTo(12f, 16f)
                moveTo(10f, 16f)
                lineTo(14f, 16f)
            }
        }

        CanvasChromeIcon.PHOTO -> {
            drawRoundRect(tint, Offset(3f, 4f), Size(18f, 16f), CornerRadius(2f), style = stroke)
            drawCircle(tint, 1.4f, Offset(8f, 9f), style = stroke)
            chromePath(tint) {
                moveTo(4f, 17f)
                lineTo(9.5f, 12f)
                lineTo(13f, 15f)
                lineTo(16f, 11f)
                lineTo(20f, 16f)
            }
        }

        CanvasChromeIcon.ADD, CanvasChromeIcon.PLUS -> {
            chromePath(tint) {
                moveTo(5f, 12f)
                lineTo(19f, 12f)
                moveTo(12f, 5f)
                lineTo(12f, 19f)
            }
        }

        CanvasChromeIcon.UNDO -> {
            chromePath(tint) {
                moveTo(8f, 5f)
                lineTo(3.5f, 9.5f)
                lineTo(8f, 14f)
                moveTo(4f, 9.5f)
                lineTo(14f, 9.5f)
                cubicTo(22f, 9.5f, 22f, 20f, 14f, 20f)
            }
        }

        CanvasChromeIcon.REDO -> {
            chromePath(tint) {
                moveTo(16f, 5f)
                lineTo(20.5f, 9.5f)
                lineTo(16f, 14f)
                moveTo(20f, 9.5f)
                lineTo(10f, 9.5f)
                cubicTo(2f, 9.5f, 2f, 20f, 10f, 20f)
            }
        }

        CanvasChromeIcon.SELECT -> {
            chromePath(tint) {
                moveTo(5f, 3.5f)
                lineTo(19f, 13f)
                lineTo(13f, 14f)
                lineTo(10f, 20.5f)
                close()
            }
        }

        CanvasChromeIcon.HAND -> {
            chromePath(tint) {
                moveTo(7f, 12f)
                lineTo(7f, 5.7f)
                cubicTo(7f, 3.5f, 10f, 3.5f, 10f, 5.7f)
                lineTo(10f, 11f)
                moveTo(10f, 9f)
                lineTo(10f, 4.5f)
                cubicTo(10f, 2.2f, 13f, 2.2f, 13f, 4.5f)
                lineTo(13f, 11f)
                moveTo(13f, 7f)
                cubicTo(13f, 4.5f, 16f, 4.5f, 16f, 7f)
                lineTo(16f, 12f)
                moveTo(16f, 9f)
                cubicTo(16f, 6.8f, 19f, 6.8f, 19f, 9f)
                lineTo(19f, 15f)
                cubicTo(19f, 23f, 10f, 23f, 7f, 18f)
                lineTo(3f, 12.5f)
                cubicTo(1.5f, 10.5f, 3.5f, 9f, 5f, 10.5f)
                lineTo(7f, 13f)
            }
        }

        CanvasChromeIcon.PEOPLE -> {
            drawCircle(tint, 2.8f, Offset(9f, 7f), style = stroke)
            drawCircle(tint, 2.3f, Offset(17f, 8.5f), style = stroke)
            chromePath(tint) {
                moveTo(2.5f, 20f)
                lineTo(2.5f, 18f)
                cubicTo(2.5f, 11f, 15.5f, 11f, 15.5f, 18f)
                lineTo(15.5f, 20f)
                moveTo(17f, 13.5f)
                cubicTo(22f, 13.5f, 21.5f, 17f, 21.5f, 19f)
            }
        }

        CanvasChromeIcon.SHARE -> {
            chromePath(tint) {
                moveTo(7f, 9f)
                lineTo(4.5f, 9f)
                lineTo(4.5f, 20.5f)
                lineTo(19.5f, 20.5f)
                lineTo(19.5f, 9f)
                lineTo(17f, 9f)
                moveTo(12f, 14f)
                lineTo(12f, 2.5f)
                moveTo(7.5f, 7f)
                lineTo(12f, 2.5f)
                lineTo(16.5f, 7f)
            }
        }

        CanvasChromeIcon.MORE -> {
            listOf(5f, 12f, 19f).forEach { drawCircle(tint, 1.4f, Offset(it, 12f)) }
        }

        CanvasChromeIcon.MINUS -> {
            chromePath(tint) {
                moveTo(5f, 12f)
                lineTo(19f, 12f)
            }
        }

        CanvasChromeIcon.FIT -> {
            chromePath(tint) {
                moveTo(8f, 4f)
                lineTo(4f, 4f)
                lineTo(4f, 8f)
                moveTo(16f, 4f)
                lineTo(20f, 4f)
                lineTo(20f, 8f)
                moveTo(4f, 16f)
                lineTo(4f, 20f)
                lineTo(8f, 20f)
                moveTo(20f, 16f)
                lineTo(20f, 20f)
                lineTo(16f, 20f)
            }
        }

        CanvasChromeIcon.CLOSE -> {
            chromePath(tint) {
                moveTo(6f, 6f)
                lineTo(18f, 18f)
                moveTo(18f, 6f)
                lineTo(6f, 18f)
            }
        }

        CanvasChromeIcon.SIDEBAR -> {
            drawRoundRect(tint, Offset(3f, 4f), Size(18f, 16f), CornerRadius(2.5f), style = stroke)
            chromePath(tint) {
                moveTo(8.5f, 4f)
                lineTo(8.5f, 20f)
            }
        }

        CanvasChromeIcon.HISTORY -> {
            chromePath(tint) {
                moveTo(4.2f, 9f)
                cubicTo(5.7f, 5f, 9.4f, 3.1f, 13.4f, 4f)
                cubicTo(17.8f, 4.8f, 20.6f, 8.4f, 20f, 12.8f)
                cubicTo(19.4f, 17.5f, 15.5f, 20.8f, 10.8f, 20f)
                cubicTo(7.4f, 19.4f, 5f, 17.1f, 4.2f, 14f)
                moveTo(3.5f, 5.5f)
                lineTo(3.5f, 10f)
                lineTo(8f, 10f)
                moveTo(12f, 8f)
                lineTo(12f, 12f)
                lineTo(15f, 14f)
            }
        }
    }
}

private fun DrawScope.chromePath(
    tint: Color,
    path: Path.() -> Unit,
) {
    drawPath(Path().apply(path), tint, style = Stroke(width = 1.55f, cap = StrokeCap.Round, join = StrokeJoin.Round))
}
