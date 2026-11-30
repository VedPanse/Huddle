package com.kotlinfoundation.koko.presentation.components.canvas

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.material3.Typography
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.kotlinfoundation.koko.presentation.components.huddle.HuddleStyle
import com.kotlinfoundation.koko.presentation.components.huddle.OrbitalOrb
import com.kotlinfoundation.koko.presentation.components.huddle.huddlePointer
import com.kotlinfoundation.koko.presentation.screens.canvasworkspace.CanvasAddKind
import com.kotlinfoundation.koko.presentation.screens.canvasworkspace.CanvasHostHandoffUiEvent
import com.kotlinfoundation.koko.presentation.screens.canvasworkspace.CanvasTemplate
import com.kotlinfoundation.koko.presentation.screens.canvasworkspace.CanvasWorkspaceUiEvent
import com.kotlinfoundation.koko.presentation.screens.canvasworkspace.CanvasWorkspaceUiState

/** Scrollable chrome, distinct from opaque cards that belong to the saved document. */
@Composable
internal fun CanvasInspector(
    modifier: Modifier = Modifier,
    content: @Composable ColumnScope.() -> Unit,
) {
    MaterialTheme(typography = Typography()) {
        CanvasGlassSurface(modifier, cornerRadius = 24.dp) {
            Column(
                Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
                content = content,
            )
        }
    }
}

@Composable
internal fun InsertionPanel(
    state: CanvasWorkspaceUiState,
    onEvent: (CanvasWorkspaceUiEvent) -> Unit,
    kinds: List<CanvasAddKind>,
) {
    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        kinds.forEach { kind ->
            CanvasButton(
                canvasText(kind.copy()),
                { onEvent(CanvasWorkspaceUiEvent.Add(kind)) },
                enabled =
                    state.canEdit && state.shared.isConnected && state.activeGame == null,
            )
        }
    }
}

@Composable
internal fun DrawPanel(
    state: CanvasWorkspaceUiState,
    onEvent: (CanvasWorkspaceUiEvent) -> Unit,
) {
    CanvasBrushPicker(state, onEvent)
    CanvasColors(state, onEvent)
    val widthLabel = canvasText(CanvasCopy.Width)
    Text(widthLabel, color = HuddleStyle.colors.muted, style = MaterialTheme.typography.labelSmall)
    Slider(
        state.strokeWidth.toFloat(),
        { onEvent(CanvasWorkspaceUiEvent.WidthSelected(it.toDouble())) },
        valueRange = 1f..32f,
        enabled =
            state.canEdit && state.shared.isConnected,
        modifier =
            Modifier.huddlePointer(state.canEdit && state.shared.isConnected).semantics {
                contentDescription =
                    widthLabel
            },
    )
}

@Composable
internal fun CanvasColors(
    state: CanvasWorkspaceUiState,
    onEvent: (CanvasWorkspaceUiEvent) -> Unit,
) {
    val label = canvasText(CanvasCopy.Color)
    FlowRow(
        horizontalArrangement = Arrangement.spacedBy(4.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp),
        modifier = Modifier.padding(vertical = 8.dp),
    ) {
        drawingColorChoices.forEach { color ->
            Box(
                Modifier
                    .size(44.dp)
                    .clip(CircleShape)
                    .clickable(enabled = state.canEdit && state.shared.isConnected, role = Role.Button) {
                        onEvent(CanvasWorkspaceUiEvent.ColorSelected(color))
                    }.huddlePointer(state.canEdit && state.shared.isConnected)
                    .semantics {
                        contentDescription = "$label #${color.toString(COLOR_HEX_RADIX).takeLast(COLOR_HEX_DIGITS)}"
                        selected = state.colorArgb == color
                    },
                contentAlignment = Alignment.Center,
            ) {
                Box(
                    Modifier
                        .size(30.dp)
                        .border(
                            if (state.colorArgb ==
                                color
                            ) {
                                2.dp
                            } else {
                                1.dp
                            },
                            if (state.colorArgb == color) Color.White else Color(UNSELECTED_COLOR_BORDER_ARGB),
                            CircleShape,
                        ).padding(4.dp)
                        .clip(CircleShape)
                        .background(Color(color)),
                )
            }
        }
    }
}

@Composable
internal fun AddPanel(
    state: CanvasWorkspaceUiState,
    onEvent: (CanvasWorkspaceUiEvent) -> Unit,
) {
    Text(canvasText(CanvasCopy.Templates), color = HuddleStyle.colors.muted, style = MaterialTheme.typography.labelSmall)
    FlowRow {
        listOf(
            CanvasTemplate.DRAWING to CanvasCopy.TemplateDrawing,
            CanvasTemplate.PHOTO_ANNOTATION to CanvasCopy.TemplatePhoto,
            CanvasTemplate.IDEAS to CanvasCopy.TemplateIdeas,
        ).forEach { (template, copy) ->
            val title = canvasText(copy)
            val caption = canvasText(if (template == CanvasTemplate.DRAWING) CanvasCopy.TemplateCaption else CanvasCopy.TemplateNote)
            CanvasButton(
                title,
                { onEvent(CanvasWorkspaceUiEvent.AddTemplate(template, title, caption)) },
                enabled =
                    state.canEdit && state.shared.isConnected,
            )
        }
    }
    FlowRow(horizontalArrangement = Arrangement.spacedBy(4.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        CanvasAddKind.entries.forEach { kind ->
            CanvasButton(
                canvasText(kind.copy()),
                { onEvent(CanvasWorkspaceUiEvent.Add(kind)) },
                enabled =
                    state.canEdit && state.shared.isConnected && state.activeGame == null &&
                        (kind != CanvasAddKind.DRAW_GUESS || state.shared.canStartGame),
            )
        }
    }
}

@Composable
internal fun PeoplePanel(
    state: CanvasWorkspaceUiState,
    onEvent: (CanvasWorkspaceUiEvent) -> Unit,
) {
    state.hostHandoff?.let { handoff ->
        CanvasHostHandoffPanel(
            state = handoff.state,
            sourceHostName = handoff.sourceHostName,
            successorName = handoff.successorName,
            onEvent = { onEvent(CanvasWorkspaceUiEvent.HostHandoff(it)) },
        )
    }
    state.shared.people.forEach { person ->
        val presence = state.shared.presence.firstOrNull { it.personId == person.id }
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            OrbitalOrb(Modifier.size(32.dp), color = person.orbColor, animateSmall = true)
            Text(
                person.name,
                color = HuddleStyle.colors.ink,
                style = MaterialTheme.typography.bodySmall,
                modifier = Modifier.weight(1f),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        if (person.id != state.shared.userId) {
            Row {
                CanvasButton(
                    canvasText(CanvasCopy.Jump),
                    { onEvent(CanvasWorkspaceUiEvent.JumpToPerson(person.id)) },
                    enabled =
                        presence?.viewport != null || presence?.cursor != null,
                )
                CanvasButton(
                    canvasText(CanvasCopy.Follow),
                    { onEvent(CanvasWorkspaceUiEvent.FollowPerson(person.id)) },
                    enabled =
                        presence?.viewport != null,
                    selected = state.followPersonId == person.id,
                )
            }
            if (state.shared.canPassHosting) {
                CanvasButton(
                    canvasText(CanvasCopy.PassHosting),
                    { onEvent(CanvasWorkspaceUiEvent.HostHandoff(CanvasHostHandoffUiEvent.Request(person.id))) },
                    enabled = state.canEdit && state.shared.isConnected && !state.offline.isWorking,
                )
            }
        }
    }
}

internal fun CanvasAddKind.copy(): CanvasCopy =
    when (this) {
        CanvasAddKind.RECTANGLE, CanvasAddKind.ELLIPSE, CanvasAddKind.LINE, CanvasAddKind.ARROW, CanvasAddKind.FRAME -> shapeInsertionCopy()

        CanvasAddKind.TEXT,
        CanvasAddKind.NOTE,
        CanvasAddKind.PHOTO,
        CanvasAddKind.FILE,
        CanvasAddKind.VOTE,
        CanvasAddKind.TIMER,
        CanvasAddKind.DICE,
        CanvasAddKind.STICKER,
        CanvasAddKind.DRAW_GUESS,
        CanvasAddKind.CONNECT_FOUR,
        -> contentInsertionCopy()
    }

private fun CanvasAddKind.shapeInsertionCopy(): CanvasCopy =
    when (this) {
        CanvasAddKind.RECTANGLE -> CanvasCopy.Rectangle
        CanvasAddKind.ELLIPSE -> CanvasCopy.Ellipse
        CanvasAddKind.LINE -> CanvasCopy.Line
        CanvasAddKind.ARROW -> CanvasCopy.Arrow
        CanvasAddKind.FRAME -> CanvasCopy.Frame
        else -> error("Unsupported insertion label: $this")
    }

private fun CanvasAddKind.contentInsertionCopy(): CanvasCopy =
    when (this) {
        CanvasAddKind.TEXT -> CanvasCopy.Text
        CanvasAddKind.NOTE -> CanvasCopy.Note
        CanvasAddKind.PHOTO -> CanvasCopy.Photo
        CanvasAddKind.FILE -> CanvasCopy.File
        CanvasAddKind.VOTE -> CanvasCopy.Vote
        CanvasAddKind.TIMER -> CanvasCopy.Timer
        CanvasAddKind.DICE -> CanvasCopy.Dice
        CanvasAddKind.STICKER -> CanvasCopy.Sticker
        CanvasAddKind.DRAW_GUESS -> CanvasCopy.DrawGuess
        CanvasAddKind.CONNECT_FOUR -> CanvasCopy.ConnectFour
        else -> error("Unsupported insertion label: $this")
    }

private val drawingColorChoices = listOf(0xFFF2F1EB, 0xFFA9F4C5, 0xFF93ACFF, 0xFFFF8E91, 0xFFF7D28C, 0xFF080D0B)
private const val COLOR_HEX_RADIX = 16
private const val COLOR_HEX_DIGITS = 6
private const val UNSELECTED_COLOR_BORDER_ARGB = 0xFF49534E
