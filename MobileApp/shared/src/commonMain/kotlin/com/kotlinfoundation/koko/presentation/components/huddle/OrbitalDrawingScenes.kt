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

/** Canvas controls float over the shared surface; no socket or stroke rules live here. */
@Composable
internal fun OrbitalCanvasScene(
    state: HuddleUiState,
    onEvent: (HuddleUiEvent) -> Unit,
    expanded: Boolean,
    onClear: () -> Unit,
    onInvite: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Row(modifier, horizontalArrangement = Arrangement.spacedBy(if (expanded) 24.dp else 0.dp)) {
        Column(Modifier.weight(1f)) {
            if (!state.isConnected) ReconnectNotice(state, onEvent, Modifier.padding(horizontal = 24.dp, vertical = 8.dp))
            Box(Modifier.weight(1f).fillMaxWidth()) {
                SharedDrawingCanvas(
                    strokes = state.room.board.strokes,
                    pendingPreviews = state.pendingPreviews,
                    draftStroke = state.draftStroke,
                    enabled = state.canDraw,
                    description = stringResource(Res.string.huddle_canvas),
                    onStrokeStarted = { onEvent(HuddleUiEvent.StrokeStarted(it)) },
                    onStrokeMoved = { onEvent(HuddleUiEvent.StrokeMoved(it)) },
                    onStrokeEnded = { onEvent(HuddleUiEvent.StrokeEnded) },
                    modifier = Modifier.fillMaxSize(),
                )
                Row(Modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                    TextButton(onClick = {
                        onEvent(HuddleUiEvent.OpenRoom)
                    }, modifier = Modifier.huddlePointer()) {
                        Text(
                            stringResource(Res.string.orbital_studio),
                            style = MaterialTheme.typography.bodySmall,
                            color = HuddleStyle.colors.muted,
                        )
                    }
                    Spacer(Modifier.weight(1f))
                    Text("100%", style = MaterialTheme.typography.labelSmall, color = HuddleStyle.colors.muted)
                }
                if (state.room.board.strokes
                        .isEmpty() && state.draftStroke == null && state.pendingPreviews.isEmpty() && state.isConnected
                ) {
                    Column(
                        Modifier.align(Alignment.Center).padding(24.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Text(
                            stringResource(Res.string.huddle_room_empty),
                            style = MaterialTheme.typography.bodyMedium,
                            color = HuddleStyle.colors.muted,
                            textAlign = TextAlign.Center,
                        )
                        Text(
                            stringResource(Res.string.huddle_room_empty_hint),
                            style = MaterialTheme.typography.bodySmall,
                            color = HuddleStyle.colors.muted,
                            textAlign = TextAlign.Center,
                        )
                    }
                }
                Column(
                    Modifier.align(Alignment.BottomCenter).padding(horizontal = 12.dp, vertical = 20.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    OrbitalPigments(state, onEvent)
                    HuddleBrushDock(state, onEvent, onClear, onInvite = onInvite)
                    PenReadout(state)
                }
            }
        }
        if (expanded) {
            Column(
                Modifier.width(220.dp).verticalScroll(rememberScrollState()).padding(end = 32.dp, top = 12.dp),
                verticalArrangement = Arrangement.spacedBy(32.dp),
            ) {
                HuddleRoomMembers(state)
                if (state.room.isHost) {
                    HuddleAction(
                        stringResource(Res.string.huddle_invite_action),
                        onInvite,
                        Modifier.fillMaxWidth(),
                        primary = false,
                    )
                }
                TextButton(onClick = {
                    onEvent(HuddleUiEvent.OpenRoom)
                }, modifier = Modifier.huddlePointer()) {
                    Text(
                        stringResource(Res.string.orbital_room),
                        style = MaterialTheme.typography.bodySmall,
                    )
                }
            }
        }
    }
}

/** A radial palette and brush width control operate on the same shared pen settings. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun OrbitalToolsScene(
    state: HuddleUiState,
    onEvent: (HuddleUiEvent) -> Unit,
    modifier: Modifier = Modifier,
) {
    BoxWithConstraints(modifier, contentAlignment = Alignment.Center) {
        val wheelTopGap = (maxHeight * .16f).coerceIn(24.dp, 128.dp)
        Column(
            Modifier
                .widthIn(max = 420.dp)
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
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
                modifier =
                    Modifier
                        .widthIn(max = 260.dp)
                        .fillMaxWidth()
                        .heightIn(min = 48.dp)
                        .huddlePointer(state.isConnected && !state.isWorking)
                        .semantics { contentDescription = widthLabel },
                colors =
                    SliderDefaults.colors(
                        thumbColor = HuddleStyle.colors.ink,
                        activeTrackColor = HuddleStyle.colors.green,
                        inactiveTrackColor = HuddleStyle.colors.line,
                    ),
                thumb = { Box(Modifier.size(12.dp).background(HuddleStyle.colors.ink, CircleShape)) },
                track = { slider ->
                    val colors = HuddleStyle.colors
                    Canvas(Modifier.fillMaxWidth().height(2.dp)) {
                        val y = size.height / 2
                        val fraction =
                            (slider.value - HuddleUiState.MIN_BRUSH_WIDTH) / (HuddleUiState.MAX_BRUSH_WIDTH - HuddleUiState.MIN_BRUSH_WIDTH)
                        drawLine(colors.line, Offset(0f, y), Offset(size.width, y), size.height, StrokeCap.Round)
                        drawLine(colors.green, Offset(0f, y), Offset(size.width * fraction, y), size.height, StrokeCap.Round)
                    }
                },
            )
        }
        HuddleAction(
            stringResource(Res.string.orbital_back_canvas),
            { onEvent(HuddleUiEvent.OpenCanvas) },
            Modifier
                .align(Alignment.BottomCenter)
                .widthIn(max = 420.dp)
                .fillMaxWidth()
                .padding(12.dp),
        )
    }
}

@Composable
private fun OrbitalBrushWheel(
    state: HuddleUiState,
    onEvent: (HuddleUiEvent) -> Unit,
) {
    BoxWithConstraints(Modifier.widthIn(max = 320.dp).fillMaxWidth()) {
        if (maxWidth < 260.dp) {
            Column(
                Modifier.fillMaxWidth(),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(24.dp),
            ) {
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
                        modifier =
                            Modifier
                                .offset(
                                    origin + radius * cos(angle).toFloat(),
                                    origin + radius * sin(angle).toFloat(),
                                ).size(controlSize),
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
private fun ActivePen(
    state: HuddleUiState,
    onEvent: (HuddleUiEvent) -> Unit,
    modifier: Modifier = Modifier,
) {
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
        stringResource(
            Res.string.orbital_pen_readout,
            brushName(HuddleUiState.BRUSH_COLORS.indexOf(state.selectedColor).coerceAtLeast(0)),
            (
                state.brushWidth *
                    1000
            ).roundToInt(),
        ),
        style = MaterialTheme.typography.labelSmall,
        color = HuddleStyle.colors.muted,
        textAlign = TextAlign.Center,
    )
}
