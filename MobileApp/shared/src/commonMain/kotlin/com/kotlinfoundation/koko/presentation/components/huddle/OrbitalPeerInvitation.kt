package com.kotlinfoundation.koko.presentation.components.huddle

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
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
import com.kotlinfoundation.koko.generated.resources.Res
import com.kotlinfoundation.koko.generated.resources.canvas_handoff_reject
import com.kotlinfoundation.koko.generated.resources.nearby_invitation_caption
import com.kotlinfoundation.koko.generated.resources.nearby_invitation_title
import com.kotlinfoundation.koko.generated.resources.nearby_join_activity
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
                Box(Modifier.size(diameter * INVITATION_ORBIT_DIAMETER_SCALE), contentAlignment = Alignment.Center) {
                    Spacer(Modifier.fillMaxSize().border(0.5.dp, Color.White.copy(alpha = .09f), CircleShape))
                    OrbitalProfilePhoto(inviter.photoBytes, Modifier.size(diameter), inviter.orbColor)
                    nearby.profile?.let { guest ->
                        OrbitalProfilePhoto(
                            guest.photoBytes,
                            Modifier
                                .offset(diameter * INVITATION_GUEST_OFFSET_SCALE, -diameter * INVITATION_GUEST_OFFSET_SCALE)
                                .size(diameter * INVITATION_GUEST_DIAMETER_SCALE),
                            guest.orbColor,
                        )
                    }
                }
                Spacer(Modifier.height(22.dp))
                Text(
                    stringResource(Res.string.nearby_invitation_title, inviter.displayName),
                    color = Color.White,
                    style = MaterialTheme.typography.headlineMedium,
                    fontWeight = FontWeight.SemiBold,
                    textAlign = TextAlign.Center,
                )
                Spacer(Modifier.height(4.dp))
                Text(
                    stringResource(Res.string.nearby_invitation_caption),
                    color = Color.LightGray,
                    style = MaterialTheme.typography.titleMedium,
                    textAlign = TextAlign.Center,
                )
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

private const val INVITATION_ORBIT_DIAMETER_SCALE = 1.16f
private const val INVITATION_GUEST_OFFSET_SCALE = .41f
private const val INVITATION_GUEST_DIAMETER_SCALE = .23f
