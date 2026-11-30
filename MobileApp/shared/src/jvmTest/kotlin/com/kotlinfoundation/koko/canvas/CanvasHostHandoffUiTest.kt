package com.kotlinfoundation.koko.canvas

import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.MotionDurationScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.v2.runComposeUiTest
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import com.kotlinfoundation.koko.designsystem.theme.AppTheme
import com.kotlinfoundation.koko.domain.model.nearby.NearbyHostHandoffStage
import com.kotlinfoundation.koko.domain.model.nearby.NearbyHostHandoffState
import com.kotlinfoundation.koko.presentation.components.canvas.CanvasGlassScene
import com.kotlinfoundation.koko.presentation.components.canvas.CanvasHostHandoffPanel
import com.kotlinfoundation.koko.presentation.components.canvas.CanvasInspector
import com.kotlinfoundation.koko.presentation.components.huddle.HuddleTheme
import com.kotlinfoundation.koko.presentation.screens.canvasworkspace.CanvasHostHandoffUiEvent
import kotlin.test.Test
import kotlin.test.assertEquals

@OptIn(ExperimentalTestApi::class)
class CanvasHostHandoffUiTest {
    @Test
    fun `the offered successor explicitly accepts or rejects the matching proposal`() =
        runComposeUiTest(effectContext = NoHandoffMotion) {
            val events = mutableListOf<CanvasHostHandoffUiEvent>()
            setContent { HandoffPanel(handoff(isSource = false, isSuccessor = true), events::add) }
            onNodeWithText("Host this huddle?").assertIsDisplayed()
            onNodeWithText("Ved would like you to host this huddle.").assertIsDisplayed()
            onNodeWithTag("canvas-host-handoff-accept").performClick()
            onNodeWithTag("canvas-host-handoff-reject").performClick()
            assertEquals(
                listOf<CanvasHostHandoffUiEvent>(
                    CanvasHostHandoffUiEvent.Accept(PROPOSAL_ID),
                    CanvasHostHandoffUiEvent.Reject(PROPOSAL_ID),
                ),
                events,
            )
            onNodeWithTag("canvas-host-handoff-cancel").assertDoesNotExist()
            onNodeWithTag("canvas-host-handoff-retry").assertDoesNotExist()
        }

    @Test
    fun `the source waits for consent and can cancel before commit`() =
        runComposeUiTest(effectContext = NoHandoffMotion) {
            val events = mutableListOf<CanvasHostHandoffUiEvent>()
            setContent { HandoffPanel(handoff(isSource = true), events::add) }
            onNodeWithText("Waiting for Mia to accept hosting.").assertIsDisplayed()
            onNodeWithTag("canvas-host-handoff-cancel").performClick()
            assertEquals(listOf<CanvasHostHandoffUiEvent>(CanvasHostHandoffUiEvent.Cancel(PROPOSAL_ID)), events)
            onNodeWithTag("canvas-host-handoff-accept").assertDoesNotExist()
            onNodeWithTag("canvas-host-handoff-reject").assertDoesNotExist()
            onNodeWithTag("canvas-host-handoff-retry").assertDoesNotExist()
        }

    @Test
    fun `another participant cannot accept hosting for the invited successor`() =
        runComposeUiTest(effectContext = NoHandoffMotion) {
            val events = mutableListOf<CanvasHostHandoffUiEvent>()
            setContent { HandoffPanel(handoff(), events::add) }
            onNodeWithText("Ved invited Mia to host this huddle.").assertIsDisplayed()
            onNodeWithTag("canvas-host-handoff-accept").assertDoesNotExist()
            onNodeWithTag("canvas-host-handoff-reject").assertDoesNotExist()
            onNodeWithTag("canvas-host-handoff-cancel").performClick()
            assertEquals(listOf<CanvasHostHandoffUiEvent>(CanvasHostHandoffUiEvent.Cancel(PROPOSAL_ID)), events)
        }

    @Test
    fun `a successor sees transfer stages and loses cancellation only once committing`() =
        runComposeUiTest(effectContext = NoHandoffMotion) {
            var state by mutableStateOf(handoff(isSuccessor = true).copy(stage = NearbyHostHandoffStage.QUIESCING))
            setContent { HandoffPanel(state) }
            onNodeWithText("Finishing shared changes…").assertIsDisplayed()
            onNodeWithTag("canvas-host-handoff-cancel").assertExists()
            onNodeWithTag("canvas-host-handoff-accept").assertDoesNotExist()

            runOnIdle { state = state.copy(stage = NearbyHostHandoffStage.PREPARING) }
            onNodeWithText("Preparing the canvas and checking stored photos and files…").assertIsDisplayed()
            onNodeWithTag("canvas-host-handoff-cancel").assertExists()
            runOnIdle { state = state.copy(stage = NearbyHostHandoffStage.READY) }
            onNodeWithText("Waiting for the current host to finish the transfer…").assertIsDisplayed()
            onNodeWithTag("canvas-host-handoff-cancel").assertExists()

            runOnIdle { state = state.copy(stage = NearbyHostHandoffStage.COMMITTING) }
            onNodeWithText("Connecting to the new host. Keep this app open.").assertIsDisplayed()
            onNodeWithText("Hosting is changing and the transfer can no longer be cancelled.").assertIsDisplayed()
            onNodeWithTag("canvas-host-handoff-cancel").assertDoesNotExist()
            onNodeWithTag("canvas-host-handoff-reject").assertDoesNotExist()
            onNodeWithTag("canvas-host-handoff-retry").assertDoesNotExist()
            onNodeWithText("Close").assertDoesNotExist()
        }

    @Test
    fun `a missing-file error retains the data preconditions and reset disclosure`() =
        runComposeUiTest(effectContext = NoHandoffMotion) {
            val failure = "A shared file is missing on the new host. Download it before trying again."
            setContent {
                HandoffPanel(handoff(isSource = true).copy(stage = NearbyHostHandoffStage.PREPARING, error = failure))
            }
            onNodeWithText("Canvas objects stay in place. Games restart and undo starts fresh.").assertIsDisplayed()
            onNodeWithText(
                "Photos and shared files must be available on the new host. Download missing files before trying again.",
            ).assertIsDisplayed()
            onNodeWithText(failure).assertIsDisplayed()
            onNodeWithTag("canvas-host-handoff-cancel").assertExists()
        }

    @Test
    fun `a committing source can retry the proposal without an unsafe cancel or dismissal`() =
        runComposeUiTest(effectContext = NoHandoffMotion) {
            val events = mutableListOf<CanvasHostHandoffUiEvent>()
            setContent { HandoffPanel(handoff(isSource = true).copy(stage = NearbyHostHandoffStage.COMMITTING), events::add) }
            onNodeWithTag("canvas-host-handoff-retry").performClick().performClick()
            assertEquals(
                listOf<CanvasHostHandoffUiEvent>(
                    CanvasHostHandoffUiEvent.Commit(PROPOSAL_ID),
                    CanvasHostHandoffUiEvent.Commit(PROPOSAL_ID),
                ),
                events,
            )
            onNodeWithTag("canvas-host-handoff-cancel").assertDoesNotExist()
            onNodeWithTag("canvas-host-handoff-reject").assertDoesNotExist()
            onNodeWithTag("canvas-host-handoff-accept").assertDoesNotExist()
            onNodeWithText("Close").assertDoesNotExist()
        }

    @Test
    fun `a replaced proposal updates the exact action identity`() =
        runComposeUiTest(effectContext = NoHandoffMotion) {
            val events = mutableListOf<CanvasHostHandoffUiEvent>()
            var state by mutableStateOf(handoff(isSource = true))
            setContent { HandoffPanel(state, events::add) }
            runOnIdle { state = state.copy(proposalId = "replacement-proposal") }
            onNodeWithTag("canvas-host-handoff-cancel").performClick()
            assertEquals(listOf<CanvasHostHandoffUiEvent>(CanvasHostHandoffUiEvent.Cancel("replacement-proposal")), events)
        }

    @Test
    fun `large text and a long failure retain the retry action in a short inspector`() =
        runComposeUiTest(effectContext = NoHandoffMotion) {
            val events = mutableListOf<CanvasHostHandoffUiEvent>()
            val state =
                handoff(isSource = true).copy(
                    stage = NearbyHostHandoffStage.COMMITTING,
                    error =
                        "The new host has not confirmed the transfer. Keep both apps open and retry this transfer " +
                            "to send the same committed change again.",
                )
            setContent {
                val density = LocalDensity.current.density
                CompositionLocalProvider(LocalDensity provides Density(density, fontScale = 2f)) {
                    HandoffPanel(state, events::add, Modifier.size(320.dp, 220.dp))
                }
            }
            onNodeWithTag("canvas-host-handoff-retry").performScrollTo().assertIsDisplayed().performClick()
            assertEquals(listOf<CanvasHostHandoffUiEvent>(CanvasHostHandoffUiEvent.Commit(PROPOSAL_ID)), events)
            onNodeWithTag("canvas-host-handoff-cancel").assertDoesNotExist()
        }

    @Composable
    private fun HandoffPanel(
        state: NearbyHostHandoffState,
        onEvent: (CanvasHostHandoffUiEvent) -> Unit = {},
        modifier: Modifier = Modifier.size(360.dp, 600.dp),
    ) {
        AppTheme {
            HuddleTheme {
                CanvasGlassScene {
                    CanvasInspector(modifier) { CanvasHostHandoffPanel(state, "Ved", "Mia", onEvent) }
                }
            }
        }
    }

    private fun handoff(
        isSource: Boolean = false,
        isSuccessor: Boolean = false,
    ) = NearbyHostHandoffState(
        proposalId = PROPOSAL_ID,
        sourceActivityId = "old-room",
        targetActivityId = "new-room",
        sourceHostProfileId = "ved",
        successorProfileId = "mia",
        stage = NearbyHostHandoffStage.OFFERED,
        isSourceHost = isSource,
        isSuccessor = isSuccessor,
    )

    private object NoHandoffMotion : MotionDurationScale {
        override val scaleFactor = 0f
    }

    private companion object {
        const val PROPOSAL_ID = "test-handoff"
    }
}
