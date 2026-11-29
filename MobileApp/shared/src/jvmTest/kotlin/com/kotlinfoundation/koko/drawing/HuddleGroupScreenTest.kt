package com.kotlinfoundation.koko.drawing

import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.v2.runComposeUiTest
import com.kotlinfoundation.koko.designsystem.theme.AppTheme
import com.kotlinfoundation.koko.domain.model.CanvasSavedWorkKind
import com.kotlinfoundation.koko.domain.model.CanvasSavedWorkSummary
import com.kotlinfoundation.koko.domain.model.PeerProfile
import com.kotlinfoundation.koko.domain.model.drawing.Participant
import com.kotlinfoundation.koko.presentation.components.huddle.HuddleTheme
import com.kotlinfoundation.koko.presentation.screens.huddle.HuddleScreen
import com.kotlinfoundation.koko.presentation.screens.huddle.HuddleStage
import com.kotlinfoundation.koko.presentation.screens.huddle.HuddleUiState
import com.kotlinfoundation.koko.presentation.screens.huddlegroup.HuddleGroupScreen
import com.kotlinfoundation.koko.presentation.screens.huddlegroup.HuddleGroupUiEvent
import com.kotlinfoundation.koko.presentation.screens.huddlegroup.HuddleGroupUiState
import kotlin.test.Test
import kotlin.test.assertEquals

@OptIn(ExperimentalTestApi::class)
class HuddleGroupScreenTest {
    @Test
    fun `new and restart remain explicit actions on a full page`() =
        runComposeUiTest {
            val events = mutableListOf<HuddleGroupUiEvent>()
            setContent { AppTheme { HuddleTheme { HuddleGroupScreen(state(), events::add) } } }

            onNodeWithTag("huddle-group-page").assertIsDisplayed()
            onNodeWithTag("group-new-huddle").performClick()
            onNodeWithTag("group-restart-yesterday").performScrollTo().performClick()
            assertEquals(listOf<HuddleGroupUiEvent>(HuddleGroupUiEvent.StartNew, HuddleGroupUiEvent.Restart("yesterday")), events)
        }

    @Test
    fun `a starting or unavailable group cannot create competing sessions`() =
        runComposeUiTest {
            setContent { AppTheme { HuddleTheme { HuddleGroupScreen(state().copy(isStarting = true), {}) } } }

            onNodeWithTag("group-new-huddle").assertIsNotEnabled()
            onNodeWithTag("group-restart-yesterday").performScrollTo().assertIsNotEnabled()
            onNodeWithText("Change people").performScrollTo().assertIsNotEnabled()
        }

    @Test
    fun `group routing does not render nearby controls behind its page`() =
        runComposeUiTest {
            setContent { AppTheme { HuddleScreen(HuddleUiState(stage = HuddleStage.GROUP, group = state()), {}) } }

            onNodeWithText("Huddles together").assertIsDisplayed()
            onNodeWithText("NEARBY").assertDoesNotExist()
            onNodeWithText("Edit your profile").assertDoesNotExist()
            onNodeWithText("Your people, right here.").assertDoesNotExist()
        }

    private fun state() =
        HuddleGroupUiState(
            people = listOf(PeerProfile("self", "Ved"), PeerProfile("alex", "Alex")),
            history =
                listOf(
                    CanvasSavedWorkSummary(
                        "yesterday",
                        "Yesterday's ideas",
                        CanvasSavedWorkKind.HUDDLE,
                        "self",
                        listOf(Participant("self", "Ved"), Participant("alex", "Alex")),
                        1,
                        0,
                        100,
                    ),
                ),
            canStart = true,
        )
}
