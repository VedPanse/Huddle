package com.kotlinfoundation.koko.presentation.components.huddle

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.kotlinfoundation.koko.generated.resources.Res
import com.kotlinfoundation.koko.generated.resources.huddle_address
import com.kotlinfoundation.koko.generated.resources.huddle_address_placeholder
import com.kotlinfoundation.koko.generated.resources.huddle_canvas
import com.kotlinfoundation.koko.generated.resources.huddle_clear
import com.kotlinfoundation.koko.generated.resources.huddle_end
import com.kotlinfoundation.koko.generated.resources.huddle_host
import com.kotlinfoundation.koko.generated.resources.huddle_invite_action
import com.kotlinfoundation.koko.generated.resources.huddle_join
import com.kotlinfoundation.koko.generated.resources.huddle_leave
import com.kotlinfoundation.koko.generated.resources.huddle_name
import com.kotlinfoundation.koko.generated.resources.huddle_name_placeholder
import com.kotlinfoundation.koko.generated.resources.huddle_participants
import com.kotlinfoundation.koko.generated.resources.huddle_prototype_hint
import com.kotlinfoundation.koko.generated.resources.huddle_reconnect
import com.kotlinfoundation.koko.generated.resources.huddle_reconnect_description
import com.kotlinfoundation.koko.generated.resources.huddle_reconnect_title
import com.kotlinfoundation.koko.generated.resources.huddle_room_empty
import com.kotlinfoundation.koko.generated.resources.huddle_room_empty_hint
import com.kotlinfoundation.koko.generated.resources.huddle_tool_pen
import com.kotlinfoundation.koko.generated.resources.nearby_edit_profile
import com.kotlinfoundation.koko.generated.resources.nearby_heading
import com.kotlinfoundation.koko.generated.resources.orbital_back
import com.kotlinfoundation.koko.generated.resources.orbital_back_canvas
import com.kotlinfoundation.koko.generated.resources.orbital_brush_width
import com.kotlinfoundation.koko.generated.resources.orbital_canvas_heading
import com.kotlinfoundation.koko.generated.resources.orbital_history_heading
import com.kotlinfoundation.koko.generated.resources.orbital_join_caption
import com.kotlinfoundation.koko.generated.resources.orbital_join_heading
import com.kotlinfoundation.koko.generated.resources.orbital_join_invite
import com.kotlinfoundation.koko.generated.resources.orbital_join_title
import com.kotlinfoundation.koko.generated.resources.orbital_open_canvas
import com.kotlinfoundation.koko.generated.resources.orbital_pen_readout
import com.kotlinfoundation.koko.generated.resources.orbital_room
import com.kotlinfoundation.koko.generated.resources.orbital_room_caption
import com.kotlinfoundation.koko.generated.resources.orbital_studio
import com.kotlinfoundation.koko.generated.resources.orbital_tools
import com.kotlinfoundation.koko.generated.resources.orbital_tools_heading
import com.kotlinfoundation.koko.generated.resources.orbital_welcome_caption
import com.kotlinfoundation.koko.generated.resources.orbital_welcome_title
import com.kotlinfoundation.koko.presentation.components.drawing.SharedDrawingCanvas
import com.kotlinfoundation.koko.presentation.screens.huddle.HuddleStage
import com.kotlinfoundation.koko.presentation.screens.huddle.HuddleUiEvent
import com.kotlinfoundation.koko.presentation.screens.huddle.HuddleUiState
import org.jetbrains.compose.resources.stringResource
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin

/** Entry has two meaningful choices; only the desktop offers hosting in this milestone. */
@Composable
internal fun OrbitalEntryScene(
    state: HuddleUiState,
    onEvent: (HuddleUiEvent) -> Unit,
    expanded: Boolean,
    onCreate: () -> Unit,
    modifier: Modifier = Modifier,
) {
    BoxWithConstraints(modifier, contentAlignment = Alignment.Center) {
        if (expanded) {
            Row(
                Modifier
                    .widthIn(max = 1100.dp)
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 64.dp, vertical = 64.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(100.dp),
            ) {
                Box(Modifier.weight(1f).heightIn(min = 440.dp), contentAlignment = Alignment.Center) { OrbitalOrb(Modifier.size(320.dp)) }
                Column(Modifier.width(360.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    WelcomeCopy()
                    Spacer(Modifier.height(48.dp))
                    EntryActions(state, onEvent, onCreate)
                }
            }
        } else {
            val footerHeight = if (state.canHost) 136.dp else 72.dp
            val heroHeight = (maxHeight - footerHeight - 16.dp).coerceAtLeast(340.dp)
            Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 12.dp, vertical = 8.dp)) {
                Column(Modifier.fillMaxWidth().height(heroHeight), horizontalAlignment = Alignment.CenterHorizontally) {
                    Spacer(Modifier.weight(1f))
                    OrbitalOrb(Modifier.size(176.dp))
                    Spacer(Modifier.height(40.dp))
                    WelcomeCopy(centered = true)
                    Spacer(Modifier.weight(1f))
                }
                EntryActions(state, onEvent, onCreate)
            }
        }
    }
}

@Composable
private fun WelcomeCopy(centered: Boolean = false) {
    val align = if (centered) TextAlign.Center else TextAlign.Start
    Text(
        stringResource(Res.string.orbital_welcome_title),
        Modifier.fillMaxWidth(),
        style = MaterialTheme.typography.titleLarge,
        textAlign = align,
        color = HuddleStyle.colors.ink,
    )
    Spacer(Modifier.height(8.dp))
    Text(
        stringResource(Res.string.orbital_welcome_caption),
        Modifier.fillMaxWidth(),
        style = MaterialTheme.typography.bodySmall,
        textAlign = align,
        color = HuddleStyle.colors.muted,
    )
}

@Composable
private fun EntryActions(
    state: HuddleUiState,
    onEvent: (HuddleUiEvent) -> Unit,
    onCreate: () -> Unit,
) {
    Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp)) {
        HuddleAction(stringResource(Res.string.orbital_join_invite), {
            onEvent(HuddleUiEvent.OpenJoin)
        }, Modifier.fillMaxWidth(), enabled = !state.isWorking, primary = !state.canHost)
        if (state.canHost) {
            HuddleAction(
                stringResource(Res.string.huddle_host),
                onCreate,
                Modifier.fillMaxWidth(),
                enabled = !state.isWorking,
                loading = state.isWorking,
            )
        }
    }
}

/** Invitation entry replaces speculative discovery with the prototype's real join mechanism. */
@Composable
internal fun OrbitalJoinScene(
    state: HuddleUiState,
    onEvent: (HuddleUiEvent) -> Unit,
    expanded: Boolean,
    modifier: Modifier = Modifier,
) {
    Box(modifier.imePadding(), contentAlignment = Alignment.Center) {
        if (expanded) {
            Row(
                Modifier
                    .widthIn(max = 1040.dp)
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState())
                    .padding(48.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(100.dp),
            ) {
                Box(Modifier.weight(1f), contentAlignment = Alignment.Center) { OrbitalOrb(Modifier.size(300.dp)) }
                JoinForm(state, onEvent, Modifier.width(390.dp))
            }
        } else {
            Column(
                Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 24.dp, vertical = 24.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(24.dp),
            ) {
                OrbitalOrb(Modifier.size(144.dp))
                JoinForm(state, onEvent)
            }
        }
    }
}

@Composable
private fun JoinForm(
    state: HuddleUiState,
    onEvent: (HuddleUiEvent) -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(modifier, verticalArrangement = Arrangement.spacedBy(18.dp)) {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(stringResource(Res.string.orbital_join_title), style = MaterialTheme.typography.titleLarge)
            Text(
                stringResource(Res.string.orbital_join_caption),
                style = MaterialTheme.typography.bodySmall,
                color = HuddleStyle.colors.muted,
            )
        }
        OrbitalConnectionField(
            stringResource(Res.string.huddle_name),
            state.displayName,
            stringResource(Res.string.huddle_name_placeholder),
            !state.isWorking,
        ) {
            onEvent(HuddleUiEvent.NameChanged(it))
        }
        OrbitalConnectionField(
            stringResource(Res.string.huddle_address),
            state.connectionText,
            stringResource(Res.string.huddle_address_placeholder),
            !state.isWorking,
        ) {
            onEvent(HuddleUiEvent.ConnectionTextChanged(it))
        }
        HuddleAction(stringResource(Res.string.huddle_join), {
            onEvent(HuddleUiEvent.Join)
        }, Modifier.fillMaxWidth(), enabled = state.canJoin, loading = state.isWorking)
        Text(
            stringResource(Res.string.huddle_prototype_hint),
            style = MaterialTheme.typography.labelSmall,
            color = HuddleStyle.colors.muted,
        )
    }
}

/** Labelled inputs retain standard selection, keyboard and accessibility behaviour. */
@Composable
internal fun OrbitalConnectionField(
    label: String,
    value: String,
    placeholder: String,
    enabled: Boolean,
    shape: Shape = RoundedCornerShape(14.dp),
    onValue: (String) -> Unit,
) {
    val colors = HuddleStyle.colors
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(label, style = MaterialTheme.typography.labelMedium, color = colors.ink)
        OutlinedTextField(
            value = value,
            onValueChange = onValue,
            modifier = Modifier.fillMaxWidth().semantics { contentDescription = label },
            placeholder = { Text(placeholder, style = MaterialTheme.typography.bodyMedium) },
            textStyle = MaterialTheme.typography.bodyMedium,
            enabled = enabled,
            singleLine = true,
            shape = shape,
            colors =
                OutlinedTextFieldDefaults.colors(
                    focusedBorderColor = colors.green,
                    unfocusedBorderColor = colors.line,
                    focusedContainerColor = colors.paper,
                    unfocusedContainerColor = colors.paper,
                    focusedTextColor = colors.ink,
                    unfocusedTextColor = colors.ink,
                    cursorColor = colors.green,
                ),
        )
    }
}
