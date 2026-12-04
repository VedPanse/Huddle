package com.kotlinfoundation.koko.presentation.components.huddle

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.kotlinfoundation.koko.domain.model.PeerProfile
import com.kotlinfoundation.koko.domain.model.nearby.NearbyActivityPhase
import com.kotlinfoundation.koko.domain.model.nearby.NearbyInvitationStatus
import com.kotlinfoundation.koko.generated.resources.Res
import com.kotlinfoundation.koko.generated.resources.nearby_connect_person
import com.kotlinfoundation.koko.generated.resources.nearby_declined
import com.kotlinfoundation.koko.generated.resources.nearby_invitation_expired
import com.kotlinfoundation.koko.generated.resources.nearby_invitation_failed
import com.kotlinfoundation.koko.generated.resources.nearby_invited
import com.kotlinfoundation.koko.generated.resources.nearby_joined
import com.kotlinfoundation.koko.generated.resources.nearby_left_studio
import com.kotlinfoundation.koko.generated.resources.nearby_remove_person
import com.kotlinfoundation.koko.generated.resources.nearby_retry_invitation
import com.kotlinfoundation.koko.generated.resources.nearby_sending
import com.kotlinfoundation.koko.generated.resources.nearby_unavailable_person
import com.kotlinfoundation.koko.presentation.screens.huddle.HuddleUiEvent
import com.kotlinfoundation.koko.presentation.screens.huddle.HuddleUiState
import org.jetbrains.compose.resources.stringResource

internal fun nearbyIdentities(state: HuddleUiState): List<NearbyIdentityUiState> {
    val nearby = state.nearby ?: return emptyList()
    val targets =
        if (state.isWaitingStudio && state.isStudioHost) {
            nearby.activity
                ?.invitees
                .orEmpty()
                .associateBy { it.profile.id }
        } else {
            emptyMap()
        }
    val directory = nearby.people.associateBy { it.profile.id }
    val profiles = (nearby.people.map { it.profile } + targets.values.map { it.profile }).distinctBy { it.id }
    val members =
        state.room.participants
            .map { it.id }
            .toSet()
    return profiles.map { profile ->
        val person = directory[profile.id]
        val target = targets[profile.id]
        NearbyIdentityUiState(
            profile = profile,
            endpointId = person?.endpointId,
            selected = target != null || profile.id in state.selectedNearbyProfileIds,
            joined = profile.id in members,
            status =
                when {
                    profile.id in state.invitingProfileIds -> NearbyInvitationStatus.SENDING
                    target != null -> target.status
                    person?.endpointId in nearby.outgoingInvitations -> NearbyInvitationStatus.INVITED
                    else -> null
                },
        )
    }
}

/** Invitations expose their own progress; the rest of the directory remains interactive. */
@Composable
internal fun OrbitalPeopleRail(
    state: HuddleUiState,
    onEvent: (HuddleUiEvent) -> Unit,
) {
    LazyRow(
        Modifier.fillMaxWidth().testTag("nearby-people-rail"),
        horizontalArrangement = Arrangement.spacedBy(12.dp, Alignment.CenterHorizontally),
    ) {
        items(nearbyIdentities(state), key = { it.profile.id }) { person ->
            NearbyIdentityAction(person, state, onEvent)
        }
    }
}

@Composable
private fun NearbyIdentityAction(
    person: NearbyIdentityUiState,
    state: HuddleUiState,
    onEvent: (HuddleUiEvent) -> Unit,
) {
    val forming = state.isWaitingStudio && state.isStudioHost
    Column(Modifier.width(88.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        NearbyIdentityButton(person, state, onEvent)
        if (forming && person.canRetry) {
            TextButton(
                onClick = { onEvent(HuddleUiEvent.RetryPeerInvitation(person.profile.id)) },
                enabled = !state.isWorking,
                modifier = Modifier.huddlePointer(!state.isWorking).testTag("nearby-retry-${person.profile.id}"),
            ) {
                Text(stringResource(Res.string.nearby_retry_invitation), style = MaterialTheme.typography.labelSmall)
            }
        }
    }
}

@Composable
private fun NearbyIdentityButton(
    person: NearbyIdentityUiState,
    state: HuddleUiState,
    onEvent: (HuddleUiEvent) -> Unit,
) {
    val action = invitationAction(person, state)
    val enabled = canInvokeInvitationAction(person, state, action)
    val description =
        stringResource(
            if (action is HuddleUiEvent.RemoveWaitingInvitee) Res.string.nearby_remove_person else Res.string.nearby_connect_person,
            person.profile.displayName,
        )
    val status = person.status?.let { invitationStatusLabel(it) }
    Surface(
        onClick = { action?.let(onEvent) },
        enabled = enabled,
        color = Color.Transparent,
        modifier =
            Modifier.fillMaxWidth().heightIn(min = 84.dp).huddlePointer(enabled).semantics {
                contentDescription = description
                selected = person.selected || person.pending || person.joined
                status?.let { stateDescription = it }
            },
    ) { NearbyIdentityLabel(person.profile, status) }
}

private fun invitationAction(
    person: NearbyIdentityUiState,
    state: HuddleUiState,
): HuddleUiEvent? =
    if (state.isWaitingStudio && state.isStudioHost && person.selected) {
        HuddleUiEvent.RemoveWaitingInvitee(person.profile.id)
    } else {
        person.endpointId?.let { HuddleUiEvent.PeerSelected(it) }
    }

private fun canInvokeInvitationAction(
    person: NearbyIdentityUiState,
    state: HuddleUiState,
    action: HuddleUiEvent?,
): Boolean {
    if (state.isWorking || action == null) return false
    return if (state.nearby?.activity?.phase == NearbyActivityPhase.CANVAS) {
        !person.pending
    } else if (action is HuddleUiEvent.RemoveWaitingInvitee) {
        person.status != NearbyInvitationStatus.SENDING
    } else {
        !person.pending && !person.joined && (!state.hasRoom || state.room.isHost)
    }
}

@Composable
private fun NearbyIdentityLabel(
    profile: PeerProfile,
    status: String?,
) {
    Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp)) {
        OrbitalOrb(Modifier.size(56.dp), color = profile.orbColor, animateSmall = true)
        Text(
            profile.displayName,
            style = MaterialTheme.typography.bodySmall,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            textAlign = TextAlign.Center,
        )
        status?.let {
            Text(it, style = MaterialTheme.typography.labelSmall, color = HuddleStyle.colors.muted, textAlign = TextAlign.Center)
        }
    }
}

@Composable
internal fun invitationStatusLabel(status: NearbyInvitationStatus): String =
    stringResource(
        when (status) {
            NearbyInvitationStatus.SENDING -> Res.string.nearby_sending
            NearbyInvitationStatus.INVITED -> Res.string.nearby_invited
            NearbyInvitationStatus.JOINED -> Res.string.nearby_joined
            NearbyInvitationStatus.DECLINED -> Res.string.nearby_declined
            NearbyInvitationStatus.EXPIRED -> Res.string.nearby_invitation_expired
            NearbyInvitationStatus.FAILED -> Res.string.nearby_invitation_failed
            NearbyInvitationStatus.LEFT -> Res.string.nearby_left_studio
            NearbyInvitationStatus.UNAVAILABLE -> Res.string.nearby_unavailable_person
        },
    )
