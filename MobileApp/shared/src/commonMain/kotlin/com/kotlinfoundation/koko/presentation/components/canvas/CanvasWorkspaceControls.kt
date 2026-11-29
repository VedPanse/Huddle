package com.kotlinfoundation.koko.presentation.components.canvas

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalInspectionMode
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import com.kotlinfoundation.koko.domain.model.canvas.CanvasContent
import com.kotlinfoundation.koko.domain.model.canvas.CanvasElement
import com.kotlinfoundation.koko.domain.model.canvas.CanvasWidget
import com.kotlinfoundation.koko.domain.model.canvas.CanvasWidgetAction
import com.kotlinfoundation.koko.presentation.components.huddle.HuddleStyle
import com.kotlinfoundation.koko.presentation.components.huddle.huddlePointer
import com.kotlinfoundation.koko.presentation.screens.canvasworkspace.CanvasWorkspaceUiEvent
import com.kotlinfoundation.koko.presentation.screens.canvasworkspace.CanvasWorkspaceUiState
import com.kotlinfoundation.koko.util.extensions.nowEpochMillis
import kotlinx.coroutines.delay

internal val CanvasWorkspaceBackground = Color.Black

@Composable
internal fun CanvasButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    selected: Boolean = false,
    strong: Boolean = false,
) {
    Text(
        text = text,
        modifier =
            modifier
                .heightIn(min = 44.dp)
                .clip(RoundedCornerShape(12.dp))
                .background(
                    if (strong) {
                        Color(0xFFF2F1EB)
                    } else if (selected) {
                        Color(0xFF1D3229)
                    } else {
                        Color.Transparent
                    },
                ).clickable(enabled = enabled, role = Role.Button, onClick = onClick)
                .huddlePointer(enabled)
                .semantics { this.selected = selected }
                .padding(horizontal = 13.dp, vertical = 12.dp),
        color =
            if (strong) {
                Color(0xFF07110D)
            } else if (!enabled) {
                Color(0xFF515D5C)
            } else if (selected) {
                Color(0xFFA9F4C5)
            } else {
                HuddleStyle.colors.ink
            },
        style = MaterialTheme.typography.labelMedium,
        maxLines = 1,
    )
}

@Composable
internal fun CanvasCard(
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit,
) {
    Column(
        modifier
            .clip(RoundedCornerShape(18.dp))
            .background(Color(0xF2111718))
            .border(1.dp, Color(0xFF293234), RoundedCornerShape(18.dp))
            .padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) { content() }
}

@Composable
internal fun CanvasFileCard(
    content: CanvasContent.FileCard,
    modifier: Modifier,
    state: CanvasWorkspaceUiState,
    onEvent: (CanvasWorkspaceUiEvent) -> Unit,
) {
    CanvasCard(modifier) {
        Text(
            content.name,
            color = HuddleStyle.colors.ink,
            style = MaterialTheme.typography.titleSmall,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )
        Text(
            "${(content.sizeBytes / 1024).coerceAtLeast(1)} KB",
            color = HuddleStyle.colors.muted,
            style = MaterialTheme.typography.labelSmall,
        )
        CanvasButton(canvasText(CanvasCopy.Download), { onEvent(CanvasWorkspaceUiEvent.DownloadAsset(content.assetId, content.name)) })
    }
}

@Composable
internal fun CanvasWidgetCard(
    element: CanvasElement,
    widget: CanvasWidget,
    modifier: Modifier,
    state: CanvasWorkspaceUiState,
    onEvent: (CanvasWorkspaceUiEvent) -> Unit,
) {
    CanvasCard(modifier) { CanvasWidgetContent(element, widget, state, onEvent) }
}

@Composable
internal fun CanvasWidgetContent(
    element: CanvasElement,
    widget: CanvasWidget,
    state: CanvasWorkspaceUiState,
    onEvent: (CanvasWorkspaceUiEvent) -> Unit,
) {
    val enabled = state.canEdit && state.shared.isConnected
    when (widget) {
        is CanvasWidget.Vote -> {
            Text(
                widget.question,
                color = HuddleStyle.colors.ink,
                style = MaterialTheme.typography.titleSmall,
                maxLines = 3,
                overflow = TextOverflow.Ellipsis,
            )
            widget.options.forEachIndexed { index, option ->
                CanvasButton(
                    "$option  ·  ${widget.votes.values.count { it == index }}",
                    {
                        onEvent(CanvasWorkspaceUiEvent.WidgetAction(element.id, CanvasWidgetAction.Vote(index)))
                    },
                    Modifier.fillMaxWidth(),
                    enabled = enabled,
                    selected =
                        widget.votes[state.shared.userId] == index,
                )
            }
            Text(
                canvasText(CanvasCopy.Votes, widget.votes.size),
                color = HuddleStyle.colors.muted,
                style = MaterialTheme.typography.labelSmall,
            )
        }

        is CanvasWidget.Timer -> {
            val now = rememberCanvasTime(widget.startedAtMillis != null)
            val remaining =
                widget.startedAtMillis?.let { (widget.durationSeconds - (now - it) / 1000).coerceAtLeast(0) }
                    ?: widget.durationSeconds.toLong()
            Text("${remaining / 60}:${(remaining % 60).toString().padStart(2, '0')}", color = Color(0xFFA9F4C5), fontSize = 34.sp)
            CanvasButton(
                canvasText(
                    if (widget.startedAtMillis ==
                        null
                    ) {
                        CanvasCopy.StartTimer
                    } else {
                        CanvasCopy.ResetTimer
                    },
                ),
                {
                    onEvent(
                        CanvasWorkspaceUiEvent.WidgetAction(
                            element.id,
                            if (widget.startedAtMillis ==
                                null
                            ) {
                                CanvasWidgetAction.StartTimer
                            } else {
                                CanvasWidgetAction.ResetTimer
                            },
                        ),
                    )
                },
                enabled = enabled,
            )
        }

        is CanvasWidget.Dice -> {
            Text(widget.value.toString(), color = Color(0xFFA9F4C5), fontSize = 48.sp)
            CanvasButton(canvasText(CanvasCopy.Roll), {
                onEvent(CanvasWorkspaceUiEvent.WidgetAction(element.id, CanvasWidgetAction.RollDice))
            }, Modifier.testTag("canvas-card-action-${element.id}"), enabled = enabled)
        }

        is CanvasWidget.Sticker -> {
            Text(widget.emoji, fontSize = 40.sp, color = HuddleStyle.colors.ink)
        }
    }
}

@Composable
internal fun CanvasActivityCard(
    id: String,
    modifier: Modifier,
    state: CanvasWorkspaceUiState,
    onEvent: (CanvasWorkspaceUiEvent) -> Unit,
) {
    val game = state.shared.games.firstOrNull { it.id == id }
    CanvasCard(modifier) {
        Text(canvasText(CanvasCopy.DrawGuess), style = MaterialTheme.typography.titleSmall, color = HuddleStyle.colors.ink)
        Text(
            canvasText(CanvasCopy.GamePlayers, game?.joinedPersonIds?.size ?: 0),
            color = HuddleStyle.colors.muted,
            style = MaterialTheme.typography.labelSmall,
        )
        CanvasButton(
            canvasText(CanvasCopy.GameWatch),
            { onEvent(CanvasWorkspaceUiEvent.FocusGame(id)) },
            enabled = game != null,
            strong = true,
        )
    }
}

/** No timer runs in previews or behind a stopped window. */
@Composable
internal fun rememberCanvasTime(enabled: Boolean): Long {
    var now by remember { mutableLongStateOf(nowEpochMillis()) }
    val inspection = LocalInspectionMode.current
    val owner = LocalLifecycleOwner.current
    LaunchedEffect(enabled, inspection, owner) {
        if (enabled && !inspection) {
            owner.lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
                while (true) {
                    now = nowEpochMillis()
                    delay(1000)
                }
            }
        }
    }
    return now
}
