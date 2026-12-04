package com.kotlinfoundation.koko.drawing

import androidx.compose.foundation.layout.size
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.v2.runComposeUiTest
import androidx.compose.ui.unit.dp
import com.kotlinfoundation.koko.designsystem.theme.AppTheme
import com.kotlinfoundation.koko.domain.model.PeerProfile
import com.kotlinfoundation.koko.domain.model.drawing.DrawingRoomState
import com.kotlinfoundation.koko.domain.model.drawing.Participant
import com.kotlinfoundation.koko.domain.model.drawing.RoomConnectionStatus
import com.kotlinfoundation.koko.domain.model.nearby.NearbyCrashRecoveryStage
import com.kotlinfoundation.koko.domain.model.nearby.NearbyCrashRecoveryState
import com.kotlinfoundation.koko.domain.model.nearby.NearbyPeopleState
import com.kotlinfoundation.koko.presentation.components.alerts.HuddleAlertResult
import com.kotlinfoundation.koko.presentation.components.alerts.HuddleSystemAlertPresenter
import com.kotlinfoundation.koko.presentation.components.alerts.LocalHuddleSystemAlertPresenter
import com.kotlinfoundation.koko.presentation.screens.canvasworkspace.CanvasOfflineUiEvent
import com.kotlinfoundation.koko.presentation.screens.canvasworkspace.CanvasOfflineUiState
import com.kotlinfoundation.koko.presentation.screens.canvasworkspace.CanvasWorkspaceSharedState
import com.kotlinfoundation.koko.presentation.screens.canvasworkspace.CanvasWorkspaceUiEvent
import com.kotlinfoundation.koko.presentation.screens.canvasworkspace.CanvasWorkspaceUiState
import com.kotlinfoundation.koko.presentation.screens.huddle.HuddleScreen
import com.kotlinfoundation.koko.presentation.screens.huddle.HuddleStage
import com.kotlinfoundation.koko.presentation.screens.huddle.HuddleUiEvent
import com.kotlinfoundation.koko.presentation.screens.huddle.HuddleUiState
import kotlinx.coroutines.CompletableDeferred
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

@OptIn(ExperimentalTestApi::class)
class HuddleCanvasNoticeUiTest {
    @Test
    fun `room and editor failures share one lower overlay without moving the canvas`() =
        runComposeUiTest {
            mainClock.autoAdvance = false
            val events = mutableListOf<HuddleUiEvent>()
            var state by mutableStateOf(
                canvasState().copy(room = canvasState().room.copy(error = null), workspace = CanvasWorkspaceUiState()),
            )
            setContent { AppTheme { HuddleScreen(state, events::add, Modifier.size(900.dp, 700.dp)) } }
            mainClock.advanceTimeByFrame()
            val original = onNodeWithTag("huddle_canvas").fetchSemanticsNode().boundsInRoot

            runOnIdle { state = canvasState() }
            mainClock.advanceTimeByFrame()
            onAllNodesWithTag("huddle-recovery-notice").assertCountEquals(1)
            onNodeWithTag("canvas-notice-slot").assertIsDisplayed()
            onNodeWithText(RECOVERY_MESSAGE).assertIsDisplayed()
            onNodeWithText(QUORUM_ERROR).assertDoesNotExist()
            assertEquals(original, onNodeWithTag("huddle_canvas").fetchSemanticsNode().boundsInRoot)
            val notice = onNodeWithTag("huddle-recovery-notice").fetchSemanticsNode().boundsInRoot
            assertTrue(notice.top > original.top)

            onNodeWithText("Reconnect").performClick()
            onNodeWithText("Dismiss message").performClick()
            assertEquals(1, events.count { it == HuddleUiEvent.Reconnect })
            assertEquals(1, events.count { it == HuddleUiEvent.Workspace(CanvasWorkspaceUiEvent.DismissError) })

            runOnIdle { state = state.copy(workspace = state.workspace.copy(error = "Choose a different photo.")) }
            mainClock.advanceTimeByFrame()
            onAllNodesWithTag("huddle-recovery-notice").assertCountEquals(1)
            onNodeWithText("Choose a different photo.").assertIsDisplayed()
            assertEquals(original, onNodeWithTag("huddle_canvas").fetchSemanticsNode().boundsInRoot)
        }

    @Test
    fun `a distinct save failure remains visible and retains the editor failure for later dismissal`() =
        runComposeUiTest {
            mainClock.autoAdvance = false
            val saveError = "The canvas could not be saved. Keep it open and retry."
            val events = mutableListOf<HuddleUiEvent>()
            var state by mutableStateOf(canvasState().copy(actionError = saveError))
            setContent { AppTheme { HuddleScreen(state, events::add, Modifier.size(390.dp, 700.dp)) } }
            mainClock.advanceTimeByFrame()
            onAllNodesWithTag("huddle-recovery-notice").assertCountEquals(1)
            onNodeWithText(saveError).assertIsDisplayed()
            onNodeWithText("Dismiss message").assertDoesNotExist()
            onNodeWithText("Reconnect").performClick()
            assertEquals(1, events.count { it == HuddleUiEvent.Reconnect })
            assertEquals(QUORUM_ERROR, state.workspace.error)
            assertEquals(saveError, state.actionError)

            runOnIdle { state = state.copy(actionError = null) }
            mainClock.advanceTimeByFrame()
            onAllNodesWithTag("huddle-recovery-notice").assertCountEquals(1)
            onNodeWithText(RECOVERY_MESSAGE).assertIsDisplayed()
            onNodeWithText("Dismiss message").performClick()
            assertEquals(1, events.count { it == HuddleUiEvent.Workspace(CanvasWorkspaceUiEvent.DismissError) })
        }

    @Test
    fun `only a confirmed missing majority offers an explicit editable private copy`() =
        runComposeUiTest {
            mainClock.autoAdvance = false
            val events = mutableListOf<HuddleUiEvent>()
            val base = canvasState()
            var state by mutableStateOf(
                base.copy(
                    actionError = "Send failed: delivery timeout",
                    workspace = base.workspace.copy(error = null, offline = CanvasOfflineUiState(available = true, canCreate = true)),
                    recovery =
                        NearbyCrashRecoveryState(
                            stage = NearbyCrashRecoveryStage.CAMPAIGNING,
                            availableVoters = 2,
                            requiredVoters = 2,
                        ),
                ),
            )
            setContent { AppTheme { HuddleScreen(state, events::add, Modifier.size(390.dp, 700.dp)) } }
            mainClock.advanceTimeByFrame()
            onAllNodesWithTag("huddle-recovery-notice").assertCountEquals(1)
            onNodeWithText("Shared drawing paused").assertIsDisplayed()
            onNodeWithText(RECOVERY_MESSAGE).assertIsDisplayed()
            onNodeWithText("Please try again in a moment.").assertDoesNotExist()
            val copy = "Continue in a private copy"
            onNodeWithText(copy).assertDoesNotExist()
            runOnIdle { state = state.copy(recovery = state.recovery.copy(stage = NearbyCrashRecoveryStage.WAITING_FOR_QUORUM)) }
            mainClock.advanceTimeByFrame()
            onNodeWithText(copy).assertDoesNotExist()
            runOnIdle { state = state.copy(recovery = state.recovery.copy(availableVoters = 1)) }
            mainClock.advanceTimeByFrame()
            onNodeWithText(copy).assertIsDisplayed()
            assertTrue(events.none { (it as? HuddleUiEvent.Workspace)?.event is CanvasOfflineUiEvent.CreateCopy })
            onNodeWithText(copy).performClick()
            assertEquals(1, events.count { it == HuddleUiEvent.Workspace(CanvasOfflineUiEvent.CreateCopy("Offline copy")) })
        }

    @Test
    fun `permission ownership survives moving to the canvas and not now uses its lower slot`() =
        runComposeUiTest {
            mainClock.autoAdvance = false
            var presentations = 0
            val answer = CompletableDeferred<HuddleAlertResult>()
            val presenter =
                HuddleSystemAlertPresenter {
                    presentations++
                    answer.await()
                }
            val permission = "Allow Bluetooth for Huddle in Settings."
            var state by mutableStateOf(canvasState().copy(stage = HuddleStage.NEARBY, actionError = permission))
            setContent {
                CompositionLocalProvider(LocalHuddleSystemAlertPresenter provides presenter) {
                    AppTheme { HuddleScreen(state, {}, Modifier.size(390.dp, 700.dp)) }
                }
            }
            mainClock.advanceTimeByFrame()
            runOnIdle {
                assertEquals(1, presentations)
                state = state.copy(stage = HuddleStage.CANVAS)
            }
            mainClock.advanceTimeByFrame()
            runOnIdle {
                assertEquals(1, presentations)
                answer.complete(HuddleAlertResult.SECONDARY)
            }
            mainClock.advanceTimeByFrame()
            onAllNodesWithTag("huddle-recovery-notice").assertCountEquals(1)
            onNodeWithTag("canvas-notice-slot").assertIsDisplayed()
            onNodeWithText("Open settings").assertIsDisplayed()
            onNodeWithText(RECOVERY_MESSAGE).assertDoesNotExist()
            runOnIdle { state = state.copy(stage = HuddleStage.NEARBY) }
            mainClock.advanceTimeByFrame()
            runOnIdle { assertEquals(1, presentations) }
        }

    @Test
    fun `read-only archives keep save errors in the same lower notice slot`() =
        runComposeUiTest {
            mainClock.autoAdvance = false
            val saveError = "The canvas could not be saved. Keep it open and retry."
            val state = canvasState().copy(stage = HuddleStage.HISTORY, actionError = saveError)
            setContent { AppTheme { HuddleScreen(state, {}, Modifier.size(900.dp, 700.dp)) } }
            mainClock.advanceTimeByFrame()
            onAllNodesWithTag("huddle-recovery-notice").assertCountEquals(1)
            onNodeWithTag("canvas-notice-slot").assertIsDisplayed()
            onNodeWithText(saveError).assertIsDisplayed()
        }

    @Test
    fun `the unified slot still suppresses an obsolete opening error without hiding a save failure`() =
        runComposeUiTest {
            mainClock.autoAdvance = false
            val obsolete = "Wait for the shared canvas to finish opening."
            val saveError = "The canvas could not be saved. Keep it open and retry."
            var state by mutableStateOf(
                canvasState().let {
                    it.copy(
                        room = it.room.copy(error = null),
                        actionError = obsolete,
                        workspace = it.workspace.copy(shared = it.workspace.shared.copy(isOpening = true), error = obsolete),
                    )
                },
            )
            setContent { AppTheme { HuddleScreen(state, {}, Modifier.size(390.dp, 700.dp)) } }
            mainClock.advanceTimeByFrame()
            onNodeWithText(obsolete).assertDoesNotExist()
            onNodeWithTag("canvas-error").assertDoesNotExist()
            onNodeWithTag("canvas-opening-status").assertIsDisplayed()

            runOnIdle { state = state.copy(actionError = null, workspace = state.workspace.copy(error = saveError)) }
            mainClock.advanceTimeByFrame()
            onAllNodesWithTag("huddle-recovery-notice").assertCountEquals(1)
            onNodeWithText(saveError).assertIsDisplayed()
            onNodeWithTag("canvas-opening-status").assertIsDisplayed()
        }

    private fun canvasState() =
        HuddleUiState(
            stage = HuddleStage.CANVAS,
            nearby = NearbyPeopleState(profile = PeerProfile("local", "Ved"), isLoadingProfile = false),
            room =
                DrawingRoomState(
                    status = RoomConnectionStatus.DISCONNECTED,
                    participants = listOf(Participant("local", "Ved")),
                    participantId = "local",
                    error = "The Bluetooth connection closed.",
                ),
            workspace =
                CanvasWorkspaceUiState(
                    shared = CanvasWorkspaceSharedState(readOnly = true, recoveryMessage = RECOVERY_MESSAGE),
                    error = QUORUM_ERROR,
                ),
        )
}

private const val QUORUM_ERROR = "Wait for the huddle's recovery quorum before editing."
private const val RECOVERY_MESSAGE = "Waiting for another nearby participant to confirm the latest shared work. Your canvas stays here."
