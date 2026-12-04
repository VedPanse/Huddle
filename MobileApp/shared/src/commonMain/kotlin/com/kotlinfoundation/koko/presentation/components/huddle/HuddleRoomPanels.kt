package com.kotlinfoundation.koko.presentation.components.huddle

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.kotlinfoundation.koko.generated.resources.Res
import com.kotlinfoundation.koko.generated.resources.huddle_clear
import com.kotlinfoundation.koko.generated.resources.huddle_color
import com.kotlinfoundation.koko.generated.resources.huddle_copy
import com.kotlinfoundation.koko.generated.resources.huddle_invite_action
import com.kotlinfoundation.koko.generated.resources.huddle_invite_description
import com.kotlinfoundation.koko.generated.resources.huddle_invite_footnote
import com.kotlinfoundation.koko.generated.resources.huddle_invite_title
import com.kotlinfoundation.koko.generated.resources.huddle_room_members
import com.kotlinfoundation.koko.generated.resources.orbital_brush_chalk
import com.kotlinfoundation.koko.generated.resources.orbital_brush_cobalt
import com.kotlinfoundation.koko.generated.resources.orbital_brush_coral
import com.kotlinfoundation.koko.generated.resources.orbital_brush_honey
import com.kotlinfoundation.koko.generated.resources.orbital_brush_mint
import com.kotlinfoundation.koko.generated.resources.orbital_copied
import com.kotlinfoundation.koko.generated.resources.orbital_room
import com.kotlinfoundation.koko.generated.resources.orbital_tools
import com.kotlinfoundation.koko.presentation.screens.huddle.HuddleUiEvent
import com.kotlinfoundation.koko.presentation.screens.huddle.HuddleUiState
import org.jetbrains.compose.resources.stringResource

/** Invitations are individually selectable and copyable, with immediate clipboard feedback. */
@Composable
fun HuddleInvitePanel(
    links: List<String>,
    onCopy: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    var copied by remember(links) { mutableStateOf<String?>(null) }
    val colors = HuddleStyle.colors
    Column(modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(16.dp)) {
        Text(stringResource(Res.string.huddle_invite_title), style = MaterialTheme.typography.titleLarge)
        Text(stringResource(Res.string.huddle_invite_description), color = colors.muted, style = MaterialTheme.typography.bodySmall)
        links.forEach { link ->
            Column(
                Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(16.dp))
                    .background(colors.background)
                    .border(1.dp, colors.line, RoundedCornerShape(16.dp))
                    .padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                SelectionContainer { Text(link, style = MaterialTheme.typography.bodySmall, color = colors.ink) }
                TextButton(
                    onClick = {
                        onCopy(link)
                        copied = link
                    },
                    modifier = Modifier.huddlePointer(),
                ) {
                    Text(
                        stringResource(
                            if (copied ==
                                link
                            ) {
                                Res.string.orbital_copied
                            } else {
                                Res.string.huddle_copy
                            },
                        ),
                        style = MaterialTheme.typography.labelMedium,
                    )
                }
            }
        }
        Text(stringResource(Res.string.huddle_invite_footnote), color = colors.muted, style = MaterialTheme.typography.bodySmall)
    }
}

/** Actual admitted identities form the quiet desktop roster. */
@Composable
fun HuddleRoomMembers(
    state: HuddleUiState,
    modifier: Modifier = Modifier,
) {
    Column(modifier, verticalArrangement = Arrangement.spacedBy(18.dp)) {
        Text(stringResource(Res.string.huddle_room_members), style = MaterialTheme.typography.labelSmall, color = HuddleStyle.colors.muted)
        state.room.participants.forEach { participant ->
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Box(Modifier.size(6.dp).background(HuddleStyle.colors.green, CircleShape))
                Text(participant.name, style = MaterialTheme.typography.bodySmall, color = HuddleStyle.colors.ink)
            }
        }
    }
}

/** Each pigment has a colour name, radio semantics, and a full 48 dp touch target. */
@Composable
internal fun OrbitalPigments(
    state: HuddleUiState,
    onEvent: (HuddleUiEvent) -> Unit,
    modifier: Modifier = Modifier,
) {
    Row(
        modifier.horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(0.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        HuddleUiState.BRUSH_COLORS.forEachIndexed { index, argb ->
            val selected = argb == state.selectedColor
            val description = brushDescription(index)
            Box(
                Modifier
                    .size(48.dp)
                    .semantics { contentDescription = description }
                    .selectable(selected, enabled = state.isConnected && !state.isWorking, role = Role.RadioButton) {
                        onEvent(HuddleUiEvent.ColorSelected(argb))
                    }.huddlePointer(state.isConnected && !state.isWorking)
                    .padding(6.dp)
                    .border(if (selected) 1.dp else 0.dp, if (selected) HuddleStyle.colors.green else Color.Transparent, CircleShape)
                    .padding(8.dp)
                    .background(Color(argb), CircleShape),
            )
        }
    }
}

/** Glass buttons expose only actions backed by the current room implementation. */
@Composable
fun HuddleBrushDock(
    state: HuddleUiState,
    onEvent: (HuddleUiEvent) -> Unit,
    onClear: () -> Unit,
    modifier: Modifier = Modifier,
    onInvite: () -> Unit = {},
) {
    Row(
        modifier.horizontalScroll(rememberScrollState()).padding(vertical = 6.dp),
        horizontalArrangement = Arrangement.spacedBy(14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        OrbitalGlassButton(
            OrbitalIcon.Pen,
            stringResource(Res.string.orbital_tools),
            { onEvent(HuddleUiEvent.OpenTools) },
            selected = true,
            enabled =
                state.isConnected && !state.isWorking,
            tint = Color(state.selectedColor),
        )
        OrbitalGlassButton(OrbitalIcon.People, stringResource(Res.string.orbital_room), { onEvent(HuddleUiEvent.OpenRoom) })
        if (state.room.isHost) {
            val canClear =
                state.canDraw &&
                    state.room.board.strokes
                        .isNotEmpty()
            OrbitalGlassButton(OrbitalIcon.Share, stringResource(Res.string.huddle_invite_action), onInvite)
            OrbitalGlassButton(
                OrbitalIcon.Clear,
                stringResource(Res.string.huddle_clear),
                onClear,
                enabled = canClear,
                tint = HuddlePalette.coral,
            )
        }
    }
}

@Composable
internal fun brushName(index: Int): String {
    val names =
        listOf(
            Res.string.orbital_brush_chalk,
            Res.string.orbital_brush_mint,
            Res.string.orbital_brush_cobalt,
            Res.string.orbital_brush_coral,
            Res.string.orbital_brush_honey,
        )
    return stringResource(names[index.coerceIn(names.indices)])
}

@Composable
internal fun brushDescription(index: Int): String = "${brushName(index)} · ${stringResource(Res.string.huddle_color, index + 1)}"
