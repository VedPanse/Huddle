package com.kotlinfoundation.koko.canvas

import androidx.compose.foundation.layout.size
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.v2.runComposeUiTest
import androidx.compose.ui.unit.dp
import com.kotlinfoundation.koko.presentation.screens.canvasworkspace.CanvasFileActionKind
import com.kotlinfoundation.koko.presentation.screens.canvasworkspace.CanvasFileActionStage
import com.kotlinfoundation.koko.presentation.screens.canvasworkspace.CanvasFileActionUiState
import com.kotlinfoundation.koko.presentation.screens.canvasworkspace.CanvasWorkspaceScreen
import com.kotlinfoundation.koko.presentation.screens.canvasworkspace.CanvasWorkspaceSharedState
import com.kotlinfoundation.koko.presentation.screens.canvasworkspace.CanvasWorkspaceUiEvent
import com.kotlinfoundation.koko.presentation.screens.canvasworkspace.CanvasWorkspaceUiState
import kotlin.test.Test
import kotlin.test.assertTrue

@OptIn(ExperimentalTestApi::class)
class CanvasFileActionUiTest {
    @Test
    fun `waiting action exposes cancellation with the exact action identity while drawing stays reachable`() =
        runComposeUiTest {
            mainClock.autoAdvance = false
            val events = mutableListOf<CanvasWorkspaceUiEvent>()
            setContent {
                CanvasWorkspaceScreen(
                    state(
                        CanvasFileActionUiState(
                            42,
                            CanvasFileActionKind.DOWNLOAD,
                            CanvasFileActionStage.WAITING_FOR_PEER,
                            fileName = "Notes.pdf",
                            canCancel = true,
                        ),
                    ),
                    { events += it },
                    Modifier.size(420.dp, 760.dp),
                )
            }
            mainClock.advanceTimeBy(100)
            onNodeWithText("Waiting for this file…").assertIsDisplayed()
            onNodeWithText("Try again").assertDoesNotExist()
            onNodeWithText("Close").assertDoesNotExist()
            onNodeWithTag("huddle_canvas").performTouchInput {
                down(center + Offset(0f, 90f))
                moveTo(center + Offset(32f, 110f))
                up()
            }
            mainClock.advanceTimeBy(100)
            onNodeWithText("Cancel").performClick()
            runOnIdle {
                assertTrue(events.contains(CanvasWorkspaceUiEvent.CancelFileAction(42)))
                assertTrue(events.any { it is CanvasWorkspaceUiEvent.PointerDown })
                assertTrue(events.contains(CanvasWorkspaceUiEvent.PointerUp))
            }
        }

    @Test
    fun `failed action offers deliberate retry and dismissal with its original identity`() =
        runComposeUiTest {
            val events = mutableListOf<CanvasWorkspaceUiEvent>()
            setContent {
                CanvasWorkspaceScreen(
                    state(
                        CanvasFileActionUiState(
                            7,
                            CanvasFileActionKind.DOWNLOAD,
                            CanvasFileActionStage.FAILED,
                            error = "Keep the host nearby and try again.",
                            canRetry = true,
                        ),
                    ),
                    { events += it },
                )
            }
            onNodeWithText("Keep the host nearby and try again.").assertIsDisplayed()
            onNodeWithText("Cancel").assertDoesNotExist()
            onNodeWithText("Try again").performClick()
            onNodeWithText("Close").performClick()
            runOnIdle {
                assertTrue(events.contains(CanvasWorkspaceUiEvent.RetryFileAction(7)))
                assertTrue(events.contains(CanvasWorkspaceUiEvent.DismissFileAction(7)))
            }
        }

    @Test
    fun `an ambiguous external save failure cannot offer a duplicate retry`() =
        runComposeUiTest {
            setContent {
                CanvasWorkspaceScreen(
                    state(
                        CanvasFileActionUiState(
                            8,
                            CanvasFileActionKind.EXPORT,
                            CanvasFileActionStage.FAILED,
                            error = "The destination could not confirm this save.",
                        ),
                    ),
                    {},
                )
            }
            onNodeWithText("The destination could not confirm this save.").assertIsDisplayed()
            onNodeWithText("Try again").assertDoesNotExist()
            onNodeWithText("Cancel").assertDoesNotExist()
            onNodeWithText("Close").assertIsDisplayed()
        }

    @Test
    fun `external save in progress does not promise cancellation or show premature completion`() =
        runComposeUiTest {
            mainClock.autoAdvance = false
            setContent {
                CanvasWorkspaceScreen(state(CanvasFileActionUiState(9, CanvasFileActionKind.EXPORT, CanvasFileActionStage.SAVING)), {})
            }
            mainClock.advanceTimeBy(100)
            onNodeWithText("Saving your file…").assertIsDisplayed()
            onNodeWithText("Cancel").assertDoesNotExist()
            onNodeWithText("Try again").assertDoesNotExist()
            onNodeWithText("Close").assertDoesNotExist()
            onNodeWithText("Export ready.").assertDoesNotExist()
        }

    private fun state(action: CanvasFileActionUiState) =
        CanvasWorkspaceUiState(
            shared = CanvasWorkspaceSharedState(isConnected = true, isHost = true),
            fileAction = action,
        )
}
