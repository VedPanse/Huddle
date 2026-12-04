package com.kotlinfoundation.koko.canvas

import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.v2.runSkikoComposeUiTest
import com.kotlinfoundation.koko.presentation.screens.canvasworkspace.CanvasWorkspaceScreen
import com.kotlinfoundation.koko.presentation.screens.canvasworkspace.CanvasWorkspaceUiState
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

@OptIn(ExperimentalTestApi::class)
class CanvasSafeAreaTest {
    @Test
    fun boardFillsWindowWhileControlsRespectSystemBars() =
        runSkikoComposeUiTest(size = Size(390f, 844f)) {
            setContent {
                CanvasWorkspaceScreen(
                    CanvasWorkspaceUiState(),
                    onUiEvent = {},
                    safeInsets = WindowInsets(left = 12, top = 58, right = 12, bottom = 34),
                )
            }
            val board = onNodeWithTag("huddle_canvas").fetchSemanticsNode().boundsInRoot
            assertEquals(Rect(0f, 0f, 390f, 844f), board)
            val title = onNodeWithTag("canvas-board-menu").fetchSemanticsNode().boundsInRoot
            val tray = onNodeWithTag("canvas-dock").fetchSemanticsNode().boundsInRoot
            assertTrue(title.top >= 58f)
            assertTrue(tray.bottom <= board.bottom - 34f)
            assertTrue(tray.left >= 12f && tray.right <= board.right - 12f)
        }
}
