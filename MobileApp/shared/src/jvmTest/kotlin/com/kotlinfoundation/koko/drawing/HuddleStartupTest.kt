package com.kotlinfoundation.koko.drawing

import androidx.compose.material3.Text
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.MotionDurationScale
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.runComposeUiTest
import com.kotlinfoundation.koko.designsystem.theme.AppTheme
import com.kotlinfoundation.koko.root.HuddleStartup
import kotlin.test.Test

/** Checks the common startup gate rather than any platform wrapper. */
@OptIn(ExperimentalTestApi::class)
class HuddleStartupTest {
    @Test
    fun `wordmark is visible during startup and content appears after one playback`() =
        runComposeUiTest {
            mainClock.autoAdvance = false
            val label = mutableStateOf("Ready")
            setContent { AppTheme { HuddleStartup { Text(label.value) } } }

            onNodeWithText("Huddle").assertExists()
            onNodeWithText("Ready").assertDoesNotExist()
            mainClock.advanceTimeBy(1800)
            onNodeWithText("Huddle").assertExists()
            onNodeWithText("Ready").assertDoesNotExist()
            mainClock.advanceTimeBy(1000)
            onNodeWithText("Ready").assertExists()
            onNodeWithText("Huddle").assertDoesNotExist()

            runOnIdle { label.value = "Still ready" }
            mainClock.advanceTimeByFrame()
            onNodeWithText("Still ready").assertExists()
            onNodeWithText("Huddle").assertDoesNotExist()
        }

    @Test
    fun `reduced motion reveals content after a short still hold`() =
        runComposeUiTest(effectContext = NoMotion) {
            mainClock.autoAdvance = false
            setContent { AppTheme { HuddleStartup { Text("Ready") } } }

            onNodeWithText("Huddle").assertExists()
            mainClock.advanceTimeBy(600)
            onNodeWithText("Ready").assertExists()
            onNodeWithText("Huddle").assertDoesNotExist()
        }

    private object NoMotion : MotionDurationScale {
        override val scaleFactor = 0f
    }
}
