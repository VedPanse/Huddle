package com.kotlinfoundation.koko.presentation.components.canvas

import androidx.compose.foundation.Canvas
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.withTransform
import com.kotlinfoundation.koko.presentation.screens.canvasworkspace.CanvasTool
import kotlin.math.min

/** All instruments share the same baseline. The parent clips the handles at the edge of the tray. */
@Composable
internal fun CanvasInstrument(tool: CanvasTool, ink: Color, modifier: Modifier = Modifier) {
    Canvas(modifier) {
        val scale = min(size.width / 30f, size.height / 110f)
        withTransform({
            translate((size.width - 30f * scale) / 2f, size.height - 110f * scale)
            scale(scale, scale, Offset.Zero)
        }) {
            when (tool) {
                CanvasTool.DRAW -> pencil(ink)
                CanvasTool.PEN -> fineliner(ink)
                CanvasTool.HIGHLIGHTER -> marker(ink)
                CanvasTool.ERASER, CanvasTool.PIXEL_ERASER -> eraser()
                CanvasTool.REGION_SELECT -> selector()
                CanvasTool.RULER -> ruler()
                CanvasTool.FOUNTAIN_PEN -> fountain(ink)
                CanvasTool.BRUSH -> brush(ink)
                CanvasTool.SELECT, CanvasTool.HAND -> Unit
            }
        }
    }
}

private val barrel = Brush.horizontalGradient(
    0f to Color(0xFF101011), 0.18f to Color(0xFF29292B), 0.4f to Color(0xFF363637),
    0.68f to Color(0xFF232324), 1f to Color(0xFF111112), startX = 4f, endX = 26f,
)
private val steel = Brush.horizontalGradient(
    listOf(Color(0xFF39393B), Color(0xFFACADB0), Color(0xFF515155), Color(0xFF1F1F21)), 6f, 24f,
)

private fun DrawScope.handle(top: Float, radius: Float = 10f) {
    drawRect(barrel, Offset(15f - radius, top), Size(radius * 2, 112f - top))
    drawLine(Color.White.copy(alpha = 0.1f), Offset(15.4f - radius, top), Offset(15.4f - radius, 112f), 0.8f)
}

private fun DrawScope.band(at: Float, ink: Color, radius: Float = 10f, height: Float = 3f) {
    drawRect(ink, Offset(15f - radius, at), Size(radius * 2, height))
    drawRect(Color.Black.copy(alpha = 0.2f), Offset(15f - radius, at + height - 0.65f), Size(radius * 2, 0.65f))
}

private fun tip(vararg points: Float): Path = Path().apply {
    moveTo(points[0], points[1])
    for (i in 2 until points.size step 2) lineTo(points[i], points[i + 1])
    close()
}

private fun DrawScope.pencil(ink: Color) {
    handle(47f)
    drawPath(tip(5f, 47f, 13.4f, 6f, 16.5f, 6f, 25f, 47f), barrel)
    drawPath(tip(12.6f, 10f, 14.3f, 2.3f, 15.5f, 1.8f, 17.4f, 10f), Color(0xFFEEECEA))
    band(50f, ink, height = 4f)
}

private fun DrawScope.fineliner(ink: Color) {
    handle(38f)
    drawRoundRect(barrel, Offset(7f, 23f), Size(16f, 20f), CornerRadius(2f))
    drawRect(steel, Offset(10.5f, 15f), Size(9f, 8f))
    drawRect(Color(0xFFADADB1), Offset(13.8f, 7f), Size(2.4f, 8f))
    drawRect(ink, Offset(14.1f, 4f), Size(1.8f, 4f))
    band(60f, ink)
}

private fun DrawScope.marker(ink: Color) {
    handle(46f)
    drawPath(tip(5f, 46f, 8f, 32f, 10f, 27f, 10f, 17f, 20f, 17f, 20f, 28f, 23f, 36f, 25f, 46f), barrel)
    drawPath(tip(10f, 17f, 10f, 10f, 19f, 4f, 20f, 5f, 20f, 17f), ink)
    band(53f, ink, height = 8f)
    repeat(3) { i -> drawLine(Color.White.copy(alpha = 0.13f), Offset(10f + i * 4, 77f), Offset(10f + i * 4, 90f), 0.7f) }
}

private fun DrawScope.eraser() {
    val rubber = Brush.horizontalGradient(listOf(Color(0xFFBD696E), Color(0xFFF1A5A5), Color(0xFFD38489)), 5f, 25f)
    drawRoundRect(rubber, Offset(5f, 5f), Size(20f, 34f), CornerRadius(4f))
    handle(25f)
    band(25f, Color(0xFF353537), height = 1f)
}

private fun DrawScope.selector() {
    handle(44f)
    val cone = tip(5f, 44f, 14f, 5f, 16f, 5f, 25f, 44f)
    drawPath(cone, barrel)
    withTransform({ clipPath(cone) }) {
        repeat(8) { i ->
            drawLine(Color(0xFF58585B), Offset(3f, 12f + i * 7), Offset(28f, -12f + i * 7), 2.3f)
        }
    }
}

private fun DrawScope.ruler() {
    val acrylic = Brush.horizontalGradient(listOf(Color(0xFF393B3A), Color(0xFF555954), Color(0xFF303331)), 4f, 26f)
    drawRoundRect(acrylic, Offset(4f, 5f), Size(22f, 111f), CornerRadius(2f))
    repeat(18) { i ->
        val y = 10f + i * 5.5f
        val width = if (i % 5 == 0) 9f else if (i % 2 == 0) 6f else 4f
        drawLine(Color(0xFFC1C5BC), Offset(4.5f, y), Offset(4.5f + width, y), 0.7f)
    }
}

private fun DrawScope.fountain(ink: Color) {
    handle(38f, 9f)
    val gold = Brush.horizontalGradient(listOf(Color(0xFF9C8B68), Color(0xFFEFE2B8), Color(0xFF8E8065)), 6f, 24f)
    drawPath(tip(15f, 2f, 23f, 20f, 20f, 33f, 10f, 33f, 7f, 20f), gold)
    drawLine(Color(0xFF4A463B), Offset(15f, 3f), Offset(15f, 21f), 0.9f)
    drawCircle(Color(0xFF504C41), 1.4f, Offset(15f, 21f))
    drawRect(barrel, Offset(9f, 33f), Size(12f, 6f))
    band(43f, ink, 9f, 2f)
}

private fun DrawScope.brush(ink: Color) {
    handle(45f, 7f)
    drawRoundRect(steel, Offset(8f, 26f), Size(14f, 22f), CornerRadius(2f))
    val bristles = Path().apply {
        moveTo(8f, 29f); cubicTo(3.5f, 17f, 13f, 9f, 18f, 1f)
        cubicTo(17f, 11f, 26f, 17f, 21f, 29f); close()
    }
    drawPath(bristles, Brush.horizontalGradient(listOf(Color(0xFF66503F), Color(0xFFAC8B6B), Color(0xFF6A503E)), 6f, 23f))
    withTransform({ clipPath(bristles) }) {
        drawRect(ink.copy(alpha = 0.85f), Offset(6f, 0f), Size(19f, 8f))
        repeat(3) { i -> drawLine(Color(0x88634F3D), Offset(12f + i * 3f, 28f), Offset(14f + i * 2f, 12f), 0.7f) }
    }
}
