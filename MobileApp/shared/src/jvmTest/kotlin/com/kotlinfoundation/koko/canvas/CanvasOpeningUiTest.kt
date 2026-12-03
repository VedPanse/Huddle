package com.kotlinfoundation.koko.canvas

import androidx.compose.foundation.layout.size
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.v2.runComposeUiTest
import androidx.compose.ui.unit.dp
import com.kotlinfoundation.koko.presentation.screens.canvasworkspace.CanvasOfflineUiState
import com.kotlinfoundation.koko.presentation.screens.canvasworkspace.CanvasPanel
import com.kotlinfoundation.koko.presentation.screens.canvasworkspace.CanvasWorkspaceScreen
import com.kotlinfoundation.koko.presentation.screens.canvasworkspace.CanvasWorkspaceSharedState
import com.kotlinfoundation.koko.presentation.screens.canvasworkspace.CanvasWorkspaceUiState
import com.kotlinfoundation.koko.presentation.screens.canvasworkspace.CanvasWorkspaceUiEvent
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

@OptIn(ExperimentalTestApi::class)
class CanvasOpeningUiTest {
    @Test
    fun `opening shows progress without stale errors archive badges or private copy controls and disappears when ready`() =
        runComposeUiTest {
            mainClock.autoAdvance = false
            val events = mutableListOf<CanvasWorkspaceUiEvent>()
            val staleError = "Wait for the shared canvas to finish opening."
            var state by mutableStateOf(
                CanvasWorkspaceUiState(
                    shared = CanvasWorkspaceSharedState(isOpening = true, readOnly = true),
                    error = staleError,
                    panel = CanvasPanel.OFFLINE,
                    offline = CanvasOfflineUiState(available = true, canCreate = true),
                ),
            )
            setContent { CanvasWorkspaceScreen(state, events::add, Modifier.size(390.dp, 844.dp)) }
            mainClock.advanceTimeByFrame()
            onNodeWithTag("canvas-opening-status").assertIsDisplayed()
            onNodeWithText("Opening huddle…").assertIsDisplayed()
            onNodeWithText(staleError).assertDoesNotExist()
            onNodeWithText("Read only").assertDoesNotExist()
            onNodeWithTag("canvas-offline-create").assertDoesNotExist()
            onNodeWithTag("canvas-board-menu").assertIsNotEnabled()
            onNodeWithTag("canvas-leave").assertIsEnabled().performClick()
            assertEquals(1, events.count { it == CanvasWorkspaceUiEvent.OpenHistory })
            assertTrue(events.none { it == CanvasWorkspaceUiEvent.Leave })
            runOnIdle {
                state = state.copy(shared = state.shared.copy(isOpening = false, readOnly = false, isConnected = true), error = null)
            }
            mainClock.advanceTimeByFrame()
            onNodeWithTag("canvas-opening-status").assertDoesNotExist()
            onNodeWithTag("canvas-board-menu").assertIsEnabled()
            onNodeWithTag("canvas-offline-create").performScrollTo().assertIsDisplayed()
        }

    @Test
    fun `an actual checkpoint or navigation error remains actionable above the opening indicator without overlap`() =
        runComposeUiTest {
            mainClock.autoAdvance = false
            val events = mutableListOf<CanvasWorkspaceUiEvent>()
            val failure = "The current canvas could not be saved. Keep it open and retry."
            val opening =
                CanvasWorkspaceUiState(
                    shared = CanvasWorkspaceSharedState(isOpening = true, readOnly = true),
                    error = failure,
                )
            setContent { CanvasWorkspaceScreen(opening, events::add, Modifier.size(390.dp, 844.dp)) }
            mainClock.advanceTimeByFrame()
            onNodeWithText(failure).assertIsDisplayed()
            onNodeWithTag("canvas-opening-status").assertIsDisplayed()
            val errorBounds = onNodeWithTag("canvas-error").fetchSemanticsNode().boundsInRoot
            val progressBounds = onNodeWithTag("canvas-opening-status").fetchSemanticsNode().boundsInRoot
            assertTrue(progressBounds.top >= errorBounds.bottom)
            onNodeWithText("Dismiss message").performClick()
            assertEquals(1, events.count { it == CanvasWorkspaceUiEvent.DismissError })
        }

    @Test
    fun `a local read-only archive keeps its archive label rather than an opening spinner`() =
        runComposeUiTest {
            mainClock.autoAdvance = false
            val events = mutableListOf<CanvasWorkspaceUiEvent>()
            val archive = CanvasWorkspaceUiState(shared = CanvasWorkspaceSharedState(readOnly = true))
            setContent { CanvasWorkspaceScreen(archive, events::add, Modifier.size(390.dp, 844.dp)) }
            mainClock.advanceTimeByFrame()
            onNodeWithText("Read only").assertIsDisplayed()
            onNodeWithTag("canvas-opening-status").assertDoesNotExist()
            onNodeWithTag("canvas-board-menu").assertIsEnabled()
            onNodeWithTag("canvas-leave").assertIsEnabled().performClick()
            assertEquals(1, events.count { it == CanvasWorkspaceUiEvent.OpenHistory })
            assertTrue(events.none { it == CanvasWorkspaceUiEvent.Leave })
        }
}
