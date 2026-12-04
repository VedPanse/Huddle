package com.kotlinfoundation.koko.canvas

import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.v2.runComposeUiTest
import com.kotlinfoundation.koko.presentation.components.canvas.CanvasEditorController
import com.kotlinfoundation.koko.presentation.screens.canvasworkspace.CanvasPanel
import com.kotlinfoundation.koko.presentation.screens.canvasworkspace.CanvasTool
import com.kotlinfoundation.koko.presentation.screens.canvasworkspace.CanvasWorkspaceScreen
import com.kotlinfoundation.koko.presentation.screens.canvasworkspace.CanvasWorkspaceSharedState
import com.kotlinfoundation.koko.presentation.screens.canvasworkspace.CanvasWorkspaceUiEvent
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

@OptIn(ExperimentalTestApi::class)
class CanvasDrawModeTest {
    @Test
    fun `Draw toggles the tray and restores the active eraser`() =
        runComposeUiTest {
            mainClock.autoAdvance = false
            val editor = CanvasEditorController()
            editor.updateShared(CanvasWorkspaceSharedState(isConnected = true))
            editor.onUiEvent(CanvasWorkspaceUiEvent.ToolSelected(CanvasTool.PIXEL_ERASER))
            setContent {
                val state by editor.uiState.collectAsState()
                CanvasWorkspaceScreen(state, editor::onUiEvent)
            }
            mainClock.advanceTimeBy(100)
            onNodeWithTag("canvas-dock").assertIsDisplayed()
            onNodeWithTag("canvas-insert-draw").performClick()
            mainClock.advanceTimeBy(100)
            onNodeWithTag("canvas-dock").assertDoesNotExist()
            runOnIdle {
                assertEquals(CanvasTool.SELECT, editor.uiState.value.tool)
                assertEquals(CanvasPanel.NONE, editor.uiState.value.panel)
            }
            onNodeWithTag("canvas-insert-draw").performClick()
            mainClock.advanceTimeBy(100)
            onNodeWithTag("canvas-dock").assertIsDisplayed()
            runOnIdle { assertEquals(CanvasTool.PIXEL_ERASER, editor.uiState.value.tool) }
        }

    @Test
    fun `hand and select preserve the open tray and its last lasso`() {
        val editor = CanvasEditorController()
        editor.updateShared(CanvasWorkspaceSharedState(isConnected = true))
        editor.onUiEvent(CanvasWorkspaceUiEvent.ToolSelected(CanvasTool.REGION_SELECT))
        listOf(CanvasTool.HAND, CanvasTool.SELECT).forEach { tool ->
            editor.onUiEvent(CanvasWorkspaceUiEvent.ToolSelected(tool))
            assertTrue(editor.uiState.value.drawModeEnabled)
            editor.onUiEvent(CanvasWorkspaceUiEvent.PanelSelected(CanvasPanel.DRAW))
            editor.onUiEvent(CanvasWorkspaceUiEvent.ToggleDrawMode)
            assertEquals(CanvasPanel.NONE, editor.uiState.value.panel)
            editor.onUiEvent(CanvasWorkspaceUiEvent.ToggleDrawMode)
            assertEquals(CanvasTool.REGION_SELECT, editor.uiState.value.tool)
        }
    }
}
