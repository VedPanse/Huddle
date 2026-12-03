package com.kotlinfoundation.koko.presentation.components.canvas

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.height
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
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.material3.SliderDefaults
import com.kotlinfoundation.koko.generated.resources.Res
import com.kotlinfoundation.koko.generated.resources.canvas_menu_activities
import org.jetbrains.compose.resources.stringResource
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
        CanvasGlassSurface(modifier, cornerRadius = 18.dp) {
            Column(
                Modifier.fillMaxWidth().background(Color(0xED202022)).verticalScroll(rememberScrollState()).padding(8.dp),
                verticalArrangement = Arrangement.spacedBy(2.dp),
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
    kinds.forEach { kind ->
        CanvasMenuRow(
            canvasText(kind.copy()),
            kind.menuIcon(),
            { onEvent(CanvasWorkspaceUiEvent.Add(kind)) },
            enabled = state.canEdit && state.shared.isConnected && state.activeGame == null &&
                (kind != CanvasAddKind.DRAW_GUESS || state.shared.canStartGame),
        )
    }
}

@Composable
internal fun DrawPanel(
    state: CanvasWorkspaceUiState,
    onEvent: (CanvasWorkspaceUiEvent) -> Unit,
) {
    CanvasBrushPicker(state, onEvent)
    CanvasMenuDivider()
    val widthLabel = canvasText(CanvasCopy.Width)
    Row(Modifier.fillMaxWidth().padding(horizontal = 10.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(widthLabel, color = HuddleStyle.colors.ink, style = MaterialTheme.typography.bodyMedium)
        Slider(
            state.strokeWidth.toFloat(),
            { onEvent(CanvasWorkspaceUiEvent.WidthSelected(it.toDouble())) },
            valueRange = 1f..32f,
            enabled = state.canEdit && state.shared.isConnected,
            modifier = Modifier.weight(1f).padding(start = 12.dp).huddlePointer(state.canEdit && state.shared.isConnected)
                .semantics { contentDescription = widthLabel },
            colors = SliderDefaults.colors(thumbColor = HuddleStyle.colors.ink, activeTrackColor = HuddleStyle.colors.accent),
        )
    }
    CanvasMenuDivider()
    CanvasColors(state, onEvent)
}

@Composable
internal fun CanvasColors(
    state: CanvasWorkspaceUiState,
    onEvent: (CanvasWorkspaceUiEvent) -> Unit,
    compact: Boolean = false,
) {
    val label = canvasText(CanvasCopy.Color)
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly) {
        drawingColorChoices.forEach { color ->
            Box(
                Modifier
                    .weight(1f)
                    .height(44.dp)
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
                        .size(if (compact) 25.dp else 30.dp)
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
    var section by remember { mutableStateOf<InsertSection?>(null) }
    val activitiesLabel = stringResource(Res.string.canvas_menu_activities)
    if (section != null) {
        CanvasMenuRow(canvasText(CanvasCopy.Add), CanvasChromeIcon.BACK, { section = null })
        CanvasMenuDivider()
    }
    when (section) {
        null -> {
            InsertionPanel(state, onEvent, listOf(CanvasAddKind.TEXT, CanvasAddKind.NOTE, CanvasAddKind.STICKER))
            CanvasMenuDivider()
            CanvasMenuRow(canvasText(CanvasCopy.Shapes), CanvasChromeIcon.SHAPES, { section = InsertSection.SHAPES }, trailing = true)
            CanvasMenuRow(canvasText(CanvasCopy.Media), CanvasChromeIcon.PHOTO, { section = InsertSection.MEDIA }, trailing = true)
            CanvasMenuRow(activitiesLabel, CanvasChromeIcon.PEOPLE, { section = InsertSection.ACTIVITIES }, trailing = true)
            CanvasMenuRow(canvasText(CanvasCopy.Templates), CanvasChromeIcon.SIDEBAR, { section = InsertSection.TEMPLATES }, trailing = true)
        }
        InsertSection.SHAPES -> InsertionPanel(state, onEvent, shapeKinds)
        InsertSection.MEDIA -> InsertionPanel(state, onEvent, mediaKinds)
        InsertSection.ACTIVITIES -> InsertionPanel(state, onEvent, activityKinds)
        InsertSection.TEMPLATES -> templateChoices.forEach { (template, copy) ->
            val title = canvasText(copy)
            val caption = canvasText(if (template == CanvasTemplate.DRAWING) CanvasCopy.TemplateCaption else CanvasCopy.TemplateNote)
            CanvasMenuRow(
                title,
                CanvasChromeIcon.SIDEBAR,
                { onEvent(CanvasWorkspaceUiEvent.AddTemplate(template, title, caption)) },
                enabled = state.canEdit && state.shared.isConnected,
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
    var expandedPerson by remember { mutableStateOf<String?>(null) }
    state.shared.people.forEach { person ->
        val self = person.id == state.shared.userId
        val expanded = person.id == expandedPerson
        Row(
            Modifier.fillMaxWidth().clip(CircleShape)
                .clickable(enabled = !self, role = Role.Button) { expandedPerson = if (expanded) null else person.id }
                .huddlePointer(!self).padding(horizontal = 10.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            OrbitalOrb(Modifier.size(32.dp), color = person.orbColor, animateSmall = true)
            Text(
                person.name, color = HuddleStyle.colors.ink, style = MaterialTheme.typography.bodyMedium,
                modifier = Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis,
            )
            if (!self) CanvasChromeGlyph(CanvasChromeIcon.CHEVRON_DOWN, HuddleStyle.colors.muted, Modifier.size(16.dp))
        }
        if (expanded && !self) {
            val presence = state.shared.presence.firstOrNull { it.personId == person.id }
            CanvasMenuRow(
                canvasText(CanvasCopy.Jump), CanvasChromeIcon.FIT,
                { onEvent(CanvasWorkspaceUiEvent.JumpToPerson(person.id)) }, enabled = presence?.viewport != null || presence?.cursor != null,
            )
            CanvasMenuRow(
                canvasText(CanvasCopy.Follow), CanvasChromeIcon.SELECT,
                { onEvent(CanvasWorkspaceUiEvent.FollowPerson(person.id)) },
                modifier = Modifier.semantics { selected = state.followPersonId == person.id }, enabled = presence?.viewport != null,
            )
            if (state.shared.canPassHosting) {
                CanvasMenuRow(
                    canvasText(CanvasCopy.PassHosting), CanvasChromeIcon.PEOPLE,
                    { onEvent(CanvasWorkspaceUiEvent.HostHandoff(CanvasHostHandoffUiEvent.Request(person.id))) },
                    enabled = state.canEdit && state.shared.isConnected && !state.offline.isWorking,
                )
            }
            CanvasMenuDivider()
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

private enum class InsertSection { SHAPES, MEDIA, ACTIVITIES, TEMPLATES }

internal val shapeKinds = listOf(CanvasAddKind.RECTANGLE, CanvasAddKind.ELLIPSE, CanvasAddKind.LINE, CanvasAddKind.ARROW, CanvasAddKind.FRAME)
internal val mediaKinds = listOf(CanvasAddKind.PHOTO, CanvasAddKind.FILE)
private val activityKinds = listOf(CanvasAddKind.VOTE, CanvasAddKind.TIMER, CanvasAddKind.DICE, CanvasAddKind.DRAW_GUESS, CanvasAddKind.CONNECT_FOUR)
private val templateChoices = listOf(
    CanvasTemplate.DRAWING to CanvasCopy.TemplateDrawing,
    CanvasTemplate.PHOTO_ANNOTATION to CanvasCopy.TemplatePhoto,
    CanvasTemplate.IDEAS to CanvasCopy.TemplateIdeas,
)

private fun CanvasAddKind.menuIcon(): CanvasChromeIcon =
    when (this) {
        CanvasAddKind.TEXT -> CanvasChromeIcon.TEXT
        CanvasAddKind.NOTE -> CanvasChromeIcon.NOTE
        CanvasAddKind.FILE -> CanvasChromeIcon.ATTACH
        CanvasAddKind.STICKER -> CanvasChromeIcon.STICKER
        CanvasAddKind.PHOTO -> CanvasChromeIcon.PHOTO
        CanvasAddKind.DRAW_GUESS -> CanvasChromeIcon.DRAW
        CanvasAddKind.TIMER -> CanvasChromeIcon.HISTORY
        CanvasAddKind.DICE -> CanvasChromeIcon.DICE
        CanvasAddKind.VOTE -> CanvasChromeIcon.VOTE
        CanvasAddKind.CONNECT_FOUR -> CanvasChromeIcon.CONNECT_FOUR
        CanvasAddKind.RECTANGLE -> CanvasChromeIcon.RECTANGLE
        CanvasAddKind.ELLIPSE -> CanvasChromeIcon.ELLIPSE
        CanvasAddKind.LINE -> CanvasChromeIcon.LINE
        CanvasAddKind.ARROW -> CanvasChromeIcon.ARROW
        CanvasAddKind.FRAME -> CanvasChromeIcon.FRAME
    }

private val drawingColorChoices = listOf(0xFFF2F1EB, 0xFFA9F4C5, 0xFF93ACFF, 0xFFFF8E91, 0xFFF7D28C, 0xFF080D0B)
private const val COLOR_HEX_RADIX = 16
private const val COLOR_HEX_DIGITS = 6
private const val UNSELECTED_COLOR_BORDER_ARGB = 0xFF49534E
