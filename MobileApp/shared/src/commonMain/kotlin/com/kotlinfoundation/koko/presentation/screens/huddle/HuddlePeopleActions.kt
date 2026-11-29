package com.kotlinfoundation.koko.presentation.screens.huddle

import com.kotlinfoundation.koko.data.repository.NearbyRoomRepository
import com.kotlinfoundation.koko.presentation.canvas.HuddleCanvasRuntime
import com.kotlinfoundation.koko.presentation.screens.huddlegroup.HuddleGroupUiEvent
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/** Routes discovery and admission events through the existing lifecycle effects. */
internal class HuddlePeopleActions(
    private val input: MutableStateFlow<HuddleUiState>,
    private val uiState: StateFlow<HuddleUiState>,
    private val nearby: NearbyRoomRepository?,
    private val canvas: HuddleCanvasRuntime,
    private val scope: kotlinx.coroutines.CoroutineScope,
    private val runAction: (suspend () -> Result<Unit>) -> Unit,
    private val showError: (Throwable) -> Unit,
    private val changeStage: (HuddleStage) -> Unit,
    private val handleGroup: (HuddleGroupUiEvent) -> Unit,
) {
    private val preparation = Mutex()
    private val pending = mutableMapOf<String, Long>()
    private var invitationEpoch = 0L

    fun handle(event: HuddleUiEvent): Boolean = handleInvitation(event) || handleAdmission(event) || handleDiscovery(event)

    private fun handleInvitation(event: HuddleUiEvent): Boolean =
        when (event) {
            is HuddleUiEvent.PeerSelected -> {
                selectPeer(event.endpointId)
                true
            }

            is HuddleUiEvent.RetryPeerInvitation -> {
                studioAction(event.profileId) { retryInvitation(event.profileId) }
                true
            }

            is HuddleUiEvent.RemoveWaitingInvitee -> {
                studioAction(event.profileId) { removeInvitee(event.profileId) }
                true
            }

            HuddleUiEvent.CancelWaitingHuddle -> {
                if (uiState.value.isWaitingStudio && uiState.value.isStudioHost) {
                    cancelPendingInvitations()
                    runAction { requireNotNull(nearby).leave() }
                }
                true
            }

            else -> {
                false
            }
        }

    private fun handleAdmission(event: HuddleUiEvent): Boolean =
        when (event) {
            is HuddleUiEvent.PeerInvitationAccepted -> {
                nearby?.let {
                    cancelPendingInvitations()
                    runAction {
                        canvas.flush().getOrThrow()
                        it.acceptInvitation(event.id).onSuccess {
                            canvas.openLive()
                            input.update { local -> local.copy(isPrivateCanvas = false) }
                        }
                    }
                }
                true
            }

            is HuddleUiEvent.PeerInvitationDeclined -> {
                nearby?.let { runAction { it.declineInvitation(event.id) } }
                true
            }

            else -> {
                false
            }
        }

    private fun handleDiscovery(event: HuddleUiEvent): Boolean =
        when (event) {
            is HuddleUiEvent.Group -> {
                handleGroup(event.event)
                true
            }

            HuddleUiEvent.OpenNearby -> {
                if (nearby != null) changeStage(HuddleStage.NEARBY)
                true
            }

            HuddleUiEvent.StartDiscovery -> {
                nearby?.let { repository ->
                    scope.launch {
                        repository
                            .startDiscovery()
                            .onSuccess { input.update { it.copy(actionError = null) } }
                            .onFailure(showError)
                    }
                }
                true
            }

            HuddleUiEvent.StopDiscovery -> {
                nearby?.let {
                    scope.launch { it.stopDiscovery().onFailure(showError) }
                }
                true
            }

            else -> {
                false
            }
        }

    private fun selectPeer(endpointId: String) {
        if (uiState.value.isWorking) return
        val state = uiState.value
        val profileId =
            state.nearby
                ?.people
                ?.singleOrNull { it.endpointId == endpointId }
                ?.profile
                ?.id ?: return
        if (state.isWaitingStudio && profileId in state.selectedNearbyProfileIds) {
            studioAction(profileId) { removeInvitee(profileId) }
        } else {
            studioAction(profileId) { invite(endpointId) }
        }
    }

    /** Waits for previously tapped people before opening a picker for the chosen group. */
    suspend fun awaitInvitations() {
        preparation.withLock { }
    }

    fun cancelPendingInvitations() {
        invitationEpoch++
        pending.clear()
        input.update { it.copy(invitingProfileIds = emptySet()) }
    }

    /** Serializes preparation without making the whole nearby rail busy during a native send. */
    private fun studioAction(
        profileId: String,
        action: suspend NearbyRoomRepository.() -> Result<Unit>,
    ) {
        val repository = nearby ?: return
        if (canQueueInvitation(profileId)) enqueueStudioAction(repository, profileId, action)
    }

    private fun canQueueInvitation(profileId: String): Boolean =
        when {
            uiState.value.isWorking || profileId in pending -> {
                false
            }

            pending.size >= MAX_QUEUED_INVITATIONS -> {
                showError(IllegalStateException("Wait for the pending invitations to finish."))
                false
            }

            else -> {
                true
            }
        }

    private fun enqueueStudioAction(
        repository: NearbyRoomRepository,
        profileId: String,
        action: suspend NearbyRoomRepository.() -> Result<Unit>,
    ) {
        val epoch = invitationEpoch
        pending[profileId] = epoch
        input.update { it.copy(actionError = null, invitingProfileIds = pending.keys.toSet()) }
        scope.launch {
            try {
                preparation.withLock {
                    if (epoch != invitationEpoch) return@withLock
                    if (repository.peopleState.value.activity == null) {
                        val flushed = canvas.flush()
                        if (epoch != invitationEpoch) return@withLock
                        flushed.onFailure(showError).getOrNull() ?: return@withLock
                        canvas.openLive()
                    }
                    if (epoch == invitationEpoch) {
                        repository.action().onFailure { if (epoch == invitationEpoch) showError(it) }
                    }
                }
            } finally {
                if (pending[profileId] == epoch) {
                    pending.remove(profileId)
                    input.update { it.copy(invitingProfileIds = pending.keys.toSet()) }
                }
            }
        }
    }

    private companion object {
        const val MAX_QUEUED_INVITATIONS = 8
    }
}
