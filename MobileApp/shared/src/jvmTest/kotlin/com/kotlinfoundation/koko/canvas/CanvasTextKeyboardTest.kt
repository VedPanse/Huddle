package com.kotlinfoundation.koko.canvas

import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.test.v2.runComposeUiTest
import com.kotlinfoundation.koko.domain.model.canvas.CanvasCommand
import com.kotlinfoundation.koko.domain.model.canvas.CanvasContent
import com.kotlinfoundation.koko.presentation.components.canvas.CanvasEditorController
import com.kotlinfoundation.koko.presentation.screens.canvasworkspace.CanvasWorkspaceEffect
import com.kotlinfoundation.koko.presentation.screens.canvasworkspace.CanvasWorkspaceScreen
import com.kotlinfoundation.koko.presentation.screens.canvasworkspace.CanvasWorkspaceSharedState
import com.kotlinfoundation.koko.presentation.screens.canvasworkspace.CanvasWorkspaceUiEvent
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertTrue

@OptIn(ExperimentalTestApi::class)
class CanvasTextKeyboardTest {
    @Test
    fun `typing retains the caret while the workspace still shows its initial draft`() =
        runComposeUiTest {
            val editor = CanvasEditorController {}
            editor.updateShared(CanvasWorkspaceSharedState(userId = "author", isConnected = true))
            setContent {
                val state by editor.uiState.collectAsState()
                CanvasWorkspaceScreen(state, { event ->
                    if (event !is CanvasWorkspaceUiEvent.EditorTextChanged) editor.onUiEvent(event)
                })
            }
            onNodeWithContentDescription("Note").performClick()
            val field = onNodeWithTag("canvas-text-input")
            for (letter in "hello") field.performTextInput(letter.toString())
            field.assertTextEquals("hello")
        }

    @Test
    fun `escape cancels inline text without emitting a shared edit`() =
        runComposeUiTest {
            val effects = mutableListOf<CanvasWorkspaceEffect>()
            val editor = CanvasEditorController(effects::add)
            editor.updateShared(CanvasWorkspaceSharedState(userId = "author", isConnected = true))
            setContent {
                val state by editor.uiState.collectAsState()
                CanvasWorkspaceScreen(state, editor::onUiEvent)
            }
            onNodeWithTag("canvas-add-text").performClick()
            onNodeWithTag("canvas-text-input").assertIsFocused().performTextInput("Local draft")
            onNodeWithTag("canvas-text-input").performKeyInput { pressKey(Key.Escape) }
            onNodeWithTag("canvas-text-input").assertDoesNotExist()
            runOnIdle {
                assertFalse(effects.any { it is CanvasWorkspaceEffect.Commit })
            }
        }

    @Test
    fun `near-black ink stays legible while typing and keeps its color when saved`() =
        runComposeUiTest {
            val effects = mutableListOf<CanvasWorkspaceEffect>()
            val editor = CanvasEditorController(effects::add)
            val ink = 0xFF090909
            editor.updateShared(CanvasWorkspaceSharedState(userId = "author", isConnected = true))
            editor.onUiEvent(CanvasWorkspaceUiEvent.ColorSelected(ink))
            setContent {
                val state by editor.uiState.collectAsState()
                CanvasWorkspaceScreen(state, editor::onUiEvent)
            }
            onNodeWithTag("canvas-add-text").performClick()
            val field = onNodeWithTag("canvas-text-input")
            field.assertIsFocused().performTextInput("Hello there")
            val pixels = field.captureToImage().toPixelMap()
            assertTrue(pixels[pixels.width * 3 / 4, pixels.height / 2].luminance() > 0.9f)
            val glyphPixels =
                (2 until pixels.height - 2).sumOf { y ->
                    (2 until pixels.width / 2).count { x -> pixels[x, y].luminance() < 0.1f }
                }
            assertTrue(glyphPixels > 40, "Expected the near-black glyphs to be visible on the editing surface")
            onNodeWithText("Done").performClick()
            runOnIdle {
                val added =
                    effects
                        .filterIsInstance<CanvasWorkspaceEffect.Commit>()
                        .map { it.command }
                        .filterIsInstance<CanvasCommand.Add>()
                        .single()
                val text = assertIs<CanvasContent.Text>(added.element.content)
                assertEquals("Hello there", text.text)
                assertEquals(ink, text.colorArgb)
            }
        }

    @Test
    fun `opening a note focuses its input and typing does not activate canvas navigation`() =
        runComposeUiTest {
            val effects = mutableListOf<CanvasWorkspaceEffect>()
            val editor = CanvasEditorController(effects::add)
            editor.updateShared(CanvasWorkspaceSharedState(userId = "local-person", isConnected = true))
            setContent {
                val state by editor.uiState.collectAsState()
                CanvasWorkspaceScreen(state, editor::onUiEvent)
            }
            onNodeWithContentDescription("Note").performClick()
            onNodeWithTag("canvas-text-input").performTextInput("Discard this draft")
            onNodeWithText("Cancel").performClick()
            runOnIdle { assertEquals(0, effects.filterIsInstance<CanvasWorkspaceEffect.Commit>().size) }
            onNodeWithContentDescription("Note").performClick()
            onNodeWithTag("canvas-text-input").assertIsFocused()
            onNodeWithTag("canvas-text-input").performKeyInput { pressKey(Key.Spacebar) }
            runOnIdle { assertFalse(editor.uiState.value.spacePressed) }
            onNodeWithTag("canvas-text-input").performTextInput("Keep this Mac note")
            onNodeWithText("Keep this Mac note").assertIsDisplayed()
            onNodeWithText("Done").performClick()
            onNodeWithText("Keep this Mac note").assertIsDisplayed()
            runOnIdle {
                val command =
                    effects
                        .filterIsInstance<CanvasWorkspaceEffect.Commit>()
                        .map { it.command }
                        .filterIsInstance<CanvasCommand.Add>()
                        .single()
                assertEquals("Keep this Mac note", assertIs<CanvasContent.Note>(command.element.content).text)
            }
        }
}
