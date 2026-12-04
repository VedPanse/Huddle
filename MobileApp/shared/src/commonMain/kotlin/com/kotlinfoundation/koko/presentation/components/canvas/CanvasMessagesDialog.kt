package com.kotlinfoundation.koko.presentation.components.canvas

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import com.kotlinfoundation.koko.generated.resources.Res
import com.kotlinfoundation.koko.generated.resources.canvas_message_placeholder
import com.kotlinfoundation.koko.generated.resources.canvas_message_send
import com.kotlinfoundation.koko.generated.resources.canvas_message_send_failed
import com.kotlinfoundation.koko.generated.resources.canvas_messages
import com.kotlinfoundation.koko.generated.resources.canvas_messages_empty
import com.kotlinfoundation.koko.generated.resources.canvas_messages_scope
import com.kotlinfoundation.koko.presentation.components.huddle.HuddleStyle
import com.kotlinfoundation.koko.presentation.screens.canvasworkspace.CanvasPanel
import com.kotlinfoundation.koko.presentation.screens.canvasworkspace.CanvasWorkspaceUiEvent
import com.kotlinfoundation.koko.presentation.screens.canvasworkspace.CanvasWorkspaceUiState
import org.jetbrains.compose.resources.stringResource

@Composable
internal fun CanvasMessagesMenuRow(onEvent: (CanvasWorkspaceUiEvent) -> Unit) {
    CanvasMenuRow(
        stringResource(Res.string.canvas_messages),
        CanvasChromeIcon.PEOPLE,
        { onEvent(CanvasWorkspaceUiEvent.PanelSelected(CanvasPanel.MESSAGES)) },
        Modifier.testTag("canvas-open-messages"),
        trailing = true,
    )
}

@Composable
internal fun CanvasMessagesDialog(
    state: CanvasWorkspaceUiState,
    onEvent: (CanvasWorkspaceUiEvent) -> Unit,
) {
    Dialog(onDismissRequest = { onEvent(CanvasWorkspaceUiEvent.PanelSelected(CanvasPanel.MESSAGES)) }) {
        CanvasMessagesCard(state, onEvent)
    }
}

@Composable
internal fun CanvasMessagesCard(
    state: CanvasWorkspaceUiState,
    onEvent: (CanvasWorkspaceUiEvent) -> Unit,
) {
    val draft = state.messageDraft
    val canSend = draft.text.isNotBlank() && !draft.sending && state.shared.messageActivityId != null
    val send = { if (canSend) onEvent(CanvasWorkspaceUiEvent.SendMessage) }
    Surface(
        modifier = Modifier.widthIn(max = 420.dp).fillMaxWidth(),
        shape = RoundedCornerShape(24.dp),
        color = HuddleStyle.colors.paper,
        contentColor = HuddleStyle.colors.ink,
    ) {
        Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text(stringResource(Res.string.canvas_messages), style = MaterialTheme.typography.titleLarge)
            Text(stringResource(Res.string.canvas_messages_scope), style = MaterialTheme.typography.bodySmall)
            if (state.shared.messages.isEmpty()) {
                Text(stringResource(Res.string.canvas_messages_empty), style = MaterialTheme.typography.bodyMedium)
            } else {
                LazyColumn(
                    modifier = Modifier.weight(1f, fill = false).heightIn(max = 248.dp),
                    reverseLayout = true,
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                    state = rememberLazyListState(),
                ) {
                    items(state.shared.messages.asReversed(), key = { it.id }) { message ->
                        Column(Modifier.fillMaxWidth()) {
                            Text(message.authorName, color = HuddleStyle.colors.muted, style = MaterialTheme.typography.labelMedium)
                            Text(message.text, style = MaterialTheme.typography.bodyMedium)
                        }
                    }
                }
            }
            OutlinedTextField(
                value = draft.text,
                onValueChange = { onEvent(CanvasWorkspaceUiEvent.MessageChanged(it)) },
                modifier = Modifier.fillMaxWidth().testTag("canvas-message-input"),
                label = { Text(stringResource(Res.string.canvas_message_placeholder)) },
                enabled = !draft.sending,
                singleLine = true,
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Send),
                keyboardActions = KeyboardActions(onSend = { send() }),
            )
            if (draft.failed) {
                Text(stringResource(Res.string.canvas_message_send_failed), style = MaterialTheme.typography.bodySmall)
            }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                CanvasButton(canvasText(CanvasCopy.Close), { onEvent(CanvasWorkspaceUiEvent.PanelSelected(CanvasPanel.MESSAGES)) })
                CanvasButton(stringResource(Res.string.canvas_message_send), send, enabled = canSend, strong = canSend)
            }
        }
    }
}
