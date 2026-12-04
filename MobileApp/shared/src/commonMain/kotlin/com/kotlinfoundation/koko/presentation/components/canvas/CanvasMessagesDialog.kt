package com.kotlinfoundation.koko.presentation.components.canvas

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import com.kotlinfoundation.koko.domain.model.nearby.HuddleTextMessage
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
    var field by remember(state.shared.messageActivityId, state.messageSentRevision) {
        mutableStateOf(TextFieldValue(draft.text, TextRange(draft.text.length)))
    }
    val canSend = field.text.isNotBlank() && !draft.sending && state.shared.messageActivityId != null
    val send = { if (canSend) onEvent(CanvasWorkspaceUiEvent.SendMessage) }
    Surface(
        modifier = Modifier.widthIn(max = 420.dp).fillMaxWidth(),
        shape = RoundedCornerShape(24.dp),
        color = Color(0xFF101012),
        contentColor = HuddleStyle.colors.ink,
    ) {
        Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text(stringResource(Res.string.canvas_messages), Modifier.weight(1f), style = MaterialTheme.typography.titleLarge)
                CanvasChromeIconButton(CanvasChromeIcon.CLOSE, canvasText(CanvasCopy.Close), {
                    onEvent(CanvasWorkspaceUiEvent.PanelSelected(CanvasPanel.MESSAGES))
                })
            }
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
                            Text(
                                message.text,
                                Modifier
                                    .background(Color(0xFF29292C), RoundedCornerShape(15.dp))
                                    .padding(horizontal = 12.dp, vertical = 8.dp),
                                style = MaterialTheme.typography.bodyMedium,
                            )
                        }
                    }
                }
            }
            val placeholder = stringResource(Res.string.canvas_message_placeholder)
            CanvasGlassSurface(Modifier.fillMaxWidth(), cornerRadius = 25.dp) {
                Row(Modifier.fillMaxWidth().padding(start = 16.dp, end = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                    BasicTextField(
                        value = field,
                        onValueChange = { next ->
                            if (next.text.length <= HuddleTextMessage.MAX_LENGTH) {
                                val changed = field.text != next.text
                                field = next
                                if (changed) onEvent(CanvasWorkspaceUiEvent.MessageChanged(next.text))
                            }
                        },
                        modifier = Modifier.weight(1f).semantics { contentDescription = placeholder }.testTag("canvas-message-input"),
                        enabled = !draft.sending,
                        singleLine = true,
                        textStyle = MaterialTheme.typography.bodyLarge.copy(color = HuddleStyle.colors.ink),
                        cursorBrush = SolidColor(Color(0xFF007AFF)),
                        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Send),
                        keyboardActions = KeyboardActions(onSend = { send() }),
                        decorationBox = { innerField ->
                            Box(Modifier.fillMaxWidth().heightIn(min = 48.dp), contentAlignment = Alignment.CenterStart) {
                                if (field.text.isEmpty()) Text(placeholder, color = HuddleStyle.colors.muted)
                                innerField()
                            }
                        },
                    )
                    CanvasChromeTapTarget(stringResource(Res.string.canvas_message_send), send, enabled = canSend) {
                        Box(
                            Modifier.size(32.dp).background(if (canSend) Color(0xFF007AFF) else Color.DarkGray, CircleShape),
                            contentAlignment = Alignment.Center,
                        ) {
                            CanvasChromeGlyph(CanvasChromeIcon.SEND, Color.White, Modifier.size(18.dp))
                        }
                    }
                }
            }
            if (draft.failed) {
                Text(stringResource(Res.string.canvas_message_send_failed), style = MaterialTheme.typography.bodySmall)
            }
        }
    }
}
