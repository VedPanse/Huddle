package com.kotlinfoundation.koko.presentation.screens.huddle

import com.kotlinfoundation.koko.data.repository.DrawingRoomRepository
import com.kotlinfoundation.koko.data.repository.DrawingSession
import com.kotlinfoundation.koko.data.repository.NearbyRoomRepository
import com.kotlinfoundation.koko.domain.model.drawing.RoomConnectionStatus
import com.kotlinfoundation.koko.presentation.canvas.HuddleCanvasRuntime
import com.kotlinfoundation.koko.presentation.screens.canvasworkspace.CanvasWorkspaceUiEvent
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update

/** Routes connection and departure events through the existing lifecycle effects. */
internal class HuddleConnectionActions(
    private val input: MutableStateFlow<HuddleUiState>,
    private val uiState: StateFlow<HuddleUiState>,
    private val repository: DrawingSession,
    private val invitations: DrawingRoomRepository?,
    private val nearby: NearbyRoomRepository?,
    private val canvas: HuddleCanvasRuntime,
    private val homeStage: HuddleStage,
    private val runAction: (suspend () -> Result<Unit>) -> Unit,
) {
    fun handle(event: HuddleUiEvent): Boolean =
        when (event) {
            is HuddleUiEvent.ConnectionTextChanged -> {
                input.update { it.copy(connectionText = event.value.take(MAX_CONNECTION_TEXT_LENGTH)) }
                true
            }

            HuddleUiEvent.Host -> {
                host()
                true
            }

            HuddleUiEvent.Join -> {
                join()
                true
            }

            HuddleUiEvent.Reconnect -> {
                runAction { nearby?.reconnect() ?: requireNotNull(invitations).reconnect() }
                true
            }

            HuddleUiEvent.Leave, is HuddleUiEvent.LeaveAndInvite -> {
                runAction {
                    input.update { it.copy(isLeavingHuddle = true) }
                    try {
                        leave(event as? HuddleUiEvent.LeaveAndInvite)
                    } finally {
                        input.update { it.copy(isLeavingHuddle = false) }
                    }
                }
                true
            }

            else -> {
                false
            }
        }

    private suspend fun leave(next: HuddleUiEvent.LeaveAndInvite?): Result<Unit> {
        val directory = nearby

        fun requireCurrentActivity() {
            if (next != null) {
                require(
                    directory
                        ?.peopleState
                        ?.value
                        ?.activity
                        ?.id == next.activityId,
                ) {
                    "The current huddle changed. Choose a person again."
                }
            }
        }
        requireCurrentActivity()
        canvas.onUiEvent(CanvasWorkspaceUiEvent.PointerUp)
        canvas.flush().getOrThrow()
        requireCurrentActivity()
        if (input.value.isPrivateCanvas) {
            canvas.openLive()
        } else {
            repository.leave().getOrThrow()
        }
        input.update { it.copy(stage = homeStage, isPrivateCanvas = false, selectedHistory = null) }
        if (next == null) return Result.success(Unit)
        return requireNotNull(directory).inviteNewHuddle(next.profileId)
    }

    private suspend fun prepareNewRoom(): Result<Unit> =
        if (repository.state.value.status == RoomConnectionStatus.DISCONNECTED) {
            repository.leave()
        } else {
            Result.success(Unit)
        }

    private fun host() {
        if (invitations != null && uiState.value.canCreate) {
            runAction {
                val prepared = prepareNewRoom()
                if (prepared.isFailure) prepared else invitations.host(input.value.displayName.trim())
            }
        }
    }

    private fun join() {
        if (invitations != null && uiState.value.canJoin) {
            runAction {
                val prepared = prepareNewRoom()
                if (prepared.isFailure) {
                    prepared
                } else {
                    invitations.join(
                        input.value.connectionText.trim(),
                        input.value.displayName.trim(),
                    )
                }
            }
        }
    }
}

private const val MAX_CONNECTION_TEXT_LENGTH = 256
