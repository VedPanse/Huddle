package com.kotlinfoundation.koko.presentation.components.canvas

import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.withTransform

private const val HANDLE_CENTER_X = 15f
private const val HANDLE_BOTTOM = 112f
private const val HANDLE_EDGE_X = 15.4f
private const val HANDLE_EDGE_ALPHA = 0.1f
private const val HANDLE_EDGE_STROKE = 0.8f
private const val DEFAULT_HANDLE_RADIUS = 10f
private const val DEFAULT_BAND_HEIGHT = 3f
private const val BAND_SHADOW_ALPHA = 0.2f
private const val BAND_SHADOW_HEIGHT = 0.65f

private val barrel =
    Brush.horizontalGradient(
        0f to Color(0xFF101011),
        0.18f to Color(0xFF29292B),
        0.4f to Color(0xFF363637),
        0.68f to Color(0xFF232324),
        1f to Color(0xFF111112),
        startX = 4f,
        endX = 26f,
    )
private val steel =
    Brush.horizontalGradient(
        listOf(Color(0xFF39393B), Color(0xFFACADB0), Color(0xFF515155), Color(0xFF1F1F21)),
        6f,
        24f,
    )

private fun DrawScope.handle(
    top: Float,
    radius: Float = DEFAULT_HANDLE_RADIUS,
) {
    drawRect(barrel, Offset(HANDLE_CENTER_X - radius, top), Size(radius * 2, HANDLE_BOTTOM - top))
    drawLine(
        Color.White.copy(alpha = HANDLE_EDGE_ALPHA),
        Offset(HANDLE_EDGE_X - radius, top),
        Offset(HANDLE_EDGE_X - radius, HANDLE_BOTTOM),
        HANDLE_EDGE_STROKE,
    )
}

private fun DrawScope.band(
    at: Float,
    ink: Color,
    radius: Float = DEFAULT_HANDLE_RADIUS,
    height: Float = DEFAULT_BAND_HEIGHT,
) {
    drawRect(ink, Offset(HANDLE_CENTER_X - radius, at), Size(radius * 2, height))
    drawRect(
        Color.Black.copy(alpha = BAND_SHADOW_ALPHA),
        Offset(HANDLE_CENTER_X - radius, at + height - BAND_SHADOW_HEIGHT),
        Size(radius * 2, BAND_SHADOW_HEIGHT),
    )
}

private fun tip(vararg points: Float): Path =
    Path().apply {
        moveTo(points[0], points[1])
        for (i in 2 until points.size step 2) lineTo(points[i], points[i + 1])
        close()
    }

// The coordinates and pigments below are the original instrument artwork.
private data class InstrumentRect(
    val topLeft: Offset,
    val size: Size,
    val corner: CornerRadius = CornerRadius.Zero,
)

private data class InstrumentLine(
    val start: Offset,
    val end: Offset,
    val strokeWidth: Float,
)

private val pencilWood = tip(5f, 47f, 13.4f, 6f, 16.5f, 6f, 25f, 47f)
private val pencilLead = tip(12.6f, 10f, 14.3f, 2.3f, 15.5f, 1.8f, 17.4f, 10f)
private val pencilLeadColor = Color(0xFFEEECEA)
private const val PENCIL_HANDLE_TOP = 47f
private const val PENCIL_BAND_TOP = 50f
private const val PENCIL_BAND_HEIGHT = 4f

internal fun DrawScope.drawInstrumentPencil(ink: Color) {
    handle(PENCIL_HANDLE_TOP)
    drawPath(pencilWood, barrel)
    drawPath(pencilLead, pencilLeadColor)
    band(PENCIL_BAND_TOP, ink, height = PENCIL_BAND_HEIGHT)
}

private val finelinerCollar = InstrumentRect(Offset(7f, 23f), Size(16f, 20f), CornerRadius(2f))
private val finelinerSleeve = InstrumentRect(Offset(10.5f, 15f), Size(9f, 8f))
private val finelinerNib = InstrumentRect(Offset(13.8f, 7f), Size(2.4f, 8f))
private val finelinerTip = InstrumentRect(Offset(14.1f, 4f), Size(1.8f, 4f))
private val finelinerNibColor = Color(0xFFADADB1)
private const val FINELINER_HANDLE_TOP = 38f
private const val FINELINER_BAND_TOP = 60f

internal fun DrawScope.drawInstrumentFineliner(ink: Color) {
    handle(FINELINER_HANDLE_TOP)
    drawRoundRect(barrel, finelinerCollar.topLeft, finelinerCollar.size, finelinerCollar.corner)
    drawRect(steel, finelinerSleeve.topLeft, finelinerSleeve.size)
    drawRect(finelinerNibColor, finelinerNib.topLeft, finelinerNib.size)
    drawRect(ink, finelinerTip.topLeft, finelinerTip.size)
    band(FINELINER_BAND_TOP, ink)
}

private val markerCollar = tip(5f, 46f, 8f, 32f, 10f, 27f, 10f, 17f, 20f, 17f, 20f, 28f, 23f, 36f, 25f, 46f)
private val markerNib = tip(10f, 17f, 10f, 10f, 19f, 4f, 20f, 5f, 20f, 17f)
private val markerHighlights =
    List(3) { index ->
        val x = 10f + index * 4
        InstrumentLine(Offset(x, 77f), Offset(x, 90f), 0.7f)
    }
private val markerHighlightColor = Color.White.copy(alpha = 0.13f)
private const val MARKER_HANDLE_TOP = 46f
private const val MARKER_BAND_TOP = 53f
private const val MARKER_BAND_HEIGHT = 8f

internal fun DrawScope.drawInstrumentMarker(ink: Color) {
    handle(MARKER_HANDLE_TOP)
    drawPath(markerCollar, barrel)
    drawPath(markerNib, ink)
    band(MARKER_BAND_TOP, ink, height = MARKER_BAND_HEIGHT)
    markerHighlights.forEach { drawLine(markerHighlightColor, it.start, it.end, it.strokeWidth) }
}

private val eraserRubber = Brush.horizontalGradient(listOf(Color(0xFFBD696E), Color(0xFFF1A5A5), Color(0xFFD38489)), 5f, 25f)
private val eraserHead = InstrumentRect(Offset(5f, 5f), Size(20f, 34f), CornerRadius(4f))
private val eraserBandColor = Color(0xFF353537)
private const val ERASER_HANDLE_TOP = 25f

internal fun DrawScope.drawInstrumentEraser() {
    drawRoundRect(eraserRubber, eraserHead.topLeft, eraserHead.size, eraserHead.corner)
    handle(ERASER_HANDLE_TOP)
    band(ERASER_HANDLE_TOP, eraserBandColor, height = 1f)
}

private val selectorCone = tip(5f, 44f, 14f, 5f, 16f, 5f, 25f, 44f)
private val selectorStripes =
    List(8) { index ->
        InstrumentLine(Offset(3f, 12f + index * 7), Offset(28f, -12f + index * 7), 2.3f)
    }
private val selectorStripeColor = Color(0xFF58585B)
private const val SELECTOR_HANDLE_TOP = 44f

internal fun DrawScope.drawInstrumentSelector() {
    handle(SELECTOR_HANDLE_TOP)
    drawPath(selectorCone, barrel)
    withTransform({ clipPath(selectorCone) }) {
        selectorStripes.forEach { drawLine(selectorStripeColor, it.start, it.end, it.strokeWidth) }
    }
}

private val rulerAcrylic = Brush.horizontalGradient(listOf(Color(0xFF393B3A), Color(0xFF555954), Color(0xFF303331)), 4f, 26f)
private val rulerBody = InstrumentRect(Offset(4f, 5f), Size(22f, 111f), CornerRadius(2f))
private val rulerTickColor = Color(0xFFC1C5BC)
private val rulerTicks =
    List(18) { index ->
        val y = 10f + index * 5.5f
        val tickWidth =
            when {
                index % 5 == 0 -> 9f
                index % 2 == 0 -> 6f
                else -> 4f
            }
        InstrumentLine(Offset(4.5f, y), Offset(4.5f + tickWidth, y), 0.7f)
    }

internal fun DrawScope.drawInstrumentRuler() {
    drawRoundRect(rulerAcrylic, rulerBody.topLeft, rulerBody.size, rulerBody.corner)
    rulerTicks.forEach { drawLine(rulerTickColor, it.start, it.end, it.strokeWidth) }
}

private val fountainGold = Brush.horizontalGradient(listOf(Color(0xFF9C8B68), Color(0xFFEFE2B8), Color(0xFF8E8065)), 6f, 24f)
private val fountainNib = tip(15f, 2f, 23f, 20f, 20f, 33f, 10f, 33f, 7f, 20f)
private val fountainSlit = InstrumentLine(Offset(15f, 3f), Offset(15f, 21f), 0.9f)
private val fountainSlitColor = Color(0xFF4A463B)
private val fountainVentColor = Color(0xFF504C41)
private val fountainCollar = InstrumentRect(Offset(9f, 33f), Size(12f, 6f))
private const val FOUNTAIN_VENT_RADIUS = 1.4f
private const val FOUNTAIN_HANDLE_TOP = 38f
private const val FOUNTAIN_HANDLE_RADIUS = 9f
private const val FOUNTAIN_BAND_TOP = 43f
private const val FOUNTAIN_BAND_HEIGHT = 2f

internal fun DrawScope.drawInstrumentFountain(ink: Color) {
    handle(FOUNTAIN_HANDLE_TOP, FOUNTAIN_HANDLE_RADIUS)
    drawPath(fountainNib, fountainGold)
    drawLine(fountainSlitColor, fountainSlit.start, fountainSlit.end, fountainSlit.strokeWidth)
    drawCircle(fountainVentColor, FOUNTAIN_VENT_RADIUS, fountainSlit.end)
    drawRect(barrel, fountainCollar.topLeft, fountainCollar.size)
    band(FOUNTAIN_BAND_TOP, ink, FOUNTAIN_HANDLE_RADIUS, FOUNTAIN_BAND_HEIGHT)
}

private val brushFerrule = InstrumentRect(Offset(8f, 26f), Size(14f, 22f), CornerRadius(2f))
private val brushBristles =
    Path().apply {
        moveTo(8f, 29f)
        cubicTo(3.5f, 17f, 13f, 9f, 18f, 1f)
        cubicTo(17f, 11f, 26f, 17f, 21f, 29f)
        close()
    }
private val brushBristleGradient =
    Brush.horizontalGradient(
        listOf(Color(0xFF66503F), Color(0xFFAC8B6B), Color(0xFF6A503E)),
        6f,
        23f,
    )
private val brushPaint = InstrumentRect(Offset(6f, 0f), Size(19f, 8f))
private val brushStrands =
    List(3) { index ->
        InstrumentLine(Offset(12f + index * 3f, 28f), Offset(14f + index * 2f, 12f), 0.7f)
    }
private val brushStrandColor = Color(0x88634F3D)
private const val BRUSH_HANDLE_TOP = 45f
private const val BRUSH_HANDLE_RADIUS = 7f
private const val BRUSH_PAINT_ALPHA = 0.85f

internal fun DrawScope.drawInstrumentBrush(ink: Color) {
    handle(BRUSH_HANDLE_TOP, BRUSH_HANDLE_RADIUS)
    drawRoundRect(steel, brushFerrule.topLeft, brushFerrule.size, brushFerrule.corner)
    drawPath(brushBristles, brushBristleGradient)
    withTransform({ clipPath(brushBristles) }) {
        drawRect(ink.copy(alpha = BRUSH_PAINT_ALPHA), brushPaint.topLeft, brushPaint.size)
        brushStrands.forEach { drawLine(brushStrandColor, it.start, it.end, it.strokeWidth) }
    }
}
