package com.kotlinfoundation.koko.presentation.components.huddle

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.kotlinfoundation.koko.generated.resources.Res
import com.kotlinfoundation.koko.generated.resources.huddle_end
import com.kotlinfoundation.koko.generated.resources.huddle_invite_action
import com.kotlinfoundation.koko.generated.resources.huddle_leave
import com.kotlinfoundation.koko.generated.resources.huddle_participants
import com.kotlinfoundation.koko.generated.resources.orbital_open_canvas
import com.kotlinfoundation.koko.generated.resources.orbital_room_caption
import com.kotlinfoundation.koko.generated.resources.orbital_studio
import com.kotlinfoundation.koko.generated.resources.studio_waiting_caption
import com.kotlinfoundation.koko.generated.resources.studio_waiting_generic
import com.kotlinfoundation.koko.presentation.screens.huddle.HuddleUiEvent
import com.kotlinfoundation.koko.presentation.screens.huddle.HuddleUiState
import org.jetbrains.compose.resources.stringResource

/** Accepted people wait here until their host publishes the selected canvas. */
@Composable
internal fun OrbitalRoomScene(
    state: HuddleUiState,
    onEvent: (HuddleUiEvent) -> Unit,
    expanded: Boolean,
    onInvite: () -> Unit,
    modifier: Modifier = Modifier,
) {
    BoxWithConstraints(modifier.clipToBounds().testTag("shared-studio-room"), contentAlignment = Alignment.BottomCenter) {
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
            SharedStudioCaption(state)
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
            OrbitalRoomActions(state, onEvent, onInvite)
            if (state.canOpenCanvas) {
                HuddleAction(
                    stringResource(Res.string.orbital_open_canvas),
                    { onEvent(HuddleUiEvent.OpenCanvas) },
                    Modifier.fillMaxWidth(),
                    enabled = !state.isWorking,
                )
            }
        }
    }
}

@Composable
private fun SharedStudioCaption(state: HuddleUiState) {
    val hostId = state.nearby?.activity?.hostProfileId
    val hostName =
        state.room.participants
            .firstOrNull { it.id == hostId }
            ?.name
    val caption =
        when {
            !state.isWaitingStudio -> stringResource(Res.string.orbital_room_caption)
            hostName == null -> stringResource(Res.string.studio_waiting_generic)
            else -> stringResource(Res.string.studio_waiting_caption, hostName)
        }
    Text(
        caption,
        style = MaterialTheme.typography.bodySmall,
        color = Color.White.copy(alpha = .88f),
        textAlign = TextAlign.Center,
    )
}

@Composable
private fun OrbitalRoomActions(
    state: HuddleUiState,
    onEvent: (HuddleUiEvent) -> Unit,
    onInvite: () -> Unit,
) {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
        if (state.room.isHost && !state.isWaitingStudio) {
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
}
