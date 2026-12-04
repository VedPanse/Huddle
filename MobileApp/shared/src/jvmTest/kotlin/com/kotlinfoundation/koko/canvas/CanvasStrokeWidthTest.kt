package com.kotlinfoundation.koko.canvas

import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.v2.runSkikoComposeUiTest
import com.kotlinfoundation.koko.domain.model.canvas.CanvasCommand
import com.kotlinfoundation.koko.domain.model.canvas.CanvasContent
import com.kotlinfoundation.koko.domain.model.canvas.CanvasPoint
import com.kotlinfoundation.koko.presentation.components.canvas.CanvasEditorController
import com.kotlinfoundation.koko.presentation.components.canvas.CanvasStrokeWidthChoices
import com.kotlinfoundation.koko.presentation.components.huddle.HuddleTheme
import com.kotlinfoundation.koko.presentation.screens.canvasworkspace.CanvasPanel
import com.kotlinfoundation.koko.presentation.screens.canvasworkspace.CanvasTool
import com.kotlinfoundation.koko.presentation.screens.canvasworkspace.CanvasWorkspaceEffect
import com.kotlinfoundation.koko.presentation.screens.canvasworkspace.CanvasWorkspaceScreen
import com.kotlinfoundation.koko.presentation.screens.canvasworkspace.CanvasWorkspaceSharedState
import com.kotlinfoundation.koko.presentation.screens.canvasworkspace.CanvasWorkspaceUiEvent
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertTrue

@OptIn(ExperimentalTestApi::class)
class CanvasStrokeWidthTest {
    @Test
    fun `each ink instrument opens thickness choices and uses the selected width in new ink`() =
        runSkikoComposeUiTest(size = Size(1280f, 860f)) {
            val commits = mutableListOf<CanvasCommand>()
            val editor = CanvasEditorController { if (it is CanvasWorkspaceEffect.Commit) commits.add(it.command) }
            editor.updateShared(CanvasWorkspaceSharedState(isConnected = true))
            setContent {
                val state by editor.uiState.collectAsState()
                CanvasWorkspaceScreen(state, editor::onUiEvent)
            }
            val tools =
                mapOf(
                    CanvasTool.DRAW to 1.0,
                    CanvasTool.PEN to 1.0,
                    CanvasTool.FOUNTAIN_PEN to 2.0,
                    CanvasTool.BRUSH to 3.0,
                    CanvasTool.HIGHLIGHTER to 5.0,
                )
            tools.forEach { (tool, nibScale) ->
                runOnIdle {
                    editor.onUiEvent(CanvasWorkspaceUiEvent.ToolSelected(tool))
                    editor.onUiEvent(CanvasWorkspaceUiEvent.WidthSelected(3.0))
                    commits.clear()
                }
                onNodeWithTag("canvas-tool-${tool.name.lowercase()}").performClick()
                onNodeWithTag("canvas-stroke-width-3").assertIsSelected()
                onNodeWithTag("canvas-stroke-width-16").performClick().assertIsSelected()
                runOnIdle {
                    assertEquals(16.0, editor.uiState.value.strokeWidth)
                    assertEquals(tool, editor.uiState.value.tool)
                    editor.onUiEvent(CanvasWorkspaceUiEvent.PanelSelected(CanvasPanel.DRAW))
                    editor.onUiEvent(CanvasWorkspaceUiEvent.PointerDown(CanvasPoint(100.0, 120.0)))
                    editor.onUiEvent(CanvasWorkspaceUiEvent.PointerMoved(CanvasPoint(180.0, 160.0)))
                    editor.onUiEvent(CanvasWorkspaceUiEvent.PointerUp)
                    val ink =
                        assertIs<CanvasContent.Ink>(
                            commits
                                .filterIsInstance<CanvasCommand.Add>()
                                .single()
                                .element.content,
                        )
                    assertEquals(16.0 * nibScale, ink.width)
                }
            }
        }

    @Test
    fun `phone presets fit the inspector and the width slider still accepts intermediate sizes`() =
        runSkikoComposeUiTest(size = Size(390f, 844f)) {
            val editor = CanvasEditorController()
            editor.updateShared(CanvasWorkspaceSharedState(isConnected = true))
            setContent {
                val state by editor.uiState.collectAsState()
                CanvasWorkspaceScreen(state, editor::onUiEvent)
            }
            onNodeWithTag("canvas-tool-draw").performClick()
            val choices = listOf(1, 3, 8, 16, 32).map { onNodeWithTag("canvas-stroke-width-$it").fetchSemanticsNode().boundsInRoot }
            choices.zipWithNext().forEach { (left, right) -> assertTrue(left.right <= right.left) }
            assertTrue(choices.first().left >= 0f && choices.last().right <= 390f)
            onNodeWithTag("canvas-stroke-width-32").performClick().assertIsSelected()
            onNodeWithContentDescription("Width").performSemanticsAction(SemanticsActions.SetProgress) { it(5.5f) }
            runOnIdle { assertEquals(5.5, editor.uiState.value.strokeWidth) }
        }

    @Test
    fun `disabled choices keep their selection and cannot change the width`() =
        runSkikoComposeUiTest {
            val widths = mutableListOf<Double>()
            setContent { HuddleTheme { CanvasStrokeWidthChoices(3.0, widths::add, enabled = false) } }
            onNodeWithTag("canvas-stroke-width-3").assertIsSelected().assertIsNotEnabled()
            onNodeWithTag("canvas-stroke-width-32").assertIsNotEnabled().performClick()
            runOnIdle { assertTrue(widths.isEmpty()) }
        }
}
