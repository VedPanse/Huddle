package com.kotlinfoundation.koko.presentation.components.huddle

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.kotlinfoundation.koko.data.repository.NearbySessionTrace
import com.kotlinfoundation.koko.generated.resources.*
import com.kotlinfoundation.koko.presentation.screens.huddle.HuddleUiEvent
import com.kotlinfoundation.koko.presentation.screens.huddle.HuddleUiState
import org.jetbrains.compose.resources.stringResource

@Composable
internal fun OrbitalPeerInvitation(
    state: HuddleUiState,
    onEvent: (HuddleUiEvent) -> Unit,
    modifier: Modifier = Modifier,
) {
    val nearby = state.nearby ?: return
    val invitation = nearby.invitation ?: return
    val inviter = invitation.from.profile
    LaunchedEffect(invitation.id) { NearbySessionTrace.invitation("dialog_composed", invitation.id) }
    HuddleGlassBackdrop(modifier.fillMaxSize(), Modifier.background(Color.Black), Alignment.Center) {
        BoxWithConstraints(contentAlignment = Alignment.Center) {
            val diameter = minOf(maxWidth * .39f, maxHeight * .27f, 196.dp)
            Column(
                Modifier.widthIn(max = 500.dp).verticalScroll(rememberScrollState()).padding(20.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Box(Modifier.size(diameter * 1.16f), contentAlignment = Alignment.Center) {
                    Spacer(Modifier.fillMaxSize().border(0.5.dp, Color.White.copy(alpha = .09f), CircleShape))
                    OrbitalProfilePhoto(inviter.photoBytes, Modifier.size(diameter), inviter.orbColor)
                    nearby.profile?.let { guest ->
                        OrbitalProfilePhoto(guest.photoBytes, Modifier.offset(diameter * .41f, -diameter * .41f).size(diameter * .23f), guest.orbColor)
                    }
                }
                Spacer(Modifier.height(22.dp))
                Text(stringResource(Res.string.nearby_invitation_title, inviter.displayName), color = Color.White,
                    style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.SemiBold, textAlign = TextAlign.Center)
                Spacer(Modifier.height(4.dp))
                Text(stringResource(Res.string.nearby_invitation_caption), color = Color.LightGray,
                    style = MaterialTheme.typography.titleMedium, textAlign = TextAlign.Center)
                Spacer(Modifier.height(28.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    HuddleCompactPill(
                        label = stringResource(Res.string.canvas_handoff_reject),
                        onClick = { onEvent(HuddleUiEvent.PeerInvitationDeclined(invitation.id)) },
                        primary = false,
                    )
                    HuddleCompactPill(
                        label = stringResource(Res.string.nearby_join_activity),
                        onClick = { onEvent(HuddleUiEvent.PeerInvitationAccepted(invitation.id)) },
                        enabled = !state.isWorking,
                    )
                }
            }
        }
    }
}
