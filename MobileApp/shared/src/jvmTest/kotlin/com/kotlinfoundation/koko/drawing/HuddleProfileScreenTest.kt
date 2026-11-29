package com.kotlinfoundation.koko.drawing

import androidx.compose.ui.input.key.Key
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.test.v2.runComposeUiTest
import com.kotlinfoundation.koko.designsystem.theme.AppTheme
import com.kotlinfoundation.koko.presentation.components.huddle.HuddleTheme
import com.kotlinfoundation.koko.presentation.screens.huddleprofile.HuddleProfileScreen
import com.kotlinfoundation.koko.presentation.screens.huddleprofile.HuddleProfileUiEvent
import com.kotlinfoundation.koko.presentation.screens.huddleprofile.HuddleProfileUiState
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

@OptIn(ExperimentalTestApi::class)
class HuddleProfileScreenTest {
    @Test
    fun `first profile requires a name and cannot dismiss setup with Escape`() =
        runComposeUiTest {
            val events = mutableListOf<HuddleProfileUiEvent>()
            setContent { AppTheme { HuddleTheme { HuddleProfileScreen(HuddleProfileUiState(), events::add) } } }

            onNodeWithText("Save profile").performScrollTo().assertIsNotEnabled()
            onNodeWithText("Cancel").assertDoesNotExist()
            onNodeWithTag("huddle-profile-page").performKeyInput { pressKey(Key.Escape) }
            assertTrue(events.isEmpty())
        }

    @Test
    fun `existing profile page can cancel using its action or Escape`() =
        runComposeUiTest {
            val events = mutableListOf<HuddleProfileUiEvent>()
            val state = HuddleProfileUiState(displayName = "Ved", canDismiss = true)
            setContent { AppTheme { HuddleTheme { HuddleProfileScreen(state, events::add) } } }

            onNodeWithText("Cancel").performScrollTo().assertIsEnabled().performClick()
            onNodeWithTag("huddle-profile-page").performKeyInput { pressKey(Key.Escape) }
            assertEquals(listOf<HuddleProfileUiEvent>(HuddleProfileUiEvent.Back, HuddleProfileUiEvent.Back), events)
        }

    @Test
    fun `saving profile prevents conflicting edits and navigation`() =
        runComposeUiTest {
            val events = mutableListOf<HuddleProfileUiEvent>()
            val state = HuddleProfileUiState(displayName = "Ved", canDismiss = true, isWorking = true)
            setContent { AppTheme { HuddleTheme { HuddleProfileScreen(state, events::add) } } }

            onNodeWithText("Save profile").performScrollTo().assertIsNotEnabled()
            onNodeWithText("Cancel").performScrollTo().assertIsNotEnabled()
            onNodeWithContentDescription("Lava").assertIsNotEnabled()
            onNodeWithTag("huddle-profile-page").performKeyInput { pressKey(Key.Escape) }
            assertTrue(events.isEmpty())
        }
}
