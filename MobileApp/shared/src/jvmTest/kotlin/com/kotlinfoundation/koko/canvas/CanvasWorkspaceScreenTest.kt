package com.kotlinfoundation.koko.canvas

import androidx.compose.foundation.layout.size
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.doubleClick
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.test.v2.runComposeUiTest
import androidx.compose.ui.test.v2.runSkikoComposeUiTest
import androidx.compose.ui.unit.dp
import com.kotlinfoundation.koko.domain.model.canvas.CanvasBounds
import com.kotlinfoundation.koko.domain.model.canvas.CanvasCommand
import com.kotlinfoundation.koko.domain.model.canvas.CanvasContent
import com.kotlinfoundation.koko.domain.model.canvas.CanvasDocument
import com.kotlinfoundation.koko.domain.model.canvas.CanvasElement
import com.kotlinfoundation.koko.domain.model.canvas.CanvasWidget
import com.kotlinfoundation.koko.presentation.components.canvas.CanvasEditorController
import com.kotlinfoundation.koko.presentation.components.canvas.CanvasWidgetCard
import com.kotlinfoundation.koko.presentation.components.canvas.CanvasZoomCard
import com.kotlinfoundation.koko.presentation.components.huddle.HuddleTheme
import com.kotlinfoundation.koko.presentation.screens.canvasworkspace.CanvasEditAction
import com.kotlinfoundation.koko.presentation.screens.canvasworkspace.CanvasGameAction
import com.kotlinfoundation.koko.presentation.screens.canvasworkspace.CanvasGameUiState
import com.kotlinfoundation.koko.presentation.screens.canvasworkspace.CanvasPanel
import com.kotlinfoundation.koko.presentation.screens.canvasworkspace.CanvasTool
import com.kotlinfoundation.koko.presentation.screens.canvasworkspace.CanvasViewport
import com.kotlinfoundation.koko.presentation.screens.canvasworkspace.CanvasWorkspaceEffect
import com.kotlinfoundation.koko.presentation.screens.canvasworkspace.CanvasWorkspaceScreen
import com.kotlinfoundation.koko.presentation.screens.canvasworkspace.CanvasWorkspaceSharedState
import com.kotlinfoundation.koko.presentation.screens.canvasworkspace.CanvasWorkspaceUiEvent
import com.kotlinfoundation.koko.presentation.screens.canvasworkspace.CanvasWorkspaceUiState
import kotlinx.coroutines.runBlocking
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

@OptIn(ExperimentalTestApi::class)
class CanvasWorkspaceScreenTest {
    @Test
    fun `selection menu exposes size actions on a board spanning selection`() =
        runComposeUiTest {
            val events = mutableListOf<CanvasWorkspaceUiEvent>()
            val element = CanvasElement("art", "host", CanvasBounds(-1024.0, -1024.0, 4096.0, 4096.0), CanvasContent.Text("Artwork"))
            val state =
                CanvasWorkspaceUiState(
                    shared = CanvasWorkspaceSharedState(document = CanvasDocument(elements = listOf(element)), isConnected = true),
                    viewport = CanvasViewport(width = 390.0, height = 844.0),
                    tool = CanvasTool.SELECT,
                    selection = setOf(element.id),
                )
            setContent { CanvasWorkspaceScreen(state, events::add, Modifier.size(390.dp, 844.dp)) }
            onNodeWithText("Size").performScrollTo().performClick()
            onNodeWithText("Larger").assertIsDisplayed().performClick()
            runOnIdle { assertTrue(CanvasWorkspaceUiEvent.EditSelection(CanvasEditAction.GROW) in events) }
        }

    @Test
    fun `add text editor creates an actual editable world object`() =
        runComposeUiTest {
            mainClock.autoAdvance = false
            val effects = mutableListOf<CanvasWorkspaceEffect>()
            val editor = CanvasEditorController(effects::add)
            editor.updateShared(CanvasWorkspaceSharedState(userId = "host", isConnected = true))
            setContent {
                val state by editor.uiState.collectAsState()
                CanvasWorkspaceScreen(uiState = state, onUiEvent = editor::onUiEvent)
            }
            mainClock.advanceTimeBy(100)
            onNodeWithTag("canvas-add-text").performClick()
            mainClock.advanceTimeBy(100)
            onNodeWithTag("canvas-text-input").performTextInput("A thought from everyone")
            onNodeWithText("Done").performClick()
            mainClock.advanceTimeBy(400)
            onNodeWithText("A thought from everyone").assertIsDisplayed()
            runOnIdle {
                val command =
                    assertIs<CanvasCommand.Add>(
                        effects
                            .filterIsInstance<CanvasWorkspaceEffect.Commit>()
                            .map { it.command }
                            .filterIsInstance<CanvasCommand.Add>()
                            .single(),
                    )
                assertEquals("A thought from everyone", assertIs<CanvasContent.Text>(command.element.content).text)
            }
        }

    @Test
    fun `native drawing emits live preview before a single final shared operation`() =
        runComposeUiTest {
            mainClock.autoAdvance = false
            val effects = mutableListOf<CanvasWorkspaceEffect>()
            val editor = CanvasEditorController(effects::add)
            setContent {
                val state by editor.uiState.collectAsState()
                CanvasWorkspaceScreen(uiState = state, onUiEvent = editor::onUiEvent)
            }
            mainClock.advanceTimeBy(100)
            onNodeWithTag("huddle_canvas").performTouchInput {
                down(Offset(width * .3f, height * .45f))
                moveTo(Offset(width * .6f, height * .5f))
                up()
            }
            mainClock.advanceTimeBy(100)
            runOnIdle {
                assertTrue(effects.any { it is CanvasWorkspaceEffect.InkPreview && it.element != null })
                val command = assertIs<CanvasCommand.Add>(effects.filterIsInstance<CanvasWorkspaceEffect.Commit>().single().command)
                assertTrue(assertIs<CanvasContent.Ink>(command.element.content).points.size >= 2)
                assertNotNull(
                    editor.uiState.value.elements
                        .single(),
                )
            }
        }

    @Test
    fun `saved canvas disables drawing and creation while preserving navigation`() =
        runComposeUiTest {
            mainClock.autoAdvance = false
            val editor = CanvasEditorController()
            editor.updateShared(CanvasWorkspaceSharedState(readOnly = true))
            setContent {
                val state by editor.uiState.collectAsState()
                CanvasWorkspaceScreen(uiState = state, onUiEvent = editor::onUiEvent)
            }
            mainClock.advanceTimeBy(100)
            onNodeWithTag("huddle_canvas").assertIsNotEnabled()
            onNodeWithTag("canvas-tool-draw").assertIsNotEnabled()
            onNodeWithTag("canvas-add-text").assertIsNotEnabled()
            onNodeWithTag("canvas-panel-shapes").assertIsNotEnabled()
            onNodeWithTag("canvas-panel-media").assertIsNotEnabled()
            onNodeWithTag("canvas-tool-settings").performClick()
            mainClock.advanceTimeBy(100)
            onNodeWithTag("canvas-tool-hand").performClick()
            mainClock.advanceTimeBy(100)
            runOnIdle {
                assertEquals(com.kotlinfoundation.koko.presentation.screens.canvasworkspace.CanvasTool.HAND, editor.uiState.value.tool)
            }
        }

    @Test
    fun `watching a game requires an explicit join action`() =
        runComposeUiTest {
            mainClock.autoAdvance = false
            val effects = mutableListOf<CanvasWorkspaceEffect>()
            val editor = CanvasEditorController(effects::add)
            editor.updateShared(CanvasWorkspaceSharedState(userId = "host", isConnected = true, games = listOf(CanvasGameUiState("table"))))
            editor.onUiEvent(CanvasWorkspaceUiEvent.FocusGame("table"))
            setContent {
                val state by editor.uiState.collectAsState()
                CanvasWorkspaceScreen(uiState = state, onUiEvent = editor::onUiEvent)
            }
            mainClock.advanceTimeBy(100)
            runOnIdle { assertTrue(effects.none { it is CanvasWorkspaceEffect.Game }) }
            onNodeWithText("Join game").performClick()
            mainClock.advanceTimeBy(100)
            runOnIdle {
                assertEquals(CanvasGameAction.Join("table"), effects.filterIsInstance<CanvasWorkspaceEffect.Game>().single().action)
            }
            onNodeWithTag("huddle_canvas").assertIsNotEnabled()
            onNodeWithText("Back to canvas").performClick()
            mainClock.advanceTimeBy(100)
            runOnIdle { assertEquals(null, editor.uiState.value.activeGameId) }
        }

    @Test
    fun `export captures the real font renderer and produces a bounded PNG with shared text`() =
        runComposeUiTest {
            mainClock.autoAdvance = false
            val effects = mutableListOf<CanvasWorkspaceEffect>()
            val editor = CanvasEditorController(effects::add)
            val document =
                CanvasDocument(
                    revision = 1,
                    elements =
                        listOf(
                            CanvasElement(
                                "text",
                                "host",
                                CanvasBounds(20.0, 20.0, 300.0, 100.0),
                                CanvasContent.Text("Together, offline."),
                                version = 1,
                            ),
                        ),
                )
            editor.updateShared(CanvasWorkspaceSharedState(document = document, isConnected = true))
            setContent {
                val state by editor.uiState.collectAsState()
                CanvasWorkspaceScreen(uiState = state, onUiEvent = editor::onUiEvent)
            }
            mainClock.advanceTimeBy(100)
            onNodeWithTag("canvas-board-menu").performClick()
            mainClock.advanceTimeBy(100)
            onNodeWithText("Export").performClick()
            mainClock.advanceTimeBy(100)
            onNodeWithText("Whole canvas").performClick()
            mainClock.advanceTimeBy(100)
            runOnIdle {
                val export = effects.filterIsInstance<CanvasWorkspaceEffect.Export>().single()
                val renderer = assertNotNull(export.renderer)
                val bytes = runBlocking { renderer(document, emptyMap(), CanvasBounds(0.0, 0.0, 400.0, 300.0), 256) }
                assertTrue(bytes.take(8) == listOf(137, 80, 78, 71, 13, 10, 26, 10).map(Int::toByte))
                assertTrue(bytes.size > 100)
                assertEquals(document, export.document)
            }
        }

    @Test
    fun `bottom toolbar chooses a tool without obscuring the board and reopens its settings`() =
        runComposeUiTest {
            mainClock.autoAdvance = false
            val editor = CanvasEditorController()
            editor.updateShared(CanvasWorkspaceSharedState(isConnected = true))
            setContent {
                val state by editor.uiState.collectAsState()
                CanvasWorkspaceScreen(state, editor::onUiEvent, Modifier.size(390.dp, 640.dp))
            }
            mainClock.advanceTimeBy(100)
            val palette = onNodeWithTag("canvas-dock").assertIsDisplayed().fetchSemanticsNode().boundsInRoot
            val insert = onNodeWithTag("canvas-insert-draw").fetchSemanticsNode().boundsInRoot
            val zoom = onNodeWithTag("canvas-fit").fetchSemanticsNode().boundsInRoot
            assertTrue(palette.top >= insert.bottom, "Drawing tools must clear the insertion toolbar")
            assertTrue(palette.top >= zoom.bottom, "Phone zoom controls must clear the bottom drawing toolbar")
            onNodeWithTag("canvas-tool-highlighter").performClick()
            mainClock.advanceTimeBy(200)
            runOnIdle {
                assertEquals(CanvasTool.HIGHLIGHTER, editor.uiState.value.tool)
                assertEquals(CanvasPanel.NONE, editor.uiState.value.panel)
            }
            onNodeWithTag("canvas-tool-highlighter").performClick()
            mainClock.advanceTimeBy(100)
            onNodeWithContentDescription("Width").assertIsDisplayed()
            onNodeWithContentDescription("Close").performClick()
            mainClock.advanceTimeBy(100)
            onNodeWithTag("canvas-dock").assertIsDisplayed()
        }

    @Test
    fun `switching tools eases their tips between equal fixed resting and raised positions`() =
        runSkikoComposeUiTest(size = Size(1100f, 800f)) {
            mainClock.autoAdvance = false
            val editor = CanvasEditorController()
            editor.updateShared(CanvasWorkspaceSharedState(isConnected = true))
            setContent {
                val state by editor.uiState.collectAsState()
                CanvasWorkspaceScreen(state, editor::onUiEvent)
            }
            mainClock.advanceTimeBy(250)

            fun top(tool: String) =
                onNodeWithTag("canvas-instrument-art-$tool", useUnmergedTree = true)
                    .fetchSemanticsNode()
                    .boundsInRoot.top
            val raised = top("draw")
            val resting = top("pen")
            assertTrue(raised < resting)
            onNodeWithTag("canvas-tool-pen").performClick()
            mainClock.advanceTimeBy(100)
            assertTrue(top("pen") > raised && top("pen") < resting)
            assertTrue(top("draw") > raised && top("draw") < resting)
            mainClock.advanceTimeBy(250)
            assertEquals(raised, top("pen"), 1f)
            assertEquals(resting, top("draw"), 1f)
        }

    @Test
    fun `double tapping the eraser chooses and retains its mode across instrument switches`() =
        runSkikoComposeUiTest(size = Size(1100f, 800f)) {
            val editor = CanvasEditorController()
            editor.updateShared(CanvasWorkspaceSharedState(isConnected = true))
            setContent {
                val state by editor.uiState.collectAsState()
                CanvasWorkspaceScreen(state, editor::onUiEvent)
            }
            val eraser = onNodeWithTag("canvas-tool-eraser")
            eraser.assertIsDisplayed().performTouchInput { doubleClick() }
            val pixelMode = onNodeWithTag("canvas-eraser-mode-pixel_eraser")
            pixelMode.performClick()
            val largeSize = onNodeWithTag("canvas-eraser-size-large")
            largeSize.performClick()
            runOnIdle { assertEquals(22, editor.uiState.value.eraserSize.radiusDp) }
            largeSize.performKeyInput { pressKey(Key.Escape) }
            pixelMode.assertDoesNotExist()
            runOnIdle { assertEquals(CanvasTool.PIXEL_ERASER, editor.uiState.value.tool) }
            onNodeWithTag("canvas-tool-pen").assertIsDisplayed().performClick()
            runOnIdle { assertEquals(CanvasTool.PEN, editor.uiState.value.tool) }
            eraser.assertIsDisplayed().performClick()
            mainClock.advanceTimeBy(500) // Allow the eraser to distinguish a single tap from a double tap.
            runOnIdle { assertEquals(CanvasTool.PIXEL_ERASER, editor.uiState.value.tool) }
            eraser.performTouchInput { doubleClick() }
            onNodeWithTag("canvas-eraser-mode-eraser").performClick()
            runOnIdle { assertEquals(CanvasTool.ERASER, editor.uiState.value.tool) }
        }

    @Test
    fun `compact insertion and board menus keep shapes media and advanced activities accessible`() =
        runComposeUiTest {
            mainClock.autoAdvance = false
            val editor = CanvasEditorController()
            editor.updateShared(CanvasWorkspaceSharedState(isConnected = true, canStartGame = true))
            setContent {
                val state by editor.uiState.collectAsState()
                CanvasWorkspaceScreen(state, editor::onUiEvent, Modifier.size(390.dp, 844.dp))
            }
            mainClock.advanceTimeBy(100)
            onNodeWithTag("canvas-panel-shapes").performClick()
            mainClock.advanceTimeBy(100)
            onNodeWithText("Rectangle").assertIsDisplayed()
            onNodeWithContentDescription("Close").performClick()
            mainClock.advanceTimeBy(100)
            onNodeWithTag("canvas-panel-media").performClick()
            mainClock.advanceTimeBy(100)
            onNodeWithText("File or PDF").assertIsDisplayed()
            onNodeWithContentDescription("Close").performClick()
            mainClock.advanceTimeBy(100)
            onNodeWithTag("canvas-board-menu").performClick()
            mainClock.advanceTimeBy(100)
            onNodeWithTag("canvas-tool-add").performClick()
            mainClock.advanceTimeBy(100)
            onNodeWithText("Activities").performScrollTo().performClick()
            mainClock.advanceTimeByFrame()
            onNodeWithText("Draw & guess").performScrollTo().assertIsDisplayed()
            runOnIdle { assertEquals(CanvasPanel.ADD, editor.uiState.value.panel) }
        }

    @Test
    fun `desktop canvas fills the window and its menus open people and saved history`() =
        runSkikoComposeUiTest(size = Size(1280f, 860f)) {
            mainClock.autoAdvance = false
            val events = mutableListOf<CanvasWorkspaceUiEvent>()
            val editor = CanvasEditorController()
            editor.updateShared(CanvasWorkspaceSharedState(isConnected = true))
            setContent {
                val state by editor.uiState.collectAsState()
                CanvasWorkspaceScreen(
                    state,
                    {
                        events += it
                        editor.onUiEvent(it)
                    },
                )
            }
            mainClock.advanceTimeBy(100)
            val board = onNodeWithTag("huddle_canvas").fetchSemanticsNode().boundsInWindow
            assertEquals(0f, board.left)
            assertEquals(1280f, board.width)
            val original = editor.uiState.value.shared.document
            onNodeWithTag("canvas-panel-people").performClick()
            mainClock.advanceTimeByFrame()
            runOnIdle { assertEquals(CanvasPanel.PEOPLE, editor.uiState.value.panel) }
            onNodeWithContentDescription("Close").performClick()
            mainClock.advanceTimeByFrame()
            onNodeWithTag("canvas-board-menu").performClick()
            mainClock.advanceTimeByFrame()
            onNodeWithText("Past huddles").performScrollTo().performClick()
            runOnIdle {
                assertEquals(original, editor.uiState.value.shared.document)
                assertTrue(CanvasWorkspaceUiEvent.OpenHistory in events)
            }
        }

    @Test
    fun `zoomed card measures its complete action inside the visible world extent`() =
        runComposeUiTest {
            val element =
                CanvasElement("dice", "host", CanvasBounds(0.0, 0.0, 160.0, 160.0), CanvasContent.Widget(CanvasWidget.Dice(4)), version = 1)
            val state =
                com.kotlinfoundation.koko.presentation.screens.canvasworkspace
                    .CanvasWorkspaceUiState(shared = CanvasWorkspaceSharedState(isConnected = true), viewport = CanvasViewport(zoom = .78))
            setContent {
                HuddleTheme {
                    CanvasZoomCard(
                        element,
                        state,
                        {
                        },
                        Modifier.size(124.8.dp),
                    ) { modifier -> CanvasWidgetCard(element, CanvasWidget.Dice(4), modifier, state, {}) }
                }
            }
            val card = onNodeWithTag("canvas-card-dice").fetchSemanticsNode().boundsInRoot
            val action = onNodeWithTag("canvas-card-action-dice").fetchSemanticsNode().boundsInRoot
            assertTrue(action.left >= card.left && action.top >= card.top)
            assertTrue(
                action.right <= card.right + 1 && action.bottom <= card.bottom + 1,
                "The entire action must fit inside its zoomed card: $action in $card",
            )
        }

    @Test
    fun `compact widget opens full size selection actions without requiring a tiny button`() =
        runComposeUiTest {
            mainClock.autoAdvance = false
            val effects = mutableListOf<CanvasWorkspaceEffect>()
            val editor = CanvasEditorController(effects::add)
            val element =
                CanvasElement(
                    "dice",
                    "host",
                    CanvasBounds(432.0, 304.0, 160.0, 160.0),
                    CanvasContent.Widget(CanvasWidget.Dice(4)),
                    version = 1,
                )
            editor.updateShared(
                CanvasWorkspaceSharedState(document = CanvasDocument(revision = 1, elements = listOf(element)), isConnected = true),
            )
            editor.onUiEvent(CanvasWorkspaceUiEvent.Navigate(zoomFactor = .34 / .7))
            setContent {
                val state by editor.uiState.collectAsState()
                CanvasWorkspaceScreen(uiState = state, onUiEvent = editor::onUiEvent)
            }
            mainClock.advanceTimeBy(100)
            onNodeWithTag("canvas-card-action-dice").assertDoesNotExist()
            onNodeWithTag("canvas-card-dice").performClick()
            mainClock.advanceTimeBy(100)
            val action = onNodeWithTag("canvas-card-action-dice").assertIsDisplayed().fetchSemanticsNode().boundsInRoot
            assertTrue(action.width >= 44 && action.height >= 44)
            onNodeWithTag("canvas-card-action-dice").performClick()
            mainClock.advanceTimeBy(100)
            runOnIdle {
                val widgetAction =
                    effects
                        .filterIsInstance<CanvasWorkspaceEffect.Commit>()
                        .map { it.command }
                        .filterIsInstance<CanvasCommand.WidgetAction>()
                        .single()
                assertEquals("dice", widgetAction.elementId)
            }
        }
}
