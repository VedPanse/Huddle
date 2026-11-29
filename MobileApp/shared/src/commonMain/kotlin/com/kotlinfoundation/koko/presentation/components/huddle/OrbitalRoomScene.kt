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

/** The room's atmosphere frames actual admitted people and the next canvas action. */
@Composable
internal fun OrbitalRoomScene(
    state: HuddleUiState,
    onEvent: (HuddleUiEvent) -> Unit,
    expanded: Boolean,
    onInvite: () -> Unit,
    modifier: Modifier = Modifier,
) {
    BoxWithConstraints(modifier.clipToBounds(), contentAlignment = Alignment.BottomCenter) {
        val orbitSize = if (expanded) 280.dp else 176.dp
        OrbitalOrb(Modifier.size(orbitSize).align(Alignment.CenterStart).offset(x = -orbitSize * .78f), muted = true)
        OrbitalOrb(Modifier.size(orbitSize).align(Alignment.CenterEnd).offset(x = orbitSize * .78f))
        Column(
            Modifier
                .widthIn(max = 580.dp)
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = if (expanded) 32.dp else 12.dp, vertical = 12.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(stringResource(Res.string.orbital_studio), style = MaterialTheme.typography.titleLarge, color = Color.White)
            Text(
                stringResource(Res.string.orbital_room_caption),
                style = MaterialTheme.typography.bodySmall,
                color = Color.White.copy(alpha = .88f),
                textAlign = TextAlign.Center,
            )
            Text(
                state.room.participants.joinToString(" · ") {
                    it.name
                },
                style = MaterialTheme.typography.bodySmall,
                color = Color.White.copy(alpha = .9f),
                textAlign = TextAlign.Center,
            )
            Text(
                stringResource(Res.string.huddle_participants, state.room.participants.size),
                style = MaterialTheme.typography.labelSmall,
                color = Color.White.copy(alpha = .9f),
            )
            if (!state.isConnected) ReconnectNotice(state, onEvent)
            Spacer(Modifier.height(if (expanded) 52.dp else 28.dp))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                if (state.room.isHost) {
                    TextButton(onClick = onInvite, modifier = Modifier.huddlePointer()) {
                        Text(
                            stringResource(Res.string.huddle_invite_action),
                            color = Color.White,
                            style = MaterialTheme.typography.bodySmall,
                        )
                    }
                }
                Spacer(Modifier.weight(1f))
                TextButton(
                    onClick = { onEvent(HuddleUiEvent.Leave) },
                    enabled = !state.isWorking,
                    modifier = Modifier.huddlePointer(!state.isWorking),
                ) {
                    Text(
                        stringResource(if (state.room.isHost) Res.string.huddle_end else Res.string.huddle_leave),
                        color = Color.White,
                        style = MaterialTheme.typography.bodySmall,
                    )
                }
            }
            HuddleAction(
                stringResource(Res.string.orbital_open_canvas),
                { onEvent(HuddleUiEvent.OpenCanvas) },
                Modifier.fillMaxWidth(),
                enabled =
                    state.hasRoom && !state.isWorking,
            )
        }
    }
}
