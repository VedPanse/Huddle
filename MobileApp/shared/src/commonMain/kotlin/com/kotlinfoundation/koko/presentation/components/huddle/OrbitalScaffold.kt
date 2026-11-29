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
internal fun Modifier.orbitalAtmosphere(stage: HuddleStage): Modifier =
    when (stage) {
        HuddleStage.ROOM -> {
            background(
                Brush.verticalGradient(
                    0f to Color(0xFF9C9685),
                    .25f to Color(0xFF9E7E73),
                    .5f to Color(0xFF4A343D),
                    .69f to Color(0xFF5C2E43),
                    1f to Color(0xFFFF525A),
                ),
            )
        }

        HuddleStage.CANVAS, HuddleStage.HISTORY -> {
            background(Brush.horizontalGradient(listOf(Color.Black, Color(0xFF050D14), Color(0xFF101B36))))
        }

        else -> {
            background(Color.Black)
        }
    }

/** Small app-level labels preserve the reference's quiet top edge. */
@Composable
internal fun OrbitalHeader(
    state: HuddleUiState,
    onEvent: (HuddleUiEvent) -> Unit,
    modifier: Modifier = Modifier,
) {
    val title =
        when (state.stage) {
            HuddleStage.ENTRY -> "HUDDLE"
            HuddleStage.JOIN -> stringResource(Res.string.orbital_join_heading)
            HuddleStage.NEARBY -> stringResource(Res.string.nearby_heading)
            HuddleStage.ROOM -> stringResource(Res.string.orbital_studio)
            HuddleStage.CANVAS -> stringResource(Res.string.orbital_canvas_heading)
            HuddleStage.TOOLS -> stringResource(Res.string.orbital_tools_heading)
            HuddleStage.HISTORY -> stringResource(Res.string.orbital_history_heading)
        }
    Row(
        modifier.heightIn(min = 36.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        if (state.stage == HuddleStage.JOIN || state.stage == HuddleStage.TOOLS || state.stage == HuddleStage.HISTORY ||
            (state.stage == HuddleStage.NEARBY && state.canGoBack)
        ) {
            TextButton(onClick = { onEvent(HuddleUiEvent.Back) }, modifier = Modifier.size(48.dp).huddlePointer()) {
                OrbitalVectorIcon(OrbitalIcon.Back, stringResource(Res.string.orbital_back), Modifier.size(18.dp))
            }
        }
        Text(title, style = MaterialTheme.typography.labelSmall, color = HuddleStyle.colors.ink, modifier = Modifier.weight(1f))
        if (state.stage == HuddleStage.NEARBY && state.nearby?.isSupported == true) {
            TextButton(
                onClick = { onEvent(HuddleUiEvent.EditProfile) },
                enabled = !state.isWorking && !state.nearby.isLoadingProfile,
                modifier =
                    Modifier.huddlePointer(!state.isWorking && !state.nearby.isLoadingProfile),
            ) {
                OrbitalProfilePhoto(
                    state.nearby.profile
                        ?.photoBytes
                        .orEmpty(),
                    Modifier.size(32.dp),
                    color = state.nearby.profile?.orbColor ?: com.kotlinfoundation.koko.domain.model.OrbColor.EMERALD,
                    animated = false,
                )
                Spacer(Modifier.width(8.dp))
                Text(
                    stringResource(Res.string.nearby_edit_profile),
                    style = MaterialTheme.typography.labelMedium,
                    color = HuddleStyle.colors.ink,
                )
            }
        }
    }
}

@Composable
internal fun ReconnectNotice(
    state: HuddleUiState,
    onEvent: (HuddleUiEvent) -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier.fillMaxWidth().background(HuddleStyle.colors.paper, RoundedCornerShape(18.dp)).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Text(stringResource(Res.string.huddle_reconnect_title), style = MaterialTheme.typography.labelLarge)
        Text(
            state.actionError ?: state.room.error ?: stringResource(Res.string.huddle_reconnect_description),
            style = MaterialTheme.typography.bodySmall,
            color = HuddleStyle.colors.muted,
        )
        TextButton(enabled = !state.isWorking, onClick = {
            onEvent(HuddleUiEvent.Reconnect)
        }, modifier = Modifier.huddlePointer(!state.isWorking)) { Text(stringResource(Res.string.huddle_reconnect)) }
    }
}
