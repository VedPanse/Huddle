package com.kotlinfoundation.koko.presentation.components.drawing

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.disabled
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.kotlinfoundation.koko.domain.model.drawing.DrawingPoint
import com.kotlinfoundation.koko.domain.model.drawing.DrawingStroke

/**
 * Renders a transparent shared 4:3 viewport over the screen's continuous Orbital atmosphere.
 * Pointer handling emits intent only; stroke identity, ownership, and transport live elsewhere.
 * The viewport keeps marks and stroke widths identical across portrait and landscape devices.
 */
@Composable
fun SharedDrawingCanvas(
    strokes: List<DrawingStroke>,
    pendingPreviews: List<DrawingStroke>,
    draftStroke: DrawingStroke?,
    enabled: Boolean,
    description: String,
    onStrokeStarted: (DrawingPoint) -> Unit,
    onStrokeMoved: (DrawingPoint) -> Unit,
    onStrokeEnded: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val start = rememberUpdatedState(onStrokeStarted)
    val move = rememberUpdatedState(onStrokeMoved)
    val end = rememberUpdatedState(onStrokeEnded)
    val localStrokes = pendingPreviews + listOfNotNull(draftStroke)
    val localIds = localStrokes.map { it.id }.toSet()
    BoxWithConstraints(
        modifier.testTag("huddle_canvas_surface"),
        contentAlignment = Alignment.Center,
    ) {
        val boardWidth = minOf(maxWidth, maxHeight * BOARD_ASPECT_RATIO)
        Canvas(Modifier.matchParentSize()) {
            renderAlignmentGrid()
        }
        Canvas(
            Modifier
                .size(boardWidth, boardWidth / BOARD_ASPECT_RATIO)
                .clipToBounds()
                .testTag("huddle_canvas")
                .semantics {
                    contentDescription = description
                    if (!enabled) disabled()
                }
                // A resize can move the viewport even when its 4:3 dimensions stay unchanged.
                .pointerInput(enabled, maxWidth, maxHeight) {
                    if (!enabled) return@pointerInput
                    awaitEachGesture {
                        val first = awaitFirstDown(requireUnconsumed = false)

                        fun normalized(position: Offset) =
                            DrawingPoint(
                                x = (position.x / size.width).coerceIn(0f, 1f),
                                y = (position.y / size.height).coerceIn(0f, 1f),
                            )
                        first.consume()
                        start.value(normalized(first.position))
                        try {
                            do {
                                val event = awaitPointerEvent()
                                val change = event.changes.firstOrNull { it.id == first.id } ?: break
                                if (change.position != change.previousPosition) {
                                    move.value(normalized(change.position))
                                }
                                change.consume()
                            } while (change.pressed)
                        } finally {
                            end.value()
                        }
                    }
                },
        ) {
            renderViewportCorners()
            strokes.filterNot { it.id in localIds }.forEach { renderStroke(it) }
            localStrokes.forEach { renderStroke(it) }
        }
    }
}

/** The grid is a quiet drawing reference; it never changes normalized board coordinates. */
private fun DrawScope.renderAlignmentGrid() {
    val spacing = 14.dp.toPx()
    val radius = 0.45.dp.toPx()
    var x = spacing / 2
    while (x < size.width) {
        var y = spacing / 2
        while (y < size.height) {
            drawCircle(CANVAS_GRID, radius, Offset(x = x, y = y))
            y += spacing
        }
        x += spacing
    }
}

/** Short registration marks reveal the shared extent without framing it as a separate card. */
private fun DrawScope.renderViewportCorners() {
    val length = 10.dp.toPx()
    val width = 1.dp.toPx()
    listOf(
        Offset.Zero to Offset(x = 1f, y = 1f),
        Offset(x = size.width, y = 0f) to Offset(x = -1f, y = 1f),
        Offset(x = 0f, y = size.height) to Offset(x = 1f, y = -1f),
        Offset(x = size.width, y = size.height) to Offset(x = -1f, y = -1f),
    ).forEach { (corner, direction) ->
        drawLine(CANVAS_EXTENT, corner, corner + Offset(x = direction.x * length, y = 0f), width)
        drawLine(CANVAS_EXTENT, corner, corner + Offset(x = 0f, y = direction.y * length), width)
    }
}

private fun DrawScope.renderStroke(stroke: DrawingStroke) {
    if (stroke.points.isEmpty()) return
    val color = Color(stroke.colorArgb)
    val width = stroke.width * size.width
    val first = stroke.points.first()
    if (stroke.points.size == 1) {
        drawCircle(color, radius = width / 2, center = Offset(x = first.x * size.width, y = first.y * size.height))
    } else {
        val path =
            Path().apply {
                moveTo(first.x * size.width, first.y * size.height)
                stroke.points.drop(1).forEach { point -> lineTo(point.x * size.width, point.y * size.height) }
            }
        drawPath(path, color, style = Stroke(width = width, cap = StrokeCap.Round, join = StrokeJoin.Round))
    }
}

private const val BOARD_ASPECT_RATIO = 4f / 3f
private val CANVAS_GRID = Color(0xFFB2D3C7).copy(alpha = 0.08f)
private val CANVAS_EXTENT = Color(0xFFB2D3C7).copy(alpha = 0.24f)
