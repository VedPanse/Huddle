package com.kotlinfoundation.koko.canvas

import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasScrollAction
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.test.v2.runSkikoComposeUiTest
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import com.kotlinfoundation.koko.domain.model.canvas.CanvasCommand
import com.kotlinfoundation.koko.presentation.components.canvas.CanvasEditorController
import com.kotlinfoundation.koko.presentation.screens.canvasworkspace.CanvasOfflineUiState
import com.kotlinfoundation.koko.presentation.screens.canvasworkspace.CanvasPanel
import com.kotlinfoundation.koko.presentation.screens.canvasworkspace.CanvasWorkspaceEffect
import com.kotlinfoundation.koko.presentation.screens.canvasworkspace.CanvasWorkspaceScreen
import com.kotlinfoundation.koko.presentation.screens.canvasworkspace.CanvasWorkspaceSharedState
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

@OptIn(ExperimentalTestApi::class)
class CanvasBoardDropdownUiTest {
    @Test
    fun `phone Canvas dropdown appears beneath its arrow and opens the existing insertion panel`() =
        runSkikoComposeUiTest(size = Size(390f, 844f)) {
            val editor = showWorkspace()
            assertAnchoredMenu()
            onNodeWithTag("canvas-tool-add").performClick()
            mainClock.advanceTimeByFrame()
            onNodeWithTag("canvas-board-dropdown").assertDoesNotExist()
            onNodeWithText("Activities").performScrollTo().performClick()
            mainClock.advanceTimeByFrame()
            onNodeWithText("Draw & guess").performScrollTo().assertIsDisplayed()
            runOnIdle { assertEquals(CanvasPanel.ADD, editor.uiState.value.panel) }
        }

    @Test
    fun `desktop dropdown follows the title and reopens after Escape dismisses it`() =
        runSkikoComposeUiTest(size = Size(1280f, 860f)) {
            val editor = showWorkspace()
            assertAnchoredMenu()
            onNodeWithTag("canvas-board-dropdown").performKeyInput { pressKey(Key.Escape) }
            mainClock.advanceTimeByFrame()
            runOnIdle { assertEquals(CanvasPanel.NONE, editor.uiState.value.panel, "Escape must dismiss the focused document menu.") }
            onNodeWithTag("canvas-board-dropdown").assertDoesNotExist()
            assertAnchoredMenu()
            runOnIdle { assertEquals(CanvasPanel.MORE, editor.uiState.value.panel) }
        }

    @Test
    fun `clicking outside dismisses the menu without drawing through it`() =
        runSkikoComposeUiTest(size = Size(390f, 844f)) {
            val effects = mutableListOf<CanvasWorkspaceEffect>()
            val editor = showWorkspace(effects::add)
            assertAnchoredMenu()
            onNodeWithTag("huddle_canvas").performTouchInput {
                down(Offset(width * 0.9f, height * 0.9f))
                up()
            }
            mainClock.advanceTimeByFrame()
            onNodeWithTag("canvas-board-dropdown").assertDoesNotExist()
            runOnIdle {
                assertEquals(CanvasPanel.NONE, editor.uiState.value.panel)
                assertTrue(effects.none { it is CanvasWorkspaceEffect.Commit })
            }
        }

    @Test
    fun `short windows scroll every action inside the available area and retain explicit Leave routing`() =
        runSkikoComposeUiTest(size = Size(320f, 320f)) {
            val effects = mutableListOf<CanvasWorkspaceEffect>()
            showWorkspace(effects::add)
            assertAnchoredMenu()
            val scroller = onNode(hasScrollAction() and hasAnyAncestor(hasTestTag("canvas-board-dropdown")))
            val before = scroller.fetchSemanticsNode().config[SemanticsProperties.VerticalScrollAxisRange].value()
            scroller.performSemanticsAction(SemanticsActions.ScrollBy) { scroll -> assertTrue(scroll(0f, 600f)) }
            mainClock.advanceTimeBy(500)
            val after = scroller.fetchSemanticsNode().config[SemanticsProperties.VerticalScrollAxisRange].value()
            assertTrue(after > before)
            onNodeWithText("Leave huddle").assertIsDisplayed().performClick()
            runOnIdle { assertEquals(1, effects.count { it == CanvasWorkspaceEffect.Leave }) }
            val menu = onNodeWithTag("canvas-board-dropdown").fetchSemanticsNode().boundsInWindow
            assertTrue(menu.bottom <= 320f)
        }

    @Test
    fun `rename submits one trimmed title and closes the board menu`() =
        runSkikoComposeUiTest(size = Size(390f, 844f)) {
            val effects = mutableListOf<CanvasWorkspaceEffect>()
            showWorkspace(effects::add)
            assertAnchoredMenu()
            onNodeWithTag("canvas-rename").performClick()
            mainClock.advanceTimeByFrame()
            onNodeWithTag("canvas-name-input").performTextReplacement("  Night sketches  ")
            mainClock.advanceTimeByFrame()
            onNodeWithTag("canvas-name-input").performKeyInput { pressKey(Key.Enter) }
            mainClock.advanceTimeByFrame()
            onNodeWithTag("canvas-board-dropdown").assertDoesNotExist()
            runOnIdle {
                val rename = effects.filterIsInstance<CanvasWorkspaceEffect.Commit>().single().command
                assertEquals(CanvasCommand.Rename("", "Night sketches"), rename)
            }
        }

    @Test
    fun `tapping Untitled edits the toolbar in place and Escape leaves the board untouched`() =
        runSkikoComposeUiTest(size = Size(820f, 1180f)) {
            val effects = mutableListOf<CanvasWorkspaceEffect>()
            showWorkspace(effects::add)
            val title = onNodeWithTag("canvas-title")
            val originalBounds = title.fetchSemanticsNode().boundsInWindow
            title.performClick()
            mainClock.advanceTimeByFrame()
            val input = onNodeWithTag("canvas-name-input").assertIsDisplayed()
            assertTrue(input.fetchSemanticsNode().boundsInWindow.top < originalBounds.bottom)
            onNodeWithTag("canvas-board-dropdown").assertDoesNotExist()
            input.performTextReplacement("Temporary name")
            input.performKeyInput { pressKey(Key.Escape) }
            mainClock.advanceTimeByFrame()
            onNodeWithText("Untitled").assertIsDisplayed()
            runOnIdle { assertTrue(effects.none { it is CanvasWorkspaceEffect.Commit }) }
        }

    private fun ComposeUiTest.showWorkspace(onEffect: (CanvasWorkspaceEffect) -> Unit = {}): CanvasEditorController {
        mainClock.autoAdvance = false
        val editor = CanvasEditorController(onEffect)
        editor.updateShared(CanvasWorkspaceSharedState(isConnected = true, isHost = true))
        editor.reportStatus(offline = CanvasOfflineUiState(available = true, canCreate = true))
        setContent {
            val state by editor.uiState.collectAsState()
            CanvasWorkspaceScreen(state, editor::onUiEvent)
        }
        mainClock.advanceTimeByFrame()
        return editor
    }

    private fun ComposeUiTest.assertAnchoredMenu() {
        val trigger = onNodeWithTag("canvas-board-menu")
        val triggerBounds = trigger.fetchSemanticsNode().boundsInWindow
        trigger.performClick()
        mainClock.advanceTimeByFrame()
        val menu = onNodeWithTag("canvas-board-dropdown").assertIsDisplayed().fetchSemanticsNode().boundsInWindow
        assertEquals(triggerBounds.left, menu.left, 1f, "The menu must follow its trigger's start edge.")
        assertEquals(triggerBounds.bottom + 8f, menu.top, 1f, "The menu must sit directly below its trigger.")
        onNodeWithTag("canvas-panel").assertDoesNotExist()
    }
}
