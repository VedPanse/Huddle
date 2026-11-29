package com.kotlinfoundation.koko.drawing

import androidx.compose.foundation.layout.size
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.v2.runComposeUiTest
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.kotlinfoundation.koko.domain.model.drawing.DrawingPoint
import com.kotlinfoundation.koko.presentation.components.drawing.SharedDrawingCanvas
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** Verifies that the immersive layout never changes shared drawing geometry or accepts margin input. */
@OptIn(ExperimentalTestApi::class)
class OrbitalCanvasTest {
    @Test
    fun `portrait and landscape keep the same board aspect and normalized points`() =
        runComposeUiTest {
            val events = CanvasEvents()
            var landscape by mutableStateOf(false)
            setContent {
                SharedDrawingCanvas(
                    strokes = emptyList(),
                    pendingPreviews = emptyList(),
                    draftStroke = null,
                    enabled = true,
                    description = "Shared canvas",
                    onStrokeStarted = events.starts::add,
                    onStrokeMoved = events.moves::add,
                    onStrokeEnded = { events.ended += 1 },
                    modifier = Modifier.size(if (landscape) 800.dp else 360.dp, if (landscape) 400.dp else 600.dp),
                )
            }

            repeat(2) { orientation ->
                val board = onNodeWithTag("huddle_canvas")
                val bounds = board.fetchSemanticsNode().boundsInRoot
                assertEquals(4f / 3f, bounds.width / bounds.height, 0.01f)
                board.performTouchInput {
                    down(Offset(width * 0.25f, height * 0.25f))
                    moveTo(Offset(width * 0.75f, height * 0.75f))
                    up()
                }
                assertEquals(0.25f, events.starts[orientation].x, 0.01f)
                assertEquals(0.25f, events.starts[orientation].y, 0.01f)
                assertEquals(0.75f, events.moves.last().x, 0.01f)
                assertEquals(0.75f, events.moves.last().y, 0.01f)
                runOnIdle { landscape = true }
            }
            assertEquals(2, events.ended)
        }

    @Test
    fun `presses outside the shared viewport do not begin a stroke`() =
        runComposeUiTest {
            val events = CanvasEvents()
            showCanvas(360.dp, 600.dp, events)

            onNodeWithTag("huddle_canvas_surface").performTouchInput {
                down(Offset(width * 0.5f, 10f))
                moveTo(Offset(width * 0.5f, height * 0.5f))
                up()
            }

            assertTrue(events.starts.isEmpty())
            assertTrue(events.moves.isEmpty())
            assertEquals(0, events.ended)
        }

    @Test
    fun `a drawing gesture clamps to the shared edge when it enters a margin`() =
        runComposeUiTest {
            val events = CanvasEvents()
            showCanvas(360.dp, 600.dp, events)

            onNodeWithTag("huddle_canvas").performTouchInput {
                down(Offset(width * 0.5f, height * 0.5f))
                moveTo(Offset(width * 1.1f, -height * 0.1f))
                up()
            }

            assertEquals(DrawingPoint(0.5f, 0.5f), events.starts.single())
            assertEquals(DrawingPoint(1f, 0f), events.moves.last())
            assertEquals(1, events.ended)
        }

    @Test
    fun `a disconnected viewport remains visible but cannot emit a gesture`() =
        runComposeUiTest {
            val events = CanvasEvents()
            showCanvas(360.dp, 600.dp, events, enabled = false)

            onNodeWithTag("huddle_canvas").assertIsNotEnabled().performTouchInput {
                down(center)
                moveTo(Offset(width * 0.75f, height * 0.75f))
                up()
            }

            assertTrue(events.starts.isEmpty())
            assertTrue(events.moves.isEmpty())
            assertEquals(0, events.ended)
        }

    @Test
    fun `resizing the surface finishes an active stroke before accepting new coordinates`() =
        runComposeUiTest {
            val events = CanvasEvents()
            var surfaceHeight by mutableStateOf(350.dp)
            setContent {
                SharedDrawingCanvas(
                    strokes = emptyList(),
                    pendingPreviews = emptyList(),
                    draftStroke = null,
                    enabled = true,
                    description = "Shared canvas",
                    onStrokeStarted = events.starts::add,
                    onStrokeMoved = events.moves::add,
                    onStrokeEnded = { events.ended += 1 },
                    modifier = Modifier.size(360.dp, surfaceHeight),
                )
            }

            onNodeWithTag("huddle_canvas").performTouchInput {
                down(Offset(width * 0.25f, height * 0.25f))
                moveTo(center)
            }
            assertEquals(0, events.ended)
            val previousMoves = events.moves.size

            // Only the surface height changes: the board stays 360×270 but its origin moves.
            runOnIdle { surfaceHeight = 450.dp }
            waitForIdle()
            assertEquals(1, events.ended)

            onNodeWithTag("huddle_canvas_surface").performTouchInput {
                moveTo(center)
                up()
            }
            assertEquals(previousMoves, events.moves.size)
            assertEquals(1, events.starts.size)
            assertEquals(1, events.ended)

            onNodeWithTag("huddle_canvas").performTouchInput {
                down(Offset(width * 0.25f, height * 0.25f))
                up()
            }
            assertEquals(0.25f, events.starts.last().x, 0.01f)
            assertEquals(0.25f, events.starts.last().y, 0.01f)
            assertEquals(2, events.starts.size)
            assertEquals(2, events.ended)
        }

    private fun ComposeUiTest.showCanvas(
        width: Dp,
        height: Dp,
        events: CanvasEvents,
        enabled: Boolean = true,
    ) {
        setContent {
            SharedDrawingCanvas(
                strokes = emptyList(),
                pendingPreviews = emptyList(),
                draftStroke = null,
                enabled = enabled,
                description = "Shared canvas",
                onStrokeStarted = events.starts::add,
                onStrokeMoved = events.moves::add,
                onStrokeEnded = { events.ended += 1 },
                modifier = Modifier.size(width, height),
            )
        }
    }

    private class CanvasEvents {
        val starts = mutableListOf<DrawingPoint>()
        val moves = mutableListOf<DrawingPoint>()
        var ended = 0
    }
}
