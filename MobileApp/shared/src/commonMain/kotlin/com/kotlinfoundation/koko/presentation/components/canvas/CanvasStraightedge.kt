package com.kotlinfoundation.koko.presentation.components.canvas

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.kotlinfoundation.koko.designsystem.theme.HuddleFontFamily
import com.kotlinfoundation.koko.presentation.screens.canvasworkspace.CanvasRuler
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.roundToInt
import kotlin.math.sin

private val rulerFace = listOf(Color(0xCFDCDCDD), Color(0xC9BFBFC1))
private val graduationColor = Color.Black.copy(alpha = 0.54f)
private val dialColor = Color(0xFFE4E4E4)
private val indicatorColor = Color(0xFFBE4240)

/** Draws the local straightedge in viewport coordinates, independent of the board's zoom. */
@Composable
internal fun CanvasStraightedge(ruler: CanvasRuler) {
    val measurer = rememberTextMeasurer()
    val label =
        measurer.measure(
            text = "${ruler.angleDegrees.roundToInt()}°",
            style = TextStyle(color = Color.Black, fontFamily = HuddleFontFamily, fontSize = 16.sp),
        )
    Canvas(Modifier.fillMaxSize()) {
        val center = Offset(ruler.center.x.toFloat() * density, ruler.center.y.toFloat() * density)
        val radians = ruler.angleDegrees * PI / 180
        val axis = Offset(cos(radians).toFloat(), sin(radians).toFloat())
        val delta = this.center - center
        val midpoint = delta.x * axis.x + delta.y * axis.y
        val extent = (size.width * abs(axis.x) + size.height * abs(axis.y)) / 2
        translate(center.x, center.y) {
            rotate(ruler.angleDegrees.toFloat(), Offset.Zero) {
                drawRulerBody(midpoint - extent, midpoint + extent)
            }
            drawAngleDial(ruler.angleDegrees.toFloat())
            drawText(label, topLeft = Offset(-label.size.width / 2f, -label.size.height / 2f))
        }
    }
}

private fun DrawScope.drawRulerBody(
    start: Float,
    end: Float,
) {
    val halfWidth =
        CanvasRuler.HALF_WIDTH_DP
            .toFloat()
            .dp
            .toPx()
    drawRect(
        brush = Brush.verticalGradient(rulerFace, startY = -halfWidth, endY = halfWidth),
        topLeft = Offset(start, -halfWidth),
        size = Size(end - start, 2 * halfWidth),
    )
    val spacing = 5.dp.toPx()
    val firstTick = floor(start / spacing).toInt()
    val lastTick = ceil(end / spacing).toInt()
    for (tick in firstTick..lastTick) {
        val length =
            when {
                tick % 10 == 0 -> 14.dp
                tick % 5 == 0 -> 9.dp
                else -> 4.dp
            }.toPx()
        val x = tick * spacing
        val width = 0.5.dp.toPx()
        drawLine(graduationColor, Offset(x, -halfWidth), Offset(x, -halfWidth + length), width)
        drawLine(graduationColor, Offset(x, halfWidth), Offset(x, halfWidth - length), width)
    }
}

private fun DrawScope.drawAngleDial(angleDegrees: Float) {
    val radius = 33.dp.toPx()
    val rim = radius - 2.dp.toPx()
    drawCircle(dialColor, radius, Offset.Zero)
    for (degree in 0 until FULL_DIAL_DEGREES step DIAL_TICK_STEP_DEGREES) {
        rotate(degree.toFloat(), Offset.Zero) {
            val length = if (degree % 20 == 0) 6.dp else 3.dp
            drawLine(graduationColor, Offset(rim - length.toPx(), 0f), Offset(rim, 0f), 0.5.dp.toPx())
        }
    }
    rotate(angleDegrees, Offset.Zero) {
        val inner = rim - 8.dp.toPx()
        drawLine(indicatorColor, Offset(inner, 0f), Offset(rim, 0f), 1.dp.toPx())
        drawLine(indicatorColor, Offset(-inner, 0f), Offset(-rim, 0f), 1.dp.toPx())
    }
}

private const val FULL_DIAL_DEGREES = 360
private const val DIAL_TICK_STEP_DEGREES = 4
