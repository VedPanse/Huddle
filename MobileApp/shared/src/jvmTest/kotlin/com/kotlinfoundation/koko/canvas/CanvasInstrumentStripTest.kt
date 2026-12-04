package com.kotlinfoundation.koko.canvas

import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotSelected
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performMouseInput
import androidx.compose.ui.test.performScrollToIndex
import androidx.compose.ui.test.v2.runSkikoComposeUiTest
import com.kotlinfoundation.koko.presentation.components.canvas.CanvasEditorController
import com.kotlinfoundation.koko.presentation.screens.canvasworkspace.CanvasWorkspaceScreen
import com.kotlinfoundation.koko.presentation.screens.canvasworkspace.CanvasWorkspaceSharedState
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

@OptIn(ExperimentalTestApi::class)
class CanvasInstrumentStripTest {
    private val instruments = listOf("draw", "pen", "highlighter", "eraser", "region_select", "fountain_pen", "ruler", "brush")

    @Test
    fun `phone tray fits its available width and cues the instruments beyond each end`() =
        runSkikoComposeUiTest(size = Size(390f, 844f)) {
            showEditor()
            val strip = onNodeWithTag("canvas-instrument-strip")
            val width = strip.fetchSemanticsNode().boundsInRoot.width
            val pen = onNodeWithTag("canvas-tool-pen")
            val slotWidth = pen.fetchSemanticsNode().boundsInRoot.width
            val slots = (width / slotWidth).toInt()
            assertTrue(slots in 4..5, "Expected four or five full instruments on the phone, found $slots")
            val peek = onNodeWithTag("canvas-tool-${instruments[slots]}").fetchSemanticsNode().boundsInRoot
            assertEquals(slotWidth / 2, peek.width, 1f)
            instruments.take(slots).forEach { onNodeWithTag("canvas-tool-$it").assertIsDisplayed() }
            onNodeWithTag("canvas-tool-brush").assertDoesNotExist()
            onNodeWithTag("canvas-scroll-trailing").assertIsDisplayed()
            onNodeWithTag("canvas-page-back").assertDoesNotExist()

            strip.performScrollToIndex(instruments.lastIndex)
            instruments.takeLast(slots).forEach { onNodeWithTag("canvas-tool-$it").assertIsDisplayed() }
            pen.assertDoesNotExist()
            onNodeWithTag("canvas-page-back").assertIsDisplayed()
            onNodeWithTag("canvas-scroll-trailing").assertDoesNotExist()
            strip.performScrollToIndex(0)
            pen.assertIsDisplayed()
            onNodeWithTag("canvas-tool-draw").assertIsSelected()
        }

    @Test
    fun `phone tray opens the color mixer and insertion panel directly`() =
        runSkikoComposeUiTest(size = Size(390f, 844f)) {
            showEditor()
            onNodeWithTag("canvas-tool-settings").assertDoesNotExist()
            onNodeWithTag("canvas-dock-color").performClick()
            onNodeWithTag("canvas-color-spectrum").assertIsDisplayed()
            onNodeWithText("Cancel").performClick()
            onNodeWithTag("canvas-dock-add").performClick()
            onNodeWithText("Sticker").assertIsDisplayed()
        }

    @Test
    fun `wide tray fits all eight instruments without scroll cues`() =
        runSkikoComposeUiTest(size = Size(1280f, 860f)) {
            showEditor()
            instruments.forEach { onNodeWithTag("canvas-tool-$it").assertIsDisplayed() }
            onNodeWithTag("canvas-scroll-trailing").assertDoesNotExist()
            onNodeWithTag("canvas-page-back").assertDoesNotExist()
        }

    @Test
    fun `hover eases a tool up and down while selection and hit area stay fixed`() =
        runSkikoComposeUiTest(size = Size(1280f, 860f)) {
            mainClock.autoAdvance = false
            showEditor()
            mainClock.advanceTimeBy(300)
            val pen = onNodeWithTag("canvas-tool-pen")
            val pencil = onNodeWithTag("canvas-tool-draw")

            fun top(tool: String) =
                onNodeWithTag("canvas-instrument-art-$tool", useUnmergedTree = true)
                    .fetchSemanticsNode()
                    .boundsInRoot.top

            fun background() = pen.captureToImage().toPixelMap().let { pixels -> pixels[pixels.width / 8, pixels.height / 3] }
            val idleBackground = background()
            val hitArea = pen.fetchSemanticsNode().boundsInRoot
            val resting = top("pen")
            val raised = top("draw")
            pen.performMouseInput { moveTo(center) }
            mainClock.advanceTimeBy(100)
            assertTrue(top("pen") > raised && top("pen") < resting)
            mainClock.advanceTimeBy(250)
            assertEquals(raised, top("pen"), 1f)
            assertEquals(hitArea, pen.fetchSemanticsNode().boundsInRoot)
            assertEquals(idleBackground, background())
            pencil.assertIsSelected()
            pen.assertIsNotSelected()
            onNodeWithTag("huddle_canvas").performMouseInput { moveTo(center) }
            mainClock.advanceTimeBy(300)
            assertEquals(resting, top("pen"), 1f)
            pencil.assertIsSelected()
        }

    private fun ComposeUiTest.showEditor() {
        val controller = CanvasEditorController()
        controller.updateShared(CanvasWorkspaceSharedState(isConnected = true))
        setContent {
            val state by controller.uiState.collectAsState()
            CanvasWorkspaceScreen(state, controller::onUiEvent)
        }
    }
}
