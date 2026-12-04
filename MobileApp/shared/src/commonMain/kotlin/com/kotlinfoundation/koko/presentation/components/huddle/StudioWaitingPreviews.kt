package com.kotlinfoundation.koko.presentation.components.huddle

import androidx.compose.runtime.Composable
import androidx.compose.ui.tooling.preview.Preview
import com.kotlinfoundation.koko.designsystem.theme.AppTheme
import com.kotlinfoundation.koko.domain.model.OrbColor
import com.kotlinfoundation.koko.domain.model.PeerProfile
import com.kotlinfoundation.koko.domain.model.drawing.DrawingRoomState
import com.kotlinfoundation.koko.domain.model.drawing.Participant
import com.kotlinfoundation.koko.domain.model.drawing.RoomConnectionStatus
import com.kotlinfoundation.koko.domain.model.nearby.NearbyActivityPhase
import com.kotlinfoundation.koko.domain.model.nearby.NearbyActivityState
import com.kotlinfoundation.koko.domain.model.nearby.NearbyInvitationStatus
import com.kotlinfoundation.koko.domain.model.nearby.NearbyInvitee
import com.kotlinfoundation.koko.domain.model.nearby.NearbyPeopleState
import com.kotlinfoundation.koko.domain.model.nearby.NearbyPerson
import com.kotlinfoundation.koko.presentation.screens.huddle.HuddleScreen
import com.kotlinfoundation.koko.presentation.screens.huddle.HuddleStage
import com.kotlinfoundation.koko.presentation.screens.huddle.HuddleUiState

@Preview(device = "spec:width=390dp,height=844dp,dpi=160")
@Composable
@Suppress("unused") // Invoked reflectively by IDE previews and the screenshot scanner.
private fun WaitingRoomPhonePreview() = StudioWaitingPreview(host = false)

@Preview(device = "spec:width=1200dp,height=840dp,dpi=160")
@Composable
@Suppress("unused") // Invoked reflectively by IDE previews and the screenshot scanner.
private fun WaitingRoomDesktopPreview() = StudioWaitingPreview(host = false)

@Preview(device = "spec:width=390dp,height=844dp,dpi=160")
@Composable
@Suppress("unused") // Invoked reflectively by IDE previews and the screenshot scanner.
private fun InvitingPeoplePhonePreview() = StudioWaitingPreview(host = true)

@Preview(device = "spec:width=1200dp,height=840dp,dpi=160")
@Composable
@Suppress("unused") // Invoked reflectively by IDE previews and the screenshot scanner.
private fun InvitingPeopleDesktopPreview() = StudioWaitingPreview(host = true)

@Composable
private fun StudioWaitingPreview(host: Boolean) {
    AppTheme { HuddleScreen(studioPreviewState(host), {}) }
}

/** Display-only admission fixtures; no native transport, credentials or persistence are created. */
private fun studioPreviewState(host: Boolean): HuddleUiState {
    val owner = PeerProfile("studio-owner", "Ved", orbColor = OrbColor.EMERALD)
    val mac = PeerProfile("studio-mac", "Mac", orbColor = OrbColor.GLACIER)
    val alex = PeerProfile("studio-alex", "Alex", orbColor = OrbColor.LAVA)
    val mia = PeerProfile("studio-mia", "Mia", orbColor = OrbColor.VIOLET)
    val targets =
        listOf(
            NearbyInvitee(mac, NearbyInvitationStatus.JOINED),
            NearbyInvitee(alex, NearbyInvitationStatus.INVITED),
            NearbyInvitee(mia, NearbyInvitationStatus.DECLINED),
        )
    val profile = if (host) owner else mac
    return HuddleUiState(
        stage = if (host) HuddleStage.NEARBY else HuddleStage.ROOM,
        displayName = profile.displayName,
        selectedNearbyProfileIds = if (host) targets.map { it.profile.id }.toSet() else emptySet(),
        nearby =
            NearbyPeopleState(
                profile = profile,
                isLoadingProfile = false,
                people =
                    if (host) {
                        targets.map { NearbyPerson("endpoint-${it.profile.id}", it.profile) }
                    } else {
                        listOf(NearbyPerson("endpoint-${owner.id}", owner))
                    },
                activity =
                    NearbyActivityState(
                        id = "studio-preview",
                        hostProfileId = owner.id,
                        phase = NearbyActivityPhase.WAITING,
                        invitees = if (host) targets else emptyList(),
                    ),
            ),
        room =
            DrawingRoomState(
                status = RoomConnectionStatus.CONNECTED,
                participants = listOf(Participant(owner.id, owner.displayName), Participant(mac.id, mac.displayName)),
                participantId = profile.id,
                isHost = host,
            ),
    )
}

@Preview(device = "spec:width=390dp,height=844dp,dpi=160")
@Composable
@Suppress("unused") // Invoked reflectively by IDE previews and the screenshot scanner.
private fun InvitationPhonePreview() = InvitationPreview()

@Preview(device = "spec:width=1200dp,height=840dp,dpi=160")
@Composable
@Suppress("unused") // Invoked reflectively by IDE previews and the screenshot scanner.
private fun InvitationDesktopPreview() = InvitationPreview()

@Composable
private fun InvitationPreview() {
    val state = studioPreviewState(false)
    val host = NearbyPerson("host", PeerProfile("host-profile", "Ved"))
    val invitation =
        com.kotlinfoundation.koko.domain.model.nearby
            .NearbyInvitation("preview", host)
    AppTheme { HuddleScreen(state.copy(nearby = state.nearby!!.copy(invitation = invitation)), {}) }
}
