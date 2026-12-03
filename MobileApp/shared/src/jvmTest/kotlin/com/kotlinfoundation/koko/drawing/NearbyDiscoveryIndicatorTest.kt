package com.kotlinfoundation.koko.drawing

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.v2.runComposeUiTest
import com.kotlinfoundation.koko.designsystem.theme.AppTheme
import com.kotlinfoundation.koko.presentation.components.huddle.HuddleTheme
import com.kotlinfoundation.koko.presentation.components.huddle.NearbyDiscoveryIndicator
import com.kotlinfoundation.koko.presentation.screens.huddle.HuddleUiEvent
import com.kotlinfoundation.koko.presentation.screens.huddle.NearbyDiscoveryStatus
import kotlin.test.Test
import kotlin.test.assertEquals

@OptIn(ExperimentalTestApi::class)
class NearbyDiscoveryIndicatorTest {
    @Test
    fun `discovery failure removes the searching animation and paused discovery offers an explicit restart`() =
        runComposeUiTest {
            mainClock.autoAdvance = false
            var status by mutableStateOf(NearbyDiscoveryStatus.SEARCHING)
            val events = mutableListOf<HuddleUiEvent>()
            setContent {
                AppTheme { HuddleTheme { NearbyDiscoveryIndicator(status, events::add, enabled = true) } }
            }
            onNodeWithTag("nearby-searching-indicator").assertIsDisplayed()
            onNodeWithTag("nearby-search-again").assertDoesNotExist()
            onNodeWithText("Search again").assertDoesNotExist()
            onNodeWithTag("nearby-start-searching").assertDoesNotExist()
            assertEquals(emptyList(), events)
            runOnIdle { status = NearbyDiscoveryStatus.HIDDEN }
            mainClock.advanceTimeByFrame()
            onNodeWithTag("nearby-searching-indicator").assertDoesNotExist()
            onNodeWithText("Discovery needs attention").assertDoesNotExist()
            onNodeWithTag("nearby-discovery-status").assertDoesNotExist()
            runOnIdle { status = NearbyDiscoveryStatus.PAUSED }
            mainClock.advanceTimeByFrame()
            onNodeWithTag("nearby-start-searching").assertIsDisplayed().performClick()
            assertEquals(listOf<HuddleUiEvent>(HuddleUiEvent.StartDiscovery), events)
        }

    @Test
    fun `a busy scene cannot restart discovery and hidden status exposes no misleading progress`() =
        runComposeUiTest {
            var status by mutableStateOf(NearbyDiscoveryStatus.PAUSED)
            setContent {
                AppTheme { HuddleTheme { NearbyDiscoveryIndicator(status, {}, enabled = false) } }
            }
            onNodeWithTag("nearby-start-searching").assertIsNotEnabled()
            runOnIdle { status = NearbyDiscoveryStatus.SEARCHING }
            onNodeWithTag("nearby-search-again").assertDoesNotExist()
            runOnIdle { status = NearbyDiscoveryStatus.HIDDEN }
            onNodeWithTag("nearby-discovery-status").assertDoesNotExist()
        }
}
