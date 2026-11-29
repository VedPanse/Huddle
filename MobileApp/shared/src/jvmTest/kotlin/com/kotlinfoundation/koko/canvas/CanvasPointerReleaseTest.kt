package com.kotlinfoundation.koko.canvas

import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.v2.runComposeUiTest
import com.kotlinfoundation.koko.domain.model.canvas.CanvasCommand
import com.kotlinfoundation.koko.domain.model.canvas.CanvasContent
import com.kotlinfoundation.koko.presentation.components.canvas.CanvasEditorController
import com.kotlinfoundation.koko.presentation.screens.canvasworkspace.CanvasWorkspaceEffect
import com.kotlinfoundation.koko.presentation.screens.canvasworkspace.CanvasWorkspaceScreen
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertTrue

@OptIn(ExperimentalTestApi::class)
class CanvasPointerReleaseTest {
    @Test
    fun `a fast stroke retains its release position without an intermediate move callback`() =
        runComposeUiTest {
            val effects = mutableListOf<CanvasWorkspaceEffect>()
            val editor = CanvasEditorController(effects::add)
            setContent {
                val state by editor.uiState.collectAsState()
                CanvasWorkspaceScreen(state, editor::onUiEvent)
            }
            onNodeWithTag("huddle_canvas").performTouchInput {
                down(Offset(width * .3f, height * .45f))
                updatePointerTo(0, Offset(width * .6f, height * .5f))
                up()
            }
            runOnIdle {
                val command = assertIs<CanvasCommand.Add>(effects.filterIsInstance<CanvasWorkspaceEffect.Commit>().single().command)
                val ink = assertIs<CanvasContent.Ink>(command.element.content)
                assertEquals(2, ink.points.size)
                assertTrue(command.element.bounds.width > 100.0)
                assertEquals(1.0, ink.points.last().x, .001)
            }
        }
}
