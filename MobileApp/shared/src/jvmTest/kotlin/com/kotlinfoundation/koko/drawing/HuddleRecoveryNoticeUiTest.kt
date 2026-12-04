package com.kotlinfoundation.koko.drawing

import androidx.compose.foundation.layout.size
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.assertHeightIsEqualTo
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.v2.runComposeUiTest
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import com.kotlinfoundation.koko.designsystem.theme.AppTheme
import com.kotlinfoundation.koko.domain.model.PeerProfile
import com.kotlinfoundation.koko.domain.model.nearby.NearbyPeopleState
import com.kotlinfoundation.koko.presentation.components.alerts.HuddleAlertResult
import com.kotlinfoundation.koko.presentation.components.alerts.HuddleSystemAlertPresenter
import com.kotlinfoundation.koko.presentation.components.alerts.LocalHuddleSystemAlertPresenter
import com.kotlinfoundation.koko.presentation.screens.huddle.HuddleScreen
import com.kotlinfoundation.koko.presentation.screens.huddle.HuddleStage
import com.kotlinfoundation.koko.presentation.screens.huddle.HuddleUiEvent
import com.kotlinfoundation.koko.presentation.screens.huddle.HuddleUiState
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.awaitCancellation
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** Required approval is modal once per episode; ordinary recovery remains a compact blue-action notice. */
@OptIn(ExperimentalTestApi::class)
class HuddleRecoveryNoticeUiTest {
    @Test
    fun `a permission alert closes before settings and does not reopen for the same failure`() =
        runComposeUiTest {
            var settings = 0
            var state by mutableStateOf(state("Allow Bluetooth for Huddle in Settings."))
            setContent { AppTheme { HuddleScreen(state, {}, onOpenNetworkSettings = { settings++ }) } }
            onNodeWithTag("huddle-blocking-alert").assertIsDisplayed()
            onNodeWithTag("huddle-recovery-notice").assertDoesNotExist()
            onNodeWithTag("huddle-blocking-primary").performClick()
            assertEquals(1, settings)
            onNodeWithTag("huddle-blocking-alert").assertDoesNotExist()
            onNodeWithTag("huddle-recovery-notice").assertIsDisplayed()
            runOnIdle { state = state.copy(displayName = "Another display value") }
            onNodeWithTag("huddle-blocking-alert").assertDoesNotExist()
            runOnIdle { state = state.copy(nearby = state.nearby!!.copy(error = null)) }
            onNodeWithTag("huddle-recovery-notice").assertDoesNotExist()
            runOnIdle { state = state.copy(nearby = state.nearby!!.copy(error = "Allow Bluetooth for Huddle in Settings.")) }
            onNodeWithTag("huddle-blocking-alert").assertIsDisplayed()
        }

    @Test
    fun `not now preserves explicit permission recovery instead of reopening the alert`() =
        runComposeUiTest {
            var requests = 0
            var settings = 0
            setContent {
                AppTheme {
                    HuddleScreen(
                        state(null),
                        {},
                        needsNetworkPermission = true,
                        onRequestNetworkPermission = { requests++ },
                        onOpenNetworkSettings = { settings++ },
                    )
                }
            }
            onNodeWithTag("huddle-blocking-secondary").performClick()
            onNodeWithTag("huddle-blocking-alert").assertDoesNotExist()
            onNodeWithTag("huddle-recovery-primary").performClick()
            assertEquals(1, requests)
            onNodeWithText("Open settings").performClick()
            assertEquals(1, settings)
            onNodeWithTag("huddle-blocking-alert").assertDoesNotExist()
        }

    @Test
    fun `a connection failure stays inline with one blue retry and respects disabled work`() =
        runComposeUiTest {
            val events = mutableListOf<HuddleUiEvent>()
            var state by mutableStateOf(state("Bluetooth connection failed.").copy(isWorking = true))
            setContent { AppTheme { HuddleScreen(state, events::add) } }
            onNodeWithTag("huddle-blocking-alert").assertDoesNotExist()
            onNodeWithText("Huddle needs a moment").assertIsDisplayed()
            onNodeWithTag("huddle-recovery-primary").assertIsNotEnabled()
            onNodeWithText("Open settings").assertDoesNotExist()
            runOnIdle { state = state.copy(isWorking = false) }
            onNodeWithTag("huddle-recovery-primary-pill", useUnmergedTree = true).assertHeightIsEqualTo(32.dp)
            onNodeWithTag("huddle-recovery-primary").assertHeightIsAtLeast(48.dp).performClick()
            assertEquals(listOf<HuddleUiEvent>(HuddleUiEvent.StartDiscovery), events)
        }

    @Test
    fun `automatic search recovery is explained once and retry now bypasses the delay`() =
        runComposeUiTest {
            val events = mutableListOf<HuddleUiEvent>()
            val state = state("Nearby discovery stopped.")
            setContent { AppTheme { HuddleScreen(state.copy(nearby = state.nearby!!.copy(isRestartingDiscovery = true)), events::add) } }
            onNodeWithText("Resuming nearby search").assertIsDisplayed()
            onNodeWithText("Huddle will try again automatically. Keep the app open.").assertIsDisplayed()
            onNodeWithText("Discovery needs attention").assertDoesNotExist()
            onNodeWithTag("nearby-searching-indicator").assertDoesNotExist()
            onNodeWithText("Retry now").performClick()
            assertEquals(listOf<HuddleUiEvent>(HuddleUiEvent.StartDiscovery), events)
        }

    @Test
    fun `an unrelated failure cannot offer to restart a healthy search`() =
        runComposeUiTest {
            mainClock.autoAdvance = false
            val state = state("Invitation connection failed.")
            setContent { AppTheme { HuddleScreen(state.copy(nearby = state.nearby!!.copy(isDiscovering = true)), {}) } }
            onNodeWithTag("nearby-searching-indicator").assertIsDisplayed()
            onNodeWithTag("huddle-recovery-primary").assertDoesNotExist()
            onNodeWithText("Discovery needs attention").assertDoesNotExist()
        }

    @Test
    fun `a terminal adapter failure asks for an app restart without a useless retry`() =
        runComposeUiTest {
            val state = state("The native nearby session was closed.")
            setContent { AppTheme { HuddleScreen(state.copy(nearby = state.nearby!!.copy(canRestartDiscovery = false)), {}) } }
            onNodeWithText("Nearby search stopped").assertIsDisplayed()
            onNodeWithText("Close and reopen Huddle to restart nearby search.").assertIsDisplayed()
            onNodeWithTag("huddle-recovery-primary").assertDoesNotExist()
            onNodeWithTag("nearby-searching-indicator").assertDoesNotExist()
        }

    @Test
    fun `a narrow large text notice keeps the button inside its surface`() =
        runComposeUiTest {
            setContent {
                CompositionLocalProvider(LocalDensity provides Density(1f, fontScale = 1.3f)) {
                    AppTheme { HuddleScreen(state("Bluetooth connection failed."), {}, Modifier.size(320.dp, 700.dp)) }
                }
            }
            val card = onNodeWithTag("huddle-recovery-notice").assertIsDisplayed().fetchSemanticsNode().boundsInRoot
            val action = onNodeWithTag("huddle-recovery-primary").assertIsDisplayed().fetchSemanticsNode().boundsInRoot
            assertTrue(action.left >= card.left && action.right <= card.right)
            assertTrue(action.bottom <= card.bottom)
        }

    @Test
    fun `a native alert is presented only once across unrelated state updates`() =
        runComposeUiTest {
            var presentations = 0
            var state by mutableStateOf(state("Allow Bluetooth for Huddle in Settings."))
            val answer = CompletableDeferred<HuddleAlertResult>()
            val presenter =
                HuddleSystemAlertPresenter {
                    presentations++
                    answer.await()
                }
            setContent {
                CompositionLocalProvider(LocalHuddleSystemAlertPresenter provides presenter) {
                    AppTheme { HuddleScreen(state, {}) }
                }
            }
            runOnIdle {
                assertEquals(1, presentations)
                state = state.copy(displayName = "Updated")
            }
            runOnIdle {
                assertEquals(1, presentations)
                answer.complete(HuddleAlertResult.SECONDARY)
            }
            onNodeWithTag("huddle-recovery-notice").assertIsDisplayed()
            runOnIdle { state = state.copy(isWorking = true) }
            runOnIdle { assertEquals(1, presentations) }
        }

    @Test
    fun `resolving the blocker cancels its owned native alert`() =
        runComposeUiTest {
            var cancellations = 0
            var state by mutableStateOf(state("Allow Bluetooth for Huddle in Settings."))
            val presenter =
                HuddleSystemAlertPresenter {
                    try {
                        awaitCancellation()
                    } finally {
                        cancellations++
                    }
                }
            setContent {
                CompositionLocalProvider(LocalHuddleSystemAlertPresenter provides presenter) {
                    AppTheme { HuddleScreen(state, {}) }
                }
            }
            runOnIdle { state = state.copy(nearby = state.nearby!!.copy(error = null)) }
            runOnIdle { assertEquals(1, cancellations) }
            onNodeWithTag("huddle-recovery-notice").assertDoesNotExist()
        }

    private fun state(error: String?) =
        HuddleUiState(
            stage = HuddleStage.NEARBY,
            nearby = NearbyPeopleState(profile = PeerProfile("local", "Ved"), isLoadingProfile = false, error = error),
        )
}
