package com.kotlinfoundation.koko.canvas

import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.MotionDurationScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.v2.runComposeUiTest
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import com.kotlinfoundation.koko.designsystem.theme.AppTheme
import com.kotlinfoundation.koko.presentation.components.canvas.CanvasFileActionCard
import com.kotlinfoundation.koko.presentation.components.canvas.CanvasGlassScene
import com.kotlinfoundation.koko.presentation.components.huddle.HuddleTheme
import com.kotlinfoundation.koko.presentation.screens.canvasworkspace.CanvasFileActionKind
import com.kotlinfoundation.koko.presentation.screens.canvasworkspace.CanvasFileActionStage
import com.kotlinfoundation.koko.presentation.screens.canvasworkspace.CanvasFileActionUiState
import com.kotlinfoundation.koko.presentation.screens.canvasworkspace.CanvasWorkspaceUiEvent
import kotlin.test.Test
import kotlin.test.assertEquals

@OptIn(ExperimentalTestApi::class)
class CanvasTransferProgressUiTest {
    @Test
    fun `measured receive pause and verification stages retain truthful byte counts`() =
        runComposeUiTest(effectContext = NoTransferMotion) {
            var action by mutableStateOf(receiving())
            setContent { ProgressCard(action) }
            onNodeWithText("Receiving file…").assertIsDisplayed()
            onNodeWithText("1.0 MiB of 4.0 MiB").assertIsDisplayed()
            onNodeWithTag("canvas-file-transfer-progress").assert(progress(0.25f))

            runOnIdle { action = action.copy(stage = CanvasFileActionStage.PAUSED) }
            onNodeWithText("Paused. Reconnect to the huddle to continue.").assertIsDisplayed()
            onNodeWithText("1.0 MiB of 4.0 MiB").assertIsDisplayed()
            onNodeWithTag("canvas-file-transfer-progress").assert(progress(0.25f))

            runOnIdle { action = action.copy(stage = CanvasFileActionStage.VERIFYING, receivedBytes = requireNotNull(action.totalBytes)) }
            onNodeWithText("Checking file…").assertIsDisplayed()
            onNodeWithText("4.0 MiB of 4.0 MiB").assertIsDisplayed()
            onNodeWithTag("canvas-file-transfer-progress").assert(progress(1f))
            onNodeWithText("Download requested.").assertDoesNotExist()
        }

    @Test
    fun `cancel identifies the actual in-flight file action`() =
        runComposeUiTest(effectContext = NoTransferMotion) {
            val events = mutableListOf<CanvasWorkspaceUiEvent>()
            setContent { ProgressCard(receiving().copy(id = 773, canCancel = true), events::add) }
            onNodeWithText("Cancel").performClick()
            assertEquals(listOf<CanvasWorkspaceUiEvent>(CanvasWorkspaceUiEvent.CancelFileAction(773)), events)
            onNodeWithText("Try again").assertDoesNotExist()
            onNodeWithText("Close").assertDoesNotExist()
        }

    @Test
    fun `waiting for host storage shows availability reason instead of a misleading reconnect instruction`() =
        runComposeUiTest(effectContext = NoTransferMotion) {
            val reason = "This media is not stored on the host device. Ask its owner to share it again."
            setContent {
                ProgressCard(receiving().copy(stage = CanvasFileActionStage.PAUSED, receivedBytes = 0, error = reason))
            }
            onNodeWithText(reason).assertIsDisplayed()
            onNodeWithText("Paused. Reconnect to the huddle to continue.").assertDoesNotExist()
            onNodeWithText("0 B of 4.0 MiB").assertIsDisplayed()
            onNodeWithTag("canvas-file-transfer-progress").assert(progress(0f))
        }

    @Test
    fun `verified bytes do not imply an external save has already succeeded`() =
        runComposeUiTest(effectContext = NoTransferMotion) {
            setContent {
                ProgressCard(receiving().copy(stage = CanvasFileActionStage.VERIFYING, receivedBytes = 4 * MEBIBYTE))
            }
            onNodeWithText("Checking file…").assertIsDisplayed()
            onNodeWithText("Download requested.").assertDoesNotExist()
            onNodeWithText("Close").assertDoesNotExist()
            onNodeWithTag("canvas-file-transfer-progress").assert(progress(1f))
        }

    @Test
    fun `a long paused reason keeps cancel reachable on a short screen with large text`() =
        runComposeUiTest(effectContext = NoTransferMotion) {
            val events = mutableListOf<CanvasWorkspaceUiEvent>()
            val action =
                receiving().copy(
                    id = 118,
                    stage = CanvasFileActionStage.PAUSED,
                    error =
                        "This media is not stored on the host device. Ask its owner to share it again. " +
                            "Your download will continue when the original file is available in this huddle.",
                    canCancel = true,
                )
            setContent {
                val density = LocalDensity.current.density
                CompositionLocalProvider(LocalDensity provides Density(density, fontScale = 2f)) {
                    ProgressCard(action, events::add, Modifier.size(320.dp, 180.dp))
                }
            }
            onNodeWithTag("canvas-file-action-message").assertExists()
            onNodeWithText("Paused. Reconnect to the huddle to continue.").assertDoesNotExist()
            onNodeWithText("Cancel").performScrollTo().assertIsDisplayed().performClick()
            assertEquals(listOf<CanvasWorkspaceUiEvent>(CanvasWorkspaceUiEvent.CancelFileAction(118)), events)
        }

    @Composable
    private fun ProgressCard(
        action: CanvasFileActionUiState,
        onEvent: (CanvasWorkspaceUiEvent) -> Unit = {},
        modifier: Modifier = Modifier.width(320.dp),
    ) {
        AppTheme {
            HuddleTheme { CanvasGlassScene { CanvasFileActionCard(action, onEvent, modifier) } }
        }
    }

    private fun receiving() =
        CanvasFileActionUiState(
            id = 42,
            kind = CanvasFileActionKind.DOWNLOAD,
            stage = CanvasFileActionStage.RECEIVING,
            fileName = "Weekend.zip",
            receivedBytes = MEBIBYTE,
            totalBytes = 4 * MEBIBYTE,
        )

    private fun progress(value: Float): SemanticsMatcher =
        SemanticsMatcher.expectValue(SemanticsProperties.ProgressBarRangeInfo, ProgressBarRangeInfo(value, 0f..1f, 0))

    private object NoTransferMotion : MotionDurationScale {
        override val scaleFactor = 0f
    }

    private companion object {
        const val MEBIBYTE = 1024 * 1024
    }
}
