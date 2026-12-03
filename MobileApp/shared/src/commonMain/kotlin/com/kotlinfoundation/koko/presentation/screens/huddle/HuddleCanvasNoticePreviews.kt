package com.kotlinfoundation.koko.presentation.screens.huddle

import androidx.compose.runtime.Composable
import androidx.compose.ui.tooling.preview.Preview
import com.kotlinfoundation.koko.designsystem.theme.AppTheme
import com.kotlinfoundation.koko.domain.model.PeerProfile
import com.kotlinfoundation.koko.domain.model.drawing.DrawingRoomState
import com.kotlinfoundation.koko.domain.model.drawing.Participant
import com.kotlinfoundation.koko.domain.model.drawing.RoomConnectionStatus
import com.kotlinfoundation.koko.domain.model.nearby.NearbyPeopleState
import com.kotlinfoundation.koko.presentation.screens.canvasworkspace.CanvasWorkspaceSharedState
import com.kotlinfoundation.koko.presentation.screens.canvasworkspace.CanvasWorkspaceUiState

@Preview(device = "spec:width=390dp,height=844dp,dpi=160")
@Composable
@Suppress("unused") // Invoked by IDE previews and the local screenshot scanner.
private fun HuddleCanvasNoticePhonePreview() {
    AppTheme { HuddleScreen(canvasNoticePreview(), {}) }
}

@Preview(device = "spec:width=1280dp,height=900dp,dpi=160")
@Composable
@Suppress("unused") // Invoked by IDE previews and the local screenshot scanner.
private fun HuddleCanvasNoticeDesktopPreview() {
    AppTheme { HuddleScreen(canvasNoticePreview(), {}) }
}

private fun canvasNoticePreview() = HuddleUiState(
    stage = HuddleStage.CANVAS,
    nearby = NearbyPeopleState(profile = PeerProfile("ved", "Ved"), isLoadingProfile = false),
    room = DrawingRoomState(
        status = RoomConnectionStatus.DISCONNECTED,
        participants = listOf(Participant("ved", "Ved")),
        participantId = "ved",
        error = "The Bluetooth connection closed.",
    ),
    workspace = CanvasWorkspaceUiState(
        shared = CanvasWorkspaceSharedState(
            readOnly = true,
            recoveryMessage = "Waiting for another nearby participant to confirm the latest shared work. Your canvas stays here.",
        ),
        error = "Wait for the huddle's recovery quorum before editing.",
    ),
)
