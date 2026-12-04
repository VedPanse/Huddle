package com.kotlinfoundation.koko.canvas

import androidx.compose.ui.geometry.Size
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.v2.runSkikoComposeUiTest
import com.kotlinfoundation.koko.domain.model.canvas.CanvasBounds
import com.kotlinfoundation.koko.domain.model.canvas.CanvasContent
import com.kotlinfoundation.koko.domain.model.canvas.CanvasDocument
import com.kotlinfoundation.koko.domain.model.canvas.CanvasElement
import com.kotlinfoundation.koko.presentation.components.canvas.CanvasColors
import com.kotlinfoundation.koko.presentation.components.huddle.HuddleTheme
import com.kotlinfoundation.koko.presentation.screens.canvasworkspace.CanvasWorkspaceSharedState
import com.kotlinfoundation.koko.presentation.screens.canvasworkspace.CanvasWorkspaceUiEvent
import com.kotlinfoundation.koko.presentation.screens.canvasworkspace.CanvasWorkspaceUiState
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

@OptIn(ExperimentalTestApi::class)
class CanvasColorMixerTest {
    @Test
    fun `custom selection color starts from the object and only Done submits a change`() =
        runSkikoComposeUiTest(size = Size(820f, 960f)) {
            val events = mutableListOf<CanvasWorkspaceUiEvent>()
            val element = CanvasElement("word", "host", CanvasBounds(0.0, 0.0, 120.0, 40.0), CanvasContent.Text("Word", 0xFF010203))
            val state =
                CanvasWorkspaceUiState(
                    shared = CanvasWorkspaceSharedState(document = CanvasDocument(elements = listOf(element)), isConnected = true),
                    selection = setOf(element.id),
                )
            setContent { HuddleTheme { CanvasColors(state, events::add, compact = true) } }
            onNodeWithContentDescription("Custom color").performClick()
            onNodeWithContentDescription("Red").performSemanticsAction(SemanticsActions.SetProgress) { it(0.5f) }
            onNodeWithText("Cancel").performClick()
            runOnIdle { assertTrue(events.isEmpty()) }

            onNodeWithContentDescription("Custom color").performClick()
            onNodeWithContentDescription("Red").performSemanticsAction(SemanticsActions.SetProgress) { it(119f / 255f) }
            onNodeWithText("Done").performClick()
            runOnIdle {
                assertEquals(listOf<CanvasWorkspaceUiEvent>(CanvasWorkspaceUiEvent.ColorSelected(0xFF770203)), events)
            }
        }
}
