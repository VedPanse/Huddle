package com.kotlinfoundation.koko.presentation.components.canvas

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.vector.PathParser
import androidx.compose.ui.unit.dp

internal enum class CanvasChromeIcon {
    GAMEPAD,
    ATTACH,
    RECTANGLE,
    ELLIPSE,
    LINE,
    ARROW,
    SEND,
    FRAME,
    VOTE,
    DICE,
    CONNECT_FOUR,
    STICKER,
    CHECK,
    DUPLICATE,
    RESIZE,
    ROTATE,
    LAYERS,
    DELETE,
    SAVE,
    REPLAY,
    LEAVE,
    RENAME,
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
    modifier: Modifier = Modifier.size(CHROME_GLYPH_SIZE.dp),
) {
    Canvas(modifier) {
        withTransform({ scale(size.width / CHROME_VIEWPORT, size.height / CHROME_VIEWPORT, pivot = Offset.Zero) }) {
            drawChromeGlyph(icon, tint)
        }
    }
}

private fun DrawScope.drawChromeGlyph(
    icon: CanvasChromeIcon,
    tint: Color,
) {
    drawChromePrimitives(icon, tint)
    chromePaths[icon]?.let { drawPath(it, tint, style = chromeStroke) }
}

private fun DrawScope.drawChromePrimitives(
    icon: CanvasChromeIcon,
    tint: Color,
) {
    when (icon) {
        CanvasChromeIcon.DRAW -> {
            drawCircle(tint, DRAW_RING_RADIUS, chromeCenter, style = chromeStroke)
        }

        CanvasChromeIcon.SHAPES -> {
            drawRoundRect(tint, shapeSquareOrigin, shapeSquareSize, CornerRadius(FRAME_CORNER), style = chromeStroke)
            drawCircle(tint, SHAPE_CIRCLE_RADIUS, shapeCircleCenter, style = chromeStroke)
        }

        CanvasChromeIcon.TEXT, CanvasChromeIcon.PHOTO, CanvasChromeIcon.SIDEBAR -> {
            val corner = if (icon == CanvasChromeIcon.SIDEBAR) SIDEBAR_CORNER else FRAME_CORNER
            drawRoundRect(tint, frameOrigin, frameSize, CornerRadius(corner), style = chromeStroke)
            if (icon == CanvasChromeIcon.PHOTO) drawCircle(tint, PHOTO_SUN_RADIUS, photoSunCenter, style = chromeStroke)
        }

        CanvasChromeIcon.PEOPLE -> {
            drawCircle(tint, PRIMARY_HEAD_RADIUS, primaryHeadCenter, style = chromeStroke)
            drawCircle(tint, SECONDARY_HEAD_RADIUS, secondaryHeadCenter, style = chromeStroke)
        }

        CanvasChromeIcon.MORE -> {
            for (x in moreDotPositions) drawCircle(tint, MORE_DOT_RADIUS, Offset(x = x, y = CHROME_CENTER))
        }

        else -> {
            return
        }
    }
}

/** Original vectors in the glyph's optical coordinate space; parsing preserves each path command. */
private val chromePaths =
    mapOf(
        CanvasChromeIcon.GAMEPAD to
            "M7 6 Q3 6 2 15 Q1 21 5 18 L8 15 L16 15 L19 18 Q23 21 22 15 Q21 6 17 6 Z M5 10.5 H10 M7.5 8 V13 M16 11 H16.8 M18 9 H18.8",
        CanvasChromeIcon.ATTACH to "M7 14 L14.5 6.5 C17 4 21 8 18.5 10.5 L10 19 C5 24 0 18 4.5 13.5 L14 4 C18.5 -0.5 25 6 20.5 10.5 L11 20",
        CanvasChromeIcon.RECTANGLE to "M4 5.5 H20 V18.5 H4 Z",
        CanvasChromeIcon.ELLIPSE to
            "M20.5 12 C20.5 16 16.7 18.5 12 18.5 C7.3 18.5 3.5 16 3.5 12 C3.5 8 7.3 5.5 12 5.5 C16.7 5.5 20.5 8 20.5 12 Z",
        CanvasChromeIcon.LINE to "M4 20 L20 4",
        CanvasChromeIcon.SEND to "M4 4 L21 12 L4 20 L7 12 Z M7 12 H20",
        CanvasChromeIcon.ARROW to "M4 20 L20 4 M10 4 H20 V14",
        CanvasChromeIcon.FRAME to "M8 2 V22 M16 2 V22 M2 8 H22 M2 16 H22",
        CanvasChromeIcon.VOTE to "M4 19 V13 M10 19 V5 M16 19 V9 M3 21 H21",
        CanvasChromeIcon.DICE to "M4 4 H20 V20 H4 Z M8 8 H8.5 M12 12 H12.5 M16 16 H16.5",
        CanvasChromeIcon.CONNECT_FOUR to "M4 5 H20 V19 H4 Z M8 9 H9 M15 9 H16 M8 15 H9 M15 15 H16",
        CanvasChromeIcon.STICKER to "M4 5 Q4 3 7 3 H17 Q20 3 20 6 V13 L13 20 H7 Q4 20 4 17 Z M13 20 V15 Q13 13 15 13 H20",
        CanvasChromeIcon.CHECK to "M4 12 L10 18 L21 6",
        CanvasChromeIcon.DUPLICATE to "M8 8 H20 V20 H8 Z M5 16 H3 V3 H16 V5",
        CanvasChromeIcon.RESIZE to "M4 19 L19 4 M12 4 H19 V11 M4 12 V19 H11",
        CanvasChromeIcon.ROTATE to "M19 9 A8 8 0 1 0 20 15 M19 3 V9 H13",
        CanvasChromeIcon.LAYERS to "M2 8 L12 3 L22 8 L12 13 Z M2 12 L12 17 L22 12 M2 16 L12 21 L22 16",
        CanvasChromeIcon.DELETE to "M4 6 H20 M9 6 V3 H15 V6 M6 6 L7 21 H17 L18 6 M10 10 V17 M14 10 V17",
        CanvasChromeIcon.SAVE to "M12 3 V15 M7 10 L12 15 L17 10 M4 16 V21 H20 V16",
        CanvasChromeIcon.REPLAY to "M7 4 L20 12 L7 20 Z",
        CanvasChromeIcon.LEAVE to "M10 3 H4 V21 H10 M9 12 H21 M16 7 L21 12 L16 17",
        CanvasChromeIcon.RENAME to "M4 16 L15 5 L19 9 L8 20 L3 21 Z M14 6 L18 10",
        CanvasChromeIcon.BACK to "M14.5 5.5 L8 12 L14.5 18.5",
        CanvasChromeIcon.CHEVRON_DOWN to "M7 10 L12 15 L17 10",
        CanvasChromeIcon.DRAW to "M7.7 16.3 L9.2 10.7 L14.7 5.2 L18.8 9.3 L13.3 14.8 Z M9.2 10.7 L13.3 14.8 M7.7 16.3 L6.7 17.3",
        CanvasChromeIcon.NOTE to
            "M6 3.5 L18 3.5 Q20.5 3.5 20.5 6 L20.5 15 L15 20.5 L6 20.5 Q3.5 20.5 3.5 18 L3.5 6 " +
            "Q3.5 3.5 6 3.5 M15 20 L15 17 Q15 15 17 15 L20 15",
        CanvasChromeIcon.TEXT to "M8 9 L8 8 L16 8 L16 9 M12 8 L12 16 M10 16 L14 16",
        CanvasChromeIcon.PHOTO to "M4 17 L9.5 12 L13 15 L16 11 L20 16",
        CanvasChromeIcon.ADD to "M5 12 L19 12 M12 5 L12 19",
        CanvasChromeIcon.PLUS to "M5 12 L19 12 M12 5 L12 19",
        CanvasChromeIcon.UNDO to "M8 5 L3.5 9.5 L8 14 M4 9.5 L14 9.5 C22 9.5 22 20 14 20",
        CanvasChromeIcon.REDO to "M16 5 L20.5 9.5 L16 14 M20 9.5 L10 9.5 C2 9.5 2 20 10 20",
        CanvasChromeIcon.SELECT to "M5 3.5 L19 13 L13 14 L10 20.5 Z",
        CanvasChromeIcon.HAND to
            "M7 12 L7 5.7 C7 3.5 10 3.5 10 5.7 L10 11 M10 9 L10 4.5 C10 2.2 13 2.2 13 4.5 L13 11 M13 7 " +
            "C13 4.5 16 4.5 16 7 L16 12 M16 9 C16 6.8 19 6.8 19 9 L19 15 C19 23 10 23 7 18 L3 12.5 " +
            "C1.5 10.5 3.5 9 5 10.5 L7 13",
        CanvasChromeIcon.PEOPLE to "M2.5 20 L2.5 18 C2.5 11 15.5 11 15.5 18 L15.5 20 M17 13.5 C22 13.5 21.5 17 21.5 19",
        CanvasChromeIcon.SHARE to "M7 9 L4.5 9 L4.5 20.5 L19.5 20.5 L19.5 9 L17 9 M12 14 L12 2.5 M7.5 7 L12 2.5 L16.5 7",
        CanvasChromeIcon.MINUS to "M5 12 L19 12",
        CanvasChromeIcon.FIT to "M8 4 L4 4 L4 8 M16 4 L20 4 L20 8 M4 16 L4 20 L8 20 M20 16 L20 20 L16 20",
        CanvasChromeIcon.CLOSE to "M6 6 L18 18 M18 6 L6 18",
        CanvasChromeIcon.SIDEBAR to "M8.5 4 L8.5 20",
        CanvasChromeIcon.HISTORY to
            "M4.2 9 C5.7 5 9.4 3.1 13.4 4 C17.8 4.8 20.6 8.4 20 12.8 C19.4 17.5 15.5 20.8 10.8 20 " +
            "C7.4 19.4 5 17.1 4.2 14 M3.5 5.5 L3.5 10 L8 10 M12 8 L12 12 L15 14",
    ).mapValues { (_, data) -> PathParser().parsePathString(data).toPath() }

private val chromeStroke = Stroke(width = CHROME_STROKE_WIDTH, cap = StrokeCap.Round, join = StrokeJoin.Round)
private val chromeCenter = Offset(x = CHROME_CENTER, y = CHROME_CENTER)
private val shapeSquareOrigin = Offset(x = FRAME_LEFT, y = SHAPE_SQUARE_TOP)
private val shapeSquareSize = Size(width = SHAPE_SQUARE_SIDE, height = SHAPE_SQUARE_SIDE)
private val shapeCircleCenter = Offset(x = SHAPE_CIRCLE_CENTER, y = SHAPE_CIRCLE_CENTER)
private val frameOrigin = Offset(x = FRAME_LEFT, y = FRAME_TOP)
private val frameSize = Size(width = FRAME_WIDTH, height = FRAME_HEIGHT)
private val photoSunCenter = Offset(x = PHOTO_SUN_X, y = PHOTO_SUN_Y)
private val primaryHeadCenter = Offset(x = PRIMARY_HEAD_X, y = PRIMARY_HEAD_Y)
private val secondaryHeadCenter = Offset(x = SECONDARY_HEAD_X, y = SECONDARY_HEAD_Y)
private val moreDotPositions = listOf(MORE_LEFT_DOT, CHROME_CENTER, MORE_RIGHT_DOT)

private const val CHROME_GLYPH_SIZE = 22
private const val CHROME_VIEWPORT = 24f
private const val CHROME_CENTER = 12f
private const val CHROME_STROKE_WIDTH = 1.55f
private const val DRAW_RING_RADIUS = 9.4f
private const val FRAME_LEFT = 3f
private const val FRAME_TOP = 4f
private const val FRAME_WIDTH = 18f
private const val FRAME_HEIGHT = 16f
private const val FRAME_CORNER = 2f
private const val SIDEBAR_CORNER = 2.5f
private const val SHAPE_SQUARE_TOP = 3.5f
private const val SHAPE_SQUARE_SIDE = 12f
private const val SHAPE_CIRCLE_RADIUS = 5.3f
private const val SHAPE_CIRCLE_CENTER = 15.5f
private const val PHOTO_SUN_RADIUS = 1.4f
private const val PHOTO_SUN_X = 8f
private const val PHOTO_SUN_Y = 9f
private const val PRIMARY_HEAD_RADIUS = 2.8f
private const val PRIMARY_HEAD_X = 9f
private const val PRIMARY_HEAD_Y = 7f
private const val SECONDARY_HEAD_RADIUS = 2.3f
private const val SECONDARY_HEAD_X = 17f
private const val SECONDARY_HEAD_Y = 8.5f
private const val MORE_DOT_RADIUS = 1.4f
private const val MORE_LEFT_DOT = 5f
private const val MORE_RIGHT_DOT = 19f
