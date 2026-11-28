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

/** Native colour fields continue behind each scene instead of framing the canvas in a card. */
internal fun Modifier.orbitalAtmosphere(stage: HuddleStage): Modifier = when (stage) {
    HuddleStage.ROOM -> background(Brush.verticalGradient(0f to Color(0xFF9C9685), .25f to Color(0xFF9E7E73), .5f to Color(0xFF4A343D), .69f to Color(0xFF5C2E43), 1f to Color(0xFFFF525A)))
    HuddleStage.CANVAS, HuddleStage.HISTORY -> background(Brush.horizontalGradient(listOf(Color.Black, Color(0xFF050D14), Color(0xFF101B36))))
    else -> background(Color.Black)
}

/** Small app-level labels preserve the reference's quiet top edge. */
@Composable
internal fun OrbitalHeader(state: HuddleUiState, onEvent: (HuddleUiEvent) -> Unit, modifier: Modifier = Modifier) {
    val title = when (state.stage) {
        HuddleStage.ENTRY -> "HUDDLE"
        HuddleStage.JOIN -> stringResource(Res.string.orbital_join_heading)
        HuddleStage.NEARBY -> stringResource(Res.string.nearby_heading)
        HuddleStage.ROOM -> stringResource(Res.string.orbital_studio)
        HuddleStage.CANVAS -> stringResource(Res.string.orbital_canvas_heading)
        HuddleStage.TOOLS -> stringResource(Res.string.orbital_tools_heading)
        HuddleStage.HISTORY -> stringResource(Res.string.orbital_history_heading)
    }
    Row(modifier.heightIn(min = 36.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        if (state.stage == HuddleStage.JOIN || state.stage == HuddleStage.TOOLS || state.stage == HuddleStage.HISTORY || (state.stage == HuddleStage.NEARBY && state.canGoBack)) {
            TextButton(onClick = { onEvent(HuddleUiEvent.Back) }, modifier = Modifier.size(48.dp).huddlePointer()) {
                OrbitalVectorIcon(OrbitalIcon.Back, stringResource(Res.string.orbital_back), Modifier.size(18.dp))
            }
        }
        Text(title, style = MaterialTheme.typography.labelSmall, color = HuddleStyle.colors.ink, modifier = Modifier.weight(1f))
        if (state.stage == HuddleStage.NEARBY && state.nearby?.isSupported == true) {
            TextButton(onClick = { onEvent(HuddleUiEvent.EditProfile) }, enabled = !state.isWorking && !state.nearby.isLoadingProfile, modifier = Modifier.huddlePointer(!state.isWorking && !state.nearby.isLoadingProfile)) {
                OrbitalProfilePhoto(state.nearby.profile?.photoBytes.orEmpty(), Modifier.size(32.dp), color = state.nearby.profile?.orbColor ?: com.kotlinfoundation.koko.domain.model.OrbColor.EMERALD, animated = false)
                Spacer(Modifier.width(8.dp))
                Text(stringResource(Res.string.nearby_edit_profile), style = MaterialTheme.typography.labelMedium, color = HuddleStyle.colors.ink)
            }
        }
    }
}

/** Entry has two meaningful choices; only the desktop offers hosting in this milestone. */
@Composable
internal fun OrbitalEntryScene(state: HuddleUiState, onEvent: (HuddleUiEvent) -> Unit, expanded: Boolean, onCreate: () -> Unit, modifier: Modifier = Modifier) {
    BoxWithConstraints(modifier, contentAlignment = Alignment.Center) {
        if (expanded) {
            Row(
                Modifier.widthIn(max = 1100.dp).fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 64.dp, vertical = 64.dp),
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
    Text(stringResource(Res.string.orbital_welcome_title), Modifier.fillMaxWidth(), style = MaterialTheme.typography.titleLarge, textAlign = align, color = HuddleStyle.colors.ink)
    Spacer(Modifier.height(8.dp))
    Text(stringResource(Res.string.orbital_welcome_caption), Modifier.fillMaxWidth(), style = MaterialTheme.typography.bodySmall, textAlign = align, color = HuddleStyle.colors.muted)
}

@Composable
private fun EntryActions(state: HuddleUiState, onEvent: (HuddleUiEvent) -> Unit, onCreate: () -> Unit) {
    Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp)) {
        HuddleAction(stringResource(Res.string.orbital_join_invite), { onEvent(HuddleUiEvent.OpenJoin) }, Modifier.fillMaxWidth(), enabled = !state.isWorking, primary = !state.canHost)
        if (state.canHost) HuddleAction(stringResource(Res.string.huddle_host), onCreate, Modifier.fillMaxWidth(), enabled = !state.isWorking, loading = state.isWorking)
    }
}

/** Invitation entry replaces speculative discovery with the prototype's real join mechanism. */
@Composable
internal fun OrbitalJoinScene(state: HuddleUiState, onEvent: (HuddleUiEvent) -> Unit, expanded: Boolean, modifier: Modifier = Modifier) {
    Box(modifier.imePadding(), contentAlignment = Alignment.Center) {
        if (expanded) {
            Row(Modifier.widthIn(max = 1040.dp).fillMaxWidth().verticalScroll(rememberScrollState()).padding(48.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(100.dp)) {
                Box(Modifier.weight(1f), contentAlignment = Alignment.Center) { OrbitalOrb(Modifier.size(300.dp)) }
                JoinForm(state, onEvent, Modifier.width(390.dp))
            }
        } else {
            Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 24.dp, vertical = 24.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(24.dp)) {
                OrbitalOrb(Modifier.size(144.dp))
                JoinForm(state, onEvent)
            }
        }
    }
}

@Composable
private fun JoinForm(state: HuddleUiState, onEvent: (HuddleUiEvent) -> Unit, modifier: Modifier = Modifier) {
    Column(modifier, verticalArrangement = Arrangement.spacedBy(18.dp)) {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(stringResource(Res.string.orbital_join_title), style = MaterialTheme.typography.titleLarge)
            Text(stringResource(Res.string.orbital_join_caption), style = MaterialTheme.typography.bodySmall, color = HuddleStyle.colors.muted)
        }
        OrbitalConnectionField(stringResource(Res.string.huddle_name), state.displayName, stringResource(Res.string.huddle_name_placeholder), !state.isWorking) { onEvent(HuddleUiEvent.NameChanged(it)) }
        OrbitalConnectionField(stringResource(Res.string.huddle_address), state.connectionText, stringResource(Res.string.huddle_address_placeholder), !state.isWorking) { onEvent(HuddleUiEvent.ConnectionTextChanged(it)) }
        HuddleAction(stringResource(Res.string.huddle_join), { onEvent(HuddleUiEvent.Join) }, Modifier.fillMaxWidth(), enabled = state.canJoin, loading = state.isWorking)
        Text(stringResource(Res.string.huddle_prototype_hint), style = MaterialTheme.typography.labelSmall, color = HuddleStyle.colors.muted)
    }
}

/** Labelled inputs retain standard selection, keyboard and accessibility behaviour. */
@Composable
internal fun OrbitalConnectionField(label: String, value: String, placeholder: String, enabled: Boolean, onValue: (String) -> Unit) {
    val colors = HuddleStyle.colors
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(label, style = MaterialTheme.typography.labelMedium, color = colors.ink)
        OutlinedTextField(
            value = value, onValueChange = onValue,
            modifier = Modifier.fillMaxWidth().semantics { contentDescription = label },
            placeholder = { Text(placeholder, style = MaterialTheme.typography.bodyMedium) },
            textStyle = MaterialTheme.typography.bodyMedium, enabled = enabled, singleLine = true,
            shape = RoundedCornerShape(14.dp),
            colors = OutlinedTextFieldDefaults.colors(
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

/** The room's atmosphere frames actual admitted people and the next canvas action. */
@Composable
internal fun OrbitalRoomScene(state: HuddleUiState, onEvent: (HuddleUiEvent) -> Unit, expanded: Boolean, onInvite: () -> Unit, modifier: Modifier = Modifier) {
    BoxWithConstraints(modifier.clipToBounds(), contentAlignment = Alignment.BottomCenter) {
        val orbitSize = if (expanded) 280.dp else 176.dp
        OrbitalOrb(Modifier.size(orbitSize).align(Alignment.CenterStart).offset(x = -orbitSize * .78f), muted = true)
        OrbitalOrb(Modifier.size(orbitSize).align(Alignment.CenterEnd).offset(x = orbitSize * .78f))
        Column(
            Modifier.widthIn(max = 580.dp).fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = if (expanded) 32.dp else 12.dp, vertical = 12.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(stringResource(Res.string.orbital_studio), style = MaterialTheme.typography.titleLarge, color = Color.White)
            Text(stringResource(Res.string.orbital_room_caption), style = MaterialTheme.typography.bodySmall, color = Color.White.copy(alpha = .88f), textAlign = TextAlign.Center)
            Text(state.room.participants.joinToString(" · ") { it.name }, style = MaterialTheme.typography.bodySmall, color = Color.White.copy(alpha = .9f), textAlign = TextAlign.Center)
            Text(stringResource(Res.string.huddle_participants, state.room.participants.size), style = MaterialTheme.typography.labelSmall, color = Color.White.copy(alpha = .9f))
            if (!state.isConnected) ReconnectNotice(state, onEvent)
            Spacer(Modifier.height(if (expanded) 52.dp else 28.dp))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                if (state.room.isHost) TextButton(onClick = onInvite, modifier = Modifier.huddlePointer()) { Text(stringResource(Res.string.huddle_invite_action), color = Color.White, style = MaterialTheme.typography.bodySmall) }
                Spacer(Modifier.weight(1f))
                TextButton(onClick = { onEvent(HuddleUiEvent.Leave) }, enabled = !state.isWorking, modifier = Modifier.huddlePointer(!state.isWorking)) { Text(stringResource(if (state.room.isHost) Res.string.huddle_end else Res.string.huddle_leave), color = Color.White, style = MaterialTheme.typography.bodySmall) }
            }
            HuddleAction(stringResource(Res.string.orbital_open_canvas), { onEvent(HuddleUiEvent.OpenCanvas) }, Modifier.fillMaxWidth(), enabled = state.hasRoom && !state.isWorking)
        }
    }
}

/** Canvas controls float over the shared surface; no socket or stroke rules live here. */
@Composable
internal fun OrbitalCanvasScene(state: HuddleUiState, onEvent: (HuddleUiEvent) -> Unit, expanded: Boolean, onClear: () -> Unit, onInvite: () -> Unit, modifier: Modifier = Modifier) {
    Row(modifier, horizontalArrangement = Arrangement.spacedBy(if (expanded) 24.dp else 0.dp)) {
        Column(Modifier.weight(1f)) {
            if (!state.isConnected) ReconnectNotice(state, onEvent, Modifier.padding(horizontal = 24.dp, vertical = 8.dp))
            Box(Modifier.weight(1f).fillMaxWidth()) {
                SharedDrawingCanvas(
                    strokes = state.room.board.strokes, pendingPreviews = state.pendingPreviews, draftStroke = state.draftStroke,
                    enabled = state.canDraw, description = stringResource(Res.string.huddle_canvas),
                    onStrokeStarted = { onEvent(HuddleUiEvent.StrokeStarted(it)) },
                    onStrokeMoved = { onEvent(HuddleUiEvent.StrokeMoved(it)) }, onStrokeEnded = { onEvent(HuddleUiEvent.StrokeEnded) },
                    modifier = Modifier.fillMaxSize(),
                )
                Row(Modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                    TextButton(onClick = { onEvent(HuddleUiEvent.OpenRoom) }, modifier = Modifier.huddlePointer()) { Text(stringResource(Res.string.orbital_studio), style = MaterialTheme.typography.bodySmall, color = HuddleStyle.colors.muted) }
                    Spacer(Modifier.weight(1f))
                    Text("100%", style = MaterialTheme.typography.labelSmall, color = HuddleStyle.colors.muted)
                }
                if (state.room.board.strokes.isEmpty() && state.draftStroke == null && state.pendingPreviews.isEmpty() && state.isConnected) {
                    Column(Modifier.align(Alignment.Center).padding(24.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(stringResource(Res.string.huddle_room_empty), style = MaterialTheme.typography.bodyMedium, color = HuddleStyle.colors.muted, textAlign = TextAlign.Center)
                        Text(stringResource(Res.string.huddle_room_empty_hint), style = MaterialTheme.typography.bodySmall, color = HuddleStyle.colors.muted, textAlign = TextAlign.Center)
                    }
                }
                Column(Modifier.align(Alignment.BottomCenter).padding(horizontal = 12.dp, vertical = 20.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OrbitalPigments(state, onEvent)
                    HuddleBrushDock(state, onEvent, onClear, onInvite = onInvite)
                    PenReadout(state)
                }
            }
        }
        if (expanded) {
            Column(Modifier.width(220.dp).verticalScroll(rememberScrollState()).padding(end = 32.dp, top = 12.dp), verticalArrangement = Arrangement.spacedBy(32.dp)) {
                HuddleRoomMembers(state)
                if (state.room.isHost) HuddleAction(stringResource(Res.string.huddle_invite_action), onInvite, Modifier.fillMaxWidth(), primary = false)
                TextButton(onClick = { onEvent(HuddleUiEvent.OpenRoom) }, modifier = Modifier.huddlePointer()) { Text(stringResource(Res.string.orbital_room), style = MaterialTheme.typography.bodySmall) }
            }
        }
    }
}

/** A radial palette and brush width control operate on the same shared pen settings. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun OrbitalToolsScene(state: HuddleUiState, onEvent: (HuddleUiEvent) -> Unit, modifier: Modifier = Modifier) {
    BoxWithConstraints(modifier, contentAlignment = Alignment.Center) {
        val wheelTopGap = (maxHeight * .16f).coerceIn(24.dp, 128.dp)
        Column(
            Modifier.widthIn(max = 420.dp).fillMaxSize().verticalScroll(rememberScrollState())
                .padding(start = 24.dp, end = 24.dp, top = 16.dp, bottom = 104.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            if (!state.isConnected) ReconnectNotice(state, onEvent)
            Spacer(Modifier.height(wheelTopGap))
            OrbitalBrushWheel(state, onEvent)
            Spacer(Modifier.height(20.dp))
            Text(stringResource(Res.string.huddle_tool_pen), style = MaterialTheme.typography.titleLarge)
            Spacer(Modifier.height(8.dp))
            PenReadout(state)
            Spacer(Modifier.height(24.dp))
            val widthLabel = stringResource(Res.string.orbital_brush_width)
            Slider(
                value = state.brushWidth,
                onValueChange = { onEvent(HuddleUiEvent.BrushWidthChanged(it)) },
                valueRange = HuddleUiState.MIN_BRUSH_WIDTH..HuddleUiState.MAX_BRUSH_WIDTH,
                enabled = state.isConnected && !state.isWorking,
                modifier = Modifier.widthIn(max = 260.dp).fillMaxWidth().heightIn(min = 48.dp).huddlePointer(state.isConnected && !state.isWorking).semantics { contentDescription = widthLabel },
                colors = SliderDefaults.colors(thumbColor = HuddleStyle.colors.ink, activeTrackColor = HuddleStyle.colors.green, inactiveTrackColor = HuddleStyle.colors.line),
                thumb = { Box(Modifier.size(12.dp).background(HuddleStyle.colors.ink, CircleShape)) },
                track = { slider ->
                    val colors = HuddleStyle.colors
                    Canvas(Modifier.fillMaxWidth().height(2.dp)) {
                        val y = size.height / 2
                        val fraction = (slider.value - HuddleUiState.MIN_BRUSH_WIDTH) / (HuddleUiState.MAX_BRUSH_WIDTH - HuddleUiState.MIN_BRUSH_WIDTH)
                        drawLine(colors.line, Offset(0f, y), Offset(size.width, y), size.height, StrokeCap.Round)
                        drawLine(colors.green, Offset(0f, y), Offset(size.width * fraction, y), size.height, StrokeCap.Round)
                    }
                },
            )
        }
        HuddleAction(
            stringResource(Res.string.orbital_back_canvas),
            { onEvent(HuddleUiEvent.OpenCanvas) },
            Modifier.align(Alignment.BottomCenter).widthIn(max = 420.dp).fillMaxWidth().padding(12.dp),
        )
    }
}

@Composable
private fun OrbitalBrushWheel(state: HuddleUiState, onEvent: (HuddleUiEvent) -> Unit) {
    BoxWithConstraints(Modifier.widthIn(max = 320.dp).fillMaxWidth()) {
        if (maxWidth < 260.dp) {
            Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(24.dp)) {
                ActivePen(state, onEvent)
                OrbitalPigments(state, onEvent, Modifier.fillMaxWidth())
            }
        } else {
            val controlSize = if (maxWidth >= 300.dp) 56.dp else 48.dp
            val radius = (maxWidth - controlSize) / 2 - 4.dp
            val origin = (maxWidth - controlSize) / 2
            Box(Modifier.fillMaxWidth().aspectRatio(1f)) {
                HuddleUiState.BRUSH_COLORS.forEachIndexed { index, argb ->
                    val angle = (-90 + index * 72) * PI / 180
                    OrbitalGlassButton(
                        icon = OrbitalIcon.Pen,
                        contentDescription = brushDescription(index),
                        onClick = { onEvent(HuddleUiEvent.ColorSelected(argb)) },
                        modifier = Modifier.offset(origin + radius * cos(angle).toFloat(), origin + radius * sin(angle).toFloat()).size(controlSize),
                        selected = state.selectedColor == argb,
                        enabled = state.isConnected && !state.isWorking,
                        tint = Color(argb),
                    )
                }
                ActivePen(state, onEvent, Modifier.align(Alignment.Center))
            }
        }
    }
}

@Composable
private fun ActivePen(state: HuddleUiState, onEvent: (HuddleUiEvent) -> Unit, modifier: Modifier = Modifier) {
    OrbitalGlassButton(
        OrbitalIcon.Pen,
        stringResource(Res.string.orbital_back_canvas),
        { onEvent(HuddleUiEvent.OpenCanvas) },
        modifier.size(104.dp),
        selected = true,
        tint = Color(state.selectedColor),
    )
}

@Composable
private fun PenReadout(state: HuddleUiState) {
    Text(
        stringResource(Res.string.orbital_pen_readout, brushName(HuddleUiState.BRUSH_COLORS.indexOf(state.selectedColor).coerceAtLeast(0)), (state.brushWidth * 1000).roundToInt()),
        style = MaterialTheme.typography.labelSmall,
        color = HuddleStyle.colors.muted,
        textAlign = TextAlign.Center,
    )
}

@Composable
private fun ReconnectNotice(state: HuddleUiState, onEvent: (HuddleUiEvent) -> Unit, modifier: Modifier = Modifier) {
    Column(modifier.fillMaxWidth().background(HuddleStyle.colors.paper, RoundedCornerShape(18.dp)).padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(stringResource(Res.string.huddle_reconnect_title), style = MaterialTheme.typography.labelLarge)
        Text(state.actionError ?: state.room.error ?: stringResource(Res.string.huddle_reconnect_description), style = MaterialTheme.typography.bodySmall, color = HuddleStyle.colors.muted)
        TextButton(enabled = !state.isWorking, onClick = { onEvent(HuddleUiEvent.Reconnect) }, modifier = Modifier.huddlePointer(!state.isWorking)) { Text(stringResource(Res.string.huddle_reconnect)) }
    }
}
