package com.kotlinfoundation.koko.canvas

import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.v2.runComposeUiTest
import com.kotlinfoundation.koko.domain.model.nearby.HuddleTextMessage
import com.kotlinfoundation.koko.presentation.components.canvas.CanvasEditorController
import com.kotlinfoundation.koko.presentation.screens.canvasworkspace.CanvasPanel
import com.kotlinfoundation.koko.presentation.screens.canvasworkspace.CanvasWorkspaceScreen
import com.kotlinfoundation.koko.presentation.screens.canvasworkspace.CanvasWorkspaceSharedState
import com.kotlinfoundation.koko.presentation.screens.canvasworkspace.CanvasWorkspaceUiEvent
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull

@OptIn(ExperimentalTestApi::class)
class CanvasMessagesTest {
    private val live =
        CanvasWorkspaceSharedState(
            isConnected = true,
            messageActivityId = "admitted",
            messages = listOf(HuddleTextMessage("m1", "peer", "River", "Look at the blue line")),
        )

    @Test
    fun peopleMenuOpensHistoryAndComposer() =
        runComposeUiTest {
            val editor = CanvasEditorController()
            editor.updateShared(live)
            var sent: String? = null
            setContent {
                val state by editor.uiState.collectAsState()
                CanvasWorkspaceScreen(state, { event ->
                    if (event == CanvasWorkspaceUiEvent.SendMessage) sent = editor.beginMessage()?.text else editor.onUiEvent(event)
                })
            }
            onNodeWithTag("canvas-panel-people").performClick()
            onNodeWithTag("canvas-open-messages").performClick()
            onNodeWithText("River").assertIsDisplayed()
            onNodeWithText("Look at the blue line").assertIsDisplayed()
            onNodeWithContentDescription("Send").assertIsNotEnabled()
            onNodeWithTag("canvas-message-input").performTextInput("Ready to draw")
            onNodeWithContentDescription("Send").performClick()
            runOnIdle { assertEquals("Ready to draw", sent) }
        }

    @Test
    fun unreadMessagesExcludeSelfAndStayReadAfterClosingChat() {
        val editor = CanvasEditorController()
        val messages = (1..12).map { HuddleTextMessage("m$it", "peer", "River", "Hello") }
        val shared = live.copy(messages = messages + HuddleTextMessage("mine", live.userId, "Me", "Hi"))
        editor.updateShared(shared)
        assertEquals(12, editor.uiState.value.unreadMessageCount)
        val toggle = CanvasWorkspaceUiEvent.PanelSelected(CanvasPanel.MESSAGES)
        editor.onUiEvent(toggle)
        val next = shared.copy(messages = shared.messages + HuddleTextMessage("new", "peer", "River", "Hi"))
        editor.updateShared(next)
        editor.onUiEvent(toggle)
        assertEquals(0, editor.uiState.value.unreadMessageCount)
        editor.updateShared(next.copy(messages = next.messages + HuddleTextMessage("later", "peer", "River", "Hey")))
        assertEquals(1, editor.uiState.value.unreadMessageCount)
    }

    @Test
    fun failedSendRetainsDraftAndCannotClearAnotherSessionsMessage() {
        val editor = CanvasEditorController()
        val open = CanvasWorkspaceUiEvent.PanelSelected(CanvasPanel.MESSAGES)
        editor.updateShared(live)
        editor.onUiEvent(open)
        editor.onUiEvent(CanvasWorkspaceUiEvent.MessageChanged("hello"))
        val pending = assertNotNull(editor.beginMessage())
        assertNull(editor.beginMessage())
        editor.finishMessage(pending, delivered = false)
        assertEquals("hello", editor.uiState.value.messageDraft.text)
        val retry = assertNotNull(editor.beginMessage())
        editor.updateShared(live.copy(messageActivityId = "other"))
        assertEquals(CanvasPanel.NONE, editor.uiState.value.panel)
        editor.onUiEvent(open)
        editor.onUiEvent(CanvasWorkspaceUiEvent.MessageChanged("new huddle"))
        editor.finishMessage(retry, delivered = true)
        assertEquals("new huddle", editor.uiState.value.messageDraft.text)
        assertFalse(editor.uiState.value.messageDraft.failed)
        editor.updateShared(CanvasWorkspaceSharedState())
        editor.onUiEvent(open)
        assertEquals(CanvasPanel.NONE, editor.uiState.value.panel)
        assertEquals("", editor.uiState.value.messageDraft.text)
    }
}
