package com.kotlinfoundation.koko.presentation.screens.huddle

import com.kotlinfoundation.koko.domain.model.CanvasSavedWorkSummary
import com.kotlinfoundation.koko.domain.model.HuddleHistory
import com.kotlinfoundation.koko.domain.model.HuddleHistorySummary
import com.kotlinfoundation.koko.domain.model.OrbColor
import com.kotlinfoundation.koko.domain.model.drawing.DrawingPoint
import com.kotlinfoundation.koko.domain.model.drawing.DrawingRoomState
import com.kotlinfoundation.koko.domain.model.drawing.DrawingStroke
import com.kotlinfoundation.koko.domain.model.drawing.RoomConnectionStatus
import com.kotlinfoundation.koko.domain.model.nearby.NearbyActivityPhase
import com.kotlinfoundation.koko.domain.model.nearby.NearbyCrashRecoveryStage
import com.kotlinfoundation.koko.domain.model.nearby.NearbyCrashRecoveryState
import com.kotlinfoundation.koko.domain.model.nearby.NearbyPeopleState
import com.kotlinfoundation.koko.presentation.screens.canvasworkspace.CanvasWorkspaceUiEvent
import com.kotlinfoundation.koko.presentation.screens.canvasworkspace.CanvasWorkspaceUiState
import com.kotlinfoundation.koko.presentation.screens.huddlegroup.HuddleGroupUiEvent
import com.kotlinfoundation.koko.presentation.screens.huddlegroup.HuddleGroupUiState
import io.github.vinceglb.filekit.PlatformFile

/** Everything needed to render the prototype, without a socket or platform dependency. */
data class HuddleUiState(
    val stage: HuddleStage = HuddleStage.ENTRY,
    val nearby: NearbyPeopleState? = null,
    val selectedNearbyProfileIds: Set<String> = emptySet(),
    val invitingProfileIds: Set<String> = emptySet(),
    val group: HuddleGroupUiState = HuddleGroupUiState(),
    val isEditingProfile: Boolean = false,
    val profilePhoto: List<Byte> = emptyList(),
    val profileOrbColor: OrbColor = OrbColor.EMERALD,
    val history: List<HuddleHistorySummary> = emptyList(),
    val hasMoreHistory: Boolean = false,
    val isLoadingHistory: Boolean = false,
    val selectedHistory: HuddleHistory? = null,
    val workspace: CanvasWorkspaceUiState = CanvasWorkspaceUiState(),
    val savedCanvases: List<CanvasSavedWorkSummary> = emptyList(),
    val hasMoreCanvases: Boolean = false,
    val isPrivateCanvas: Boolean = false,
    val displayName: String = "Guest",
    val connectionText: String = "",
    val canHost: Boolean = false,
    val room: DrawingRoomState = DrawingRoomState(),
    val selectedColor: Long = BRUSH_COLORS[1],
    val brushWidth: Float = DEFAULT_BRUSH_WIDTH,
    val draftStroke: DrawingStroke? = null,
    val pendingPreviews: List<DrawingStroke> = emptyList(),
    val isWorking: Boolean = false,
    val isLeavingHuddle: Boolean = false,
    val isBrowsingCanvas: Boolean = false,
    val actionError: String? = null,
    val recovery: NearbyCrashRecoveryState = NearbyCrashRecoveryState(),
) {
    val needsRecoveryPeers: Boolean
        get() =
            recovery.stage == NearbyCrashRecoveryStage.WAITING_FOR_QUORUM &&
                recovery.requiredVoters > 0 && recovery.availableVoters < recovery.requiredVoters
    val isConnected: Boolean get() = room.status == RoomConnectionStatus.CONNECTED
    val hasRoom: Boolean get() = isConnected || room.participants.any { it.id == room.participantId }
    val isWaitingStudio: Boolean get() = nearby?.activity?.phase == NearbyActivityPhase.WAITING
    val isStudioHost: Boolean get() = nearby?.activity?.let { it.hostProfileId == nearby.profile?.id } == true
    val canOpenCanvas: Boolean get() = hasRoom && (nearby == null || nearby.activity?.phase == NearbyActivityPhase.CANVAS)
    val canDraw: Boolean
        get() =
            stage == HuddleStage.CANVAS && isConnected && !isWorking && !isWaitingStudio && !workspace.inputPaused &&
                (nearby == null || (workspace.shared.isConnected && workspace.canEdit))
    val canJoin: Boolean get() = nearby == null && canStartRoom && displayName.isNotBlank() && connectionText.isNotBlank() && !isWorking
    val canCreate: Boolean get() = nearby == null && canStartRoom && canHost && displayName.isNotBlank() && !isWorking
    val canCreateHuddle: Boolean
        get() {
            val directory = nearby ?: return false
            return canOpenCanvas || (isWaitingStudio && isStudioHost) || selectedNearbyProfileIds.isNotEmpty() ||
                invitingProfileIds.isNotEmpty() || directory.outgoingInvitations.isNotEmpty()
        }
    val canGoBack: Boolean
        get() =
            stage != HuddleStage.ENTRY &&
                (stage != HuddleStage.NEARBY || (hasRoom && !isWaitingStudio))

    private val canStartRoom: Boolean
        get() = room.status == RoomConnectionStatus.IDLE || (room.status == RoomConnectionStatus.DISCONNECTED && !hasRoom)

    companion object {
        val BRUSH_COLORS: List<Long> = listOf(0xFFF2F1EB, 0xFFA9F4C5, 0xFF93ACFF, 0xFFFF8E91, 0xFFF7D28C)
        const val DEFAULT_BRUSH_WIDTH = 0.006f
        const val MIN_BRUSH_WIDTH = 0.002f
        const val MAX_BRUSH_WIDTH = 0.016f
    }
}

/** Presentation destinations within one room session; changing views never creates a socket. */
enum class HuddleStage { ENTRY, JOIN, NEARBY, GROUP, ROOM, CANVAS, TOOLS, HISTORY }

/** A retained admission snapshot still represents a room when an intermediate status is conflated. */
internal fun HuddleUiState.withRoomState(room: DrawingRoomState): HuddleUiState {
    val next = copy(room = room)
    val entryStage = stage == HuddleStage.ENTRY || stage == HuddleStage.JOIN
    return next.copy(
        stage =
            when {
                next.hasRoom && entryStage -> {
                    HuddleStage.ROOM
                }

                room.status == RoomConnectionStatus.IDLE && !isPrivateCanvas && !entryStage && stage != HuddleStage.NEARBY &&
                    stage != HuddleStage.HISTORY && stage != HuddleStage.GROUP -> {
                    if (nearby !=
                        null
                    ) {
                        HuddleStage.NEARBY
                    } else {
                        HuddleStage.ENTRY
                    }
                }

                else -> {
                    stage
                }
            },
    )
}

/** User intent only; the ViewModel owns stroke identity, scheduling, and room actions. */
sealed interface HuddleUiEvent {
    data object CancelWaitingHuddle : HuddleUiEvent

    data class RetryPeerInvitation(
        val profileId: String,
    ) : HuddleUiEvent

    data class RemoveWaitingInvitee(
        val profileId: String,
    ) : HuddleUiEvent

    data class Group(
        val event: HuddleGroupUiEvent,
    ) : HuddleUiEvent

    data class NameChanged(
        val value: String,
    ) : HuddleUiEvent

    data class ConnectionTextChanged(
        val value: String,
    ) : HuddleUiEvent

    data class ColorSelected(
        val argb: Long,
    ) : HuddleUiEvent

    data class BrushWidthChanged(
        val value: Float,
    ) : HuddleUiEvent

    data class PeerSelected(
        val endpointId: String,
    ) : HuddleUiEvent

    data class PeerInvitationAccepted(
        val id: String,
    ) : HuddleUiEvent

    data class PeerInvitationDeclined(
        val id: String,
    ) : HuddleUiEvent

    data class ProfilePhotoSelected(
        val file: PlatformFile,
    ) : HuddleUiEvent

    data class ProfileOrbColorSelected(
        val color: OrbColor,
    ) : HuddleUiEvent

    data class HistorySelected(
        val id: String,
    ) : HuddleUiEvent

    data class Workspace(
        val event: CanvasWorkspaceUiEvent,
    ) : HuddleUiEvent

    data class SavedCanvasSelected(
        val id: String,
    ) : HuddleUiEvent

    data object LoadMoreCanvases : HuddleUiEvent

    data object DuplicateSavedCanvas : HuddleUiEvent

    data object NewPrivateCanvas : HuddleUiEvent

    data object LoadMoreHistory : HuddleUiEvent

    data class StrokeStarted(
        val point: DrawingPoint,
    ) : HuddleUiEvent

    data class StrokeMoved(
        val point: DrawingPoint,
    ) : HuddleUiEvent

    data object StrokeEnded : HuddleUiEvent

    data object OpenJoin : HuddleUiEvent

    data object OpenNearby : HuddleUiEvent

    data object StartDiscovery : HuddleUiEvent

    data object StopDiscovery : HuddleUiEvent

    data object EditProfile : HuddleUiEvent

    data object DismissProfile : HuddleUiEvent

    data object SaveProfile : HuddleUiEvent

    data object RemoveProfilePhoto : HuddleUiEvent

    data object OpenRoom : HuddleUiEvent

    data object OpenCanvas : HuddleUiEvent

    data object CreateHuddle : HuddleUiEvent

    data object OpenTools : HuddleUiEvent

    data object Back : HuddleUiEvent

    data object Host : HuddleUiEvent

    data object Join : HuddleUiEvent

    data object Reconnect : HuddleUiEvent

    data class LeaveAndInvite(
        val activityId: String,
        val profileId: String,
    ) : HuddleUiEvent

    data object Leave : HuddleUiEvent

    data object ClearBoard : HuddleUiEvent
}
