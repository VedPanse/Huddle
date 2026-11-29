package com.kotlinfoundation.koko.presentation.components.canvas

import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope

/** Original instrument illustrations use a shared 100 × 44 optical coordinate space. */
internal fun DrawScope.drawPalettePen(ink: Color) {
    drawRoundRect(
        Color.Black.copy(alpha = PEN_SHADOW_ALPHA),
        Offset(x = PEN_SHADOW_LEFT, y = PEN_SHADOW_TOP),
        Size(width = PEN_BODY_LENGTH, height = PEN_SHADOW_HEIGHT),
        CornerRadius(PEN_SHADOW_CORNER),
    )
    drawRoundRect(
        Brush.verticalGradient(
            listOf(Color(PEN_BODY_DARK_ARGB), Color(PEN_BODY_LIGHT_ARGB), Color(PEN_BODY_MID_ARGB), Color(PEN_BODY_SHADE_ARGB)),
            PEN_BODY_TOP,
            PEN_BODY_BOTTOM,
        ),
        Offset(x = PEN_BODY_LEFT, y = PEN_BODY_TOP),
        Size(width = PEN_BODY_LENGTH, height = PEN_BODY_HEIGHT),
        CornerRadius(PEN_BODY_CORNER),
    )
    val nib =
        Path().apply {
            moveTo(PEN_NIB_TIP_LEFT, PEN_NIB_CENTER_Y)
            lineTo(PEN_NIB_SHOULDER_X, PEN_NIB_SHOULDER_TOP)
            lineTo(PEN_NIB_END_X, PEN_NIB_INNER_TOP)
            lineTo(PEN_NIB_END_X, PEN_NIB_INNER_BOTTOM)
            lineTo(PEN_NIB_SHOULDER_X, PEN_NIB_SHOULDER_BOTTOM)
            close()
        }
    drawPath(
        nib,
        Brush.verticalGradient(
            listOf(Color(PEN_NIB_LIGHT_ARGB), Color(PEN_NIB_MID_ARGB), Color(PEN_NIB_SHADE_ARGB)),
            PEN_BODY_TOP,
            PEN_BODY_BOTTOM,
        ),
    )
    drawLine(
        ink,
        Offset(x = PEN_INK_TIP_LEFT, y = PEN_NIB_CENTER_Y),
        Offset(x = PEN_INK_TIP_RIGHT, y = PEN_NIB_CENTER_Y),
        PEN_INK_TIP_WIDTH,
        StrokeCap.Round,
    )
    drawRect(
        Brush.verticalGradient(
            listOf(
                ink.copy(alpha = PEN_INK_BAND_LIGHT_ALPHA),
                ink.copy(alpha = PEN_HIGHLIGHT_ALPHA),
                ink.copy(alpha = PEN_INK_BAND_SHADE_ALPHA),
            ),
            PEN_BODY_TOP,
            PEN_BODY_BOTTOM,
        ),
        Offset(x = PEN_INK_BAND_LEFT, y = PEN_BODY_TOP),
        Size(width = PEN_INK_BAND_WIDTH, height = PEN_BODY_HEIGHT),
    )
    drawPenHighlights()
}

internal fun DrawScope.drawPaletteHighlighter(ink: Color) {
    drawRoundRect(
        Color.Black.copy(alpha = HIGHLIGHTER_SHADOW_ALPHA),
        Offset(x = HIGHLIGHTER_COLLAR_LEFT, y = HIGHLIGHTER_SHADOW_TOP),
        Size(width = HIGHLIGHTER_SHADOW_LENGTH, height = HIGHLIGHTER_SHADOW_HEIGHT),
        CornerRadius(HIGHLIGHTER_BODY_CORNER),
    )
    val nib =
        Path().apply {
            moveTo(HIGHLIGHTER_NIB_TIP_X, HIGHLIGHTER_NIB_TIP_Y)
            lineTo(HIGHLIGHTER_NIB_SHOULDER_X, HIGHLIGHTER_NIB_TOP)
            lineTo(HIGHLIGHTER_NIB_END_X, HIGHLIGHTER_NIB_TOP)
            lineTo(HIGHLIGHTER_NIB_END_X, HIGHLIGHTER_NIB_BOTTOM)
            close()
        }
    drawPath(
        nib,
        Brush.verticalGradient(listOf(ink, ink.copy(alpha = HIGHLIGHTER_NIB_SHADE_ALPHA)), HIGHLIGHTER_NIB_TOP, HIGHLIGHTER_NIB_BOTTOM),
    )
    drawRoundRect(
        Brush.verticalGradient(
            listOf(Color(HIGHLIGHTER_COLLAR_MID_ARGB), Color(HIGHLIGHTER_COLLAR_LIGHT_ARGB), Color(HIGHLIGHTER_COLLAR_SHADE_ARGB)),
            HIGHLIGHTER_COLLAR_TOP,
            HIGHLIGHTER_COLLAR_BOTTOM,
        ),
        Offset(x = HIGHLIGHTER_COLLAR_LEFT, y = HIGHLIGHTER_COLLAR_TOP),
        Size(width = HIGHLIGHTER_COLLAR_SIDE, height = HIGHLIGHTER_COLLAR_SIDE),
        CornerRadius(1f),
    )
    drawRoundRect(
        Brush.verticalGradient(
            listOf(
                ink.copy(alpha = HIGHLIGHTER_NIB_SHADE_ALPHA),
                Color(HIGHLIGHTER_BODY_LIGHT_ARGB),
                ink.copy(alpha = HIGHLIGHTER_BODY_MID_ALPHA),
                ink.copy(alpha = HIGHLIGHTER_BODY_SHADE_ALPHA),
            ),
            HIGHLIGHTER_BODY_TOP,
            HIGHLIGHTER_BODY_BOTTOM,
        ),
        Offset(x = HIGHLIGHTER_BODY_LEFT, y = HIGHLIGHTER_BODY_TOP),
        Size(width = HIGHLIGHTER_BODY_LENGTH, height = HIGHLIGHTER_BODY_HEIGHT),
        CornerRadius(HIGHLIGHTER_BODY_CORNER),
    )
    drawHighlighterHighlights()
}

internal fun DrawScope.drawPaletteEraser() {
    drawRoundRect(
        Color.Black.copy(alpha = ERASER_SHADOW_ALPHA),
        Offset(x = ERASER_SHADOW_LEFT, y = ERASER_SHADOW_TOP),
        Size(width = ERASER_SHADOW_LENGTH, height = ERASER_SHADOW_HEIGHT),
        CornerRadius(ERASER_SHADOW_CORNER),
    )
    drawRoundRect(
        Brush.verticalGradient(
            listOf(Color(ERASER_RUBBER_LIGHT_ARGB), Color(ERASER_RUBBER_MID_ARGB), Color(ERASER_RUBBER_SHADE_ARGB)),
            ERASER_BODY_TOP,
            ERASER_BODY_BOTTOM,
        ),
        Offset(x = ERASER_RUBBER_LEFT, y = ERASER_BODY_TOP),
        Size(width = ERASER_RUBBER_LENGTH, height = ERASER_BODY_HEIGHT),
        CornerRadius(ERASER_RUBBER_CORNER),
    )
    drawRoundRect(
        Brush.verticalGradient(
            listOf(
                Color(ERASER_HOLDER_MID_ARGB),
                Color(ERASER_HOLDER_LIGHT_ARGB),
                Color(ERASER_HOLDER_TINT_ARGB),
                Color(ERASER_HOLDER_SHADE_ARGB),
            ),
            ERASER_BODY_TOP,
            ERASER_BODY_BOTTOM,
        ),
        Offset(x = ERASER_HOLDER_LEFT, y = ERASER_BODY_TOP),
        Size(width = ERASER_HOLDER_LENGTH, height = ERASER_BODY_HEIGHT),
        CornerRadius(ERASER_HOLDER_CORNER),
    )
    drawLine(
        Color.White.copy(alpha = ERASER_RUBBER_HIGHLIGHT_ALPHA),
        Offset(x = ERASER_RUBBER_HIGHLIGHT_LEFT, y = ERASER_HIGHLIGHT_Y),
        Offset(x = ERASER_RUBBER_HIGHLIGHT_RIGHT, y = ERASER_HIGHLIGHT_Y),
        ERASER_HIGHLIGHT_WIDTH,
    )
    drawLine(
        Color.White.copy(alpha = ERASER_HOLDER_HIGHLIGHT_ALPHA),
        Offset(x = ERASER_HOLDER_SEAM_X, y = ERASER_HIGHLIGHT_Y),
        Offset(x = ERASER_HOLDER_HIGHLIGHT_RIGHT, y = ERASER_HIGHLIGHT_Y),
        ERASER_HIGHLIGHT_WIDTH,
    )
    drawLine(
        Color(ERASER_HOLDER_SEAM_ARGB),
        Offset(x = ERASER_HOLDER_SEAM_X, y = ERASER_HOLDER_SEAM_TOP),
        Offset(x = ERASER_HOLDER_SEAM_X, y = ERASER_SEAM_BOTTOM),
        ERASER_HIGHLIGHT_WIDTH,
    )
    drawLine(
        Color.White.copy(alpha = ERASER_SEAM_HIGHLIGHT_ALPHA),
        Offset(x = ERASER_HOLDER_SEAM_HIGHLIGHT_X, y = ERASER_HOLDER_SEAM_TOP),
        Offset(x = ERASER_HOLDER_SEAM_HIGHLIGHT_X, y = ERASER_SEAM_BOTTOM),
        ERASER_SEAM_HIGHLIGHT_WIDTH,
    )
}

private fun DrawScope.drawPenHighlights() {
    drawLine(
        Color.White.copy(alpha = PEN_HIGHLIGHT_ALPHA),
        Offset(x = PEN_BODY_JOIN_X, y = PEN_HIGHLIGHT_Y),
        Offset(x = PEN_HIGHLIGHT_END_X, y = PEN_HIGHLIGHT_Y),
        PEN_HIGHLIGHT_WIDTH,
    )
    drawLine(
        Color(PEN_BODY_SEAM_ARGB),
        Offset(x = PEN_BODY_JOIN_X, y = PEN_NIB_INNER_TOP),
        Offset(x = PEN_BODY_JOIN_X, y = PEN_NIB_INNER_BOTTOM),
        PEN_SEAM_WIDTH,
    )
    drawLine(
        Color(PEN_BODY_SEAM_ARGB),
        Offset(x = PEN_BAND_END_X, y = PEN_NIB_INNER_TOP),
        Offset(x = PEN_BAND_END_X, y = PEN_NIB_INNER_BOTTOM),
        PEN_SEAM_WIDTH,
    )
}

private fun DrawScope.drawHighlighterHighlights() {
    drawLine(
        Color.White.copy(alpha = HIGHLIGHTER_HIGHLIGHT_ALPHA),
        Offset(x = HIGHLIGHTER_HIGHLIGHT_LEFT, y = HIGHLIGHTER_HIGHLIGHT_Y),
        Offset(x = HIGHLIGHTER_HIGHLIGHT_RIGHT, y = HIGHLIGHTER_HIGHLIGHT_Y),
        1f,
    )
    drawLine(
        Color.Black.copy(alpha = HIGHLIGHTER_SEAM_ALPHA),
        Offset(x = HIGHLIGHTER_SEAM_X, y = HIGHLIGHTER_COLLAR_TOP),
        Offset(x = HIGHLIGHTER_SEAM_X, y = HIGHLIGHTER_COLLAR_BOTTOM),
        1f,
    )
    repeat(HIGHLIGHTER_GRIP_LINE_COUNT) { index ->
        val x = HIGHLIGHTER_GRIP_START_X + index * HIGHLIGHTER_GRIP_SPACING
        drawLine(
            Color.Black.copy(alpha = HIGHLIGHTER_GRIP_ALPHA),
            Offset(x = x, y = HIGHLIGHTER_GRIP_TOP),
            Offset(x = x, y = HIGHLIGHTER_NIB_BOTTOM),
            HIGHLIGHTER_GRIP_WIDTH,
        )
    }
}

/** Exact measurements and optical colors for the original instrument illustrations. */
private const val PEN_BODY_DARK_ARGB = 0xFF7B828B
private const val PEN_BODY_LIGHT_ARGB = 0xFFF1F3F7
private const val PEN_BODY_MID_ARGB = 0xFFBFC5CD
private const val PEN_BODY_SHADE_ARGB = 0xFF606773
private const val PEN_NIB_LIGHT_ARGB = 0xFFEDF0F3
private const val PEN_NIB_MID_ARGB = 0xFF969CA6
private const val PEN_NIB_SHADE_ARGB = 0xFF515964
private const val PEN_BODY_SEAM_ARGB = 0xFF454B53
private const val PEN_SHADOW_ALPHA = 0.26f
private const val PEN_NIB_SHOULDER_TOP = 17.5f
private const val PEN_NIB_SHOULDER_BOTTOM = 28.5f
private const val PEN_INK_BAND_LIGHT_ALPHA = 0.95f
private const val PEN_HIGHLIGHT_ALPHA = 0.65f
private const val PEN_INK_BAND_SHADE_ALPHA = 0.40f
private const val PEN_HIGHLIGHT_Y = 18.5f
private const val PEN_HIGHLIGHT_WIDTH = 0.8f
private const val PEN_SEAM_WIDTH = 0.7f
private const val PEN_SHADOW_LEFT = 25f
private const val PEN_SHADOW_TOP = 26f
private const val PEN_BODY_LENGTH = 68f
private const val PEN_BODY_TOP = 17f
private const val PEN_BODY_BOTTOM = 29f
private const val PEN_BODY_LEFT = 29f
private const val PEN_BODY_HEIGHT = 12f
private const val PEN_NIB_TIP_LEFT = 11f
private const val PEN_NIB_CENTER_Y = 23f
private const val PEN_NIB_SHOULDER_X = 27f
private const val PEN_NIB_END_X = 31f
private const val PEN_NIB_INNER_TOP = 18f
private const val PEN_NIB_INNER_BOTTOM = 28f
private const val PEN_INK_TIP_LEFT = 10f
private const val PEN_INK_TIP_RIGHT = 15f
private const val PEN_INK_BAND_LEFT = 43f
private const val PEN_INK_BAND_WIDTH = 13f
private const val PEN_BODY_JOIN_X = 32f
private const val PEN_HIGHLIGHT_END_X = 93f
private const val PEN_BAND_END_X = 58f
private const val PEN_SHADOW_HEIGHT = 8f
private const val PEN_SHADOW_CORNER = 4f
private const val PEN_BODY_CORNER = 3f
private const val PEN_INK_TIP_WIDTH = 2f
private const val HIGHLIGHTER_COLLAR_MID_ARGB = 0xFFB2B7BD
private const val HIGHLIGHTER_COLLAR_LIGHT_ARGB = 0xFFF3F4F5
private const val HIGHLIGHTER_COLLAR_SHADE_ARGB = 0xFF818792
private const val HIGHLIGHTER_BODY_LIGHT_ARGB = 0xFFE8EBE8
private const val HIGHLIGHTER_SHADOW_ALPHA = 0.26f
private const val HIGHLIGHTER_NIB_SHADE_ALPHA = 0.60f
private const val HIGHLIGHTER_BODY_MID_ALPHA = 0.80f
private const val HIGHLIGHTER_BODY_SHADE_ALPHA = 0.40f
private const val HIGHLIGHTER_HIGHLIGHT_ALPHA = 0.70f
private const val HIGHLIGHTER_SEAM_ALPHA = 0.32f
private const val HIGHLIGHTER_GRIP_ALPHA = 0.12f
private const val HIGHLIGHTER_GRIP_WIDTH = 0.7f
private const val HIGHLIGHTER_COLLAR_LEFT = 26f
private const val HIGHLIGHTER_SHADOW_TOP = 29f
private const val HIGHLIGHTER_SHADOW_LENGTH = 68f
private const val HIGHLIGHTER_NIB_TIP_X = 12f
private const val HIGHLIGHTER_NIB_TIP_Y = 27f
private const val HIGHLIGHTER_NIB_SHOULDER_X = 17f
private const val HIGHLIGHTER_NIB_TOP = 18f
private const val HIGHLIGHTER_NIB_END_X = 31f
private const val HIGHLIGHTER_NIB_BOTTOM = 28f
private const val HIGHLIGHTER_COLLAR_TOP = 16f
private const val HIGHLIGHTER_COLLAR_BOTTOM = 30f
private const val HIGHLIGHTER_COLLAR_SIDE = 14f
private const val HIGHLIGHTER_BODY_TOP = 13f
private const val HIGHLIGHTER_BODY_BOTTOM = 33f
private const val HIGHLIGHTER_BODY_LEFT = 37f
private const val HIGHLIGHTER_BODY_LENGTH = 60f
private const val HIGHLIGHTER_BODY_HEIGHT = 20f
private const val HIGHLIGHTER_HIGHLIGHT_LEFT = 42f
private const val HIGHLIGHTER_HIGHLIGHT_Y = 15f
private const val HIGHLIGHTER_HIGHLIGHT_RIGHT = 93f
private const val HIGHLIGHTER_SEAM_X = 38f
private const val HIGHLIGHTER_GRIP_START_X = 44f
private const val HIGHLIGHTER_GRIP_TOP = 19f
private const val HIGHLIGHTER_SHADOW_HEIGHT = 7f
private const val HIGHLIGHTER_BODY_CORNER = 4f
private const val HIGHLIGHTER_GRIP_SPACING = 3f
private const val HIGHLIGHTER_GRIP_LINE_COUNT = 3
private const val ERASER_RUBBER_LIGHT_ARGB = 0xFFFFC4C2
private const val ERASER_RUBBER_MID_ARGB = 0xFFEB959B
private const val ERASER_RUBBER_SHADE_ARGB = 0xFFB86675
private const val ERASER_HOLDER_MID_ARGB = 0xFF9099A5
private const val ERASER_HOLDER_LIGHT_ARGB = 0xFFEBEFF4
private const val ERASER_HOLDER_TINT_ARGB = 0xFFADB6C3
private const val ERASER_HOLDER_SHADE_ARGB = 0xFF626C7B
private const val ERASER_HOLDER_SEAM_ARGB = 0xFF4B5564
private const val ERASER_SHADOW_ALPHA = 0.26f
private const val ERASER_RUBBER_HIGHLIGHT_ALPHA = 0.45f
private const val ERASER_HOLDER_HIGHLIGHT_ALPHA = 0.70f
private const val ERASER_SEAM_HIGHLIGHT_ALPHA = 0.60f
private const val ERASER_HIGHLIGHT_WIDTH = 0.8f
private const val ERASER_SEAM_HIGHLIGHT_WIDTH = 0.7f
private const val ERASER_SHADOW_LEFT = 20f
private const val ERASER_SHADOW_TOP = 28f
private const val ERASER_SHADOW_LENGTH = 76f
private const val ERASER_BODY_TOP = 14f
private const val ERASER_BODY_BOTTOM = 32f
private const val ERASER_RUBBER_LEFT = 15f
private const val ERASER_HOLDER_SEAM_TOP = 15f
private const val ERASER_RUBBER_LENGTH = 29f
private const val ERASER_BODY_HEIGHT = 18f
private const val ERASER_HOLDER_LEFT = 39f
private const val ERASER_HOLDER_LENGTH = 57f
private const val ERASER_RUBBER_HIGHLIGHT_LEFT = 19f
private const val ERASER_HIGHLIGHT_Y = 16f
private const val ERASER_RUBBER_HIGHLIGHT_RIGHT = 36f
private const val ERASER_HOLDER_SEAM_X = 43f
private const val ERASER_HOLDER_HIGHLIGHT_RIGHT = 94f
private const val ERASER_SEAM_BOTTOM = 31f
private const val ERASER_HOLDER_SEAM_HIGHLIGHT_X = 46f
private const val ERASER_SHADOW_HEIGHT = 8f
private const val ERASER_SHADOW_CORNER = 4f
private const val ERASER_RUBBER_CORNER = 3f
private const val ERASER_HOLDER_CORNER = 2f
