package com.kotlinfoundation.koko.presentation.screens.huddle

import com.kotlinfoundation.koko.data.repository.NearbyRoomRepository
import com.kotlinfoundation.koko.domain.model.nearby.NearbyActivityPhase
import com.kotlinfoundation.koko.presentation.canvas.HuddleCanvasRuntime
import com.kotlinfoundation.koko.presentation.screens.huddlegroup.HuddleGroupCoordinator
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update

/** Routes stage-opening events through the existing lifecycle effects. */
internal class HuddleNavigationActions(
    private val input: MutableStateFlow<HuddleUiState>,
    private val uiState: StateFlow<HuddleUiState>,
    private val nearby: NearbyRoomRepository?,
    private val groups: HuddleGroupCoordinator?,
    private val canvas: HuddleCanvasRuntime,
    private val awaitInvitations: suspend () -> Unit,
    private val runAction: (suspend () -> Result<Unit>) -> Unit,
    private val changeStage: (HuddleStage) -> Unit,
    private val goBack: () -> Unit,
) {
    fun handle(event: HuddleUiEvent): Boolean =
        when (event) {
            HuddleUiEvent.OpenJoin -> {
                if (!uiState.value.hasRoom) changeStage(HuddleStage.JOIN)
                true
            }

            HuddleUiEvent.OpenRoom -> {
                if (uiState.value.hasRoom) changeStage(if (nearby != null) HuddleStage.NEARBY else HuddleStage.ROOM)
                true
            }

            HuddleUiEvent.OpenCanvas -> {
                if (uiState.value.canOpenCanvas || nearby
                        ?.peopleState
                        ?.value
                        ?.activity
                        ?.phase == NearbyActivityPhase.CANVAS
                ) {
                    canvas.openLive()
                    input.update { it.copy(isPrivateCanvas = false) }
                    changeStage(HuddleStage.CANVAS)
                }
                true
            }

            HuddleUiEvent.CreateHuddle -> {
                createHuddle()
                true
            }

            HuddleUiEvent.OpenTools -> {
                if (uiState.value.canOpenCanvas) changeStage(HuddleStage.TOOLS)
                true
            }

            HuddleUiEvent.Back -> {
                goBack()
                true
            }

            else -> {
                false
            }
        }

    private fun createHuddle() {
        val state = uiState.value
        if (!state.canCreateHuddle) return
        if (state.canOpenCanvas) {
            canvas.openLive()
            input.update { it.copy(isPrivateCanvas = false) }
            changeStage(HuddleStage.CANVAS)
        } else if ((state.isWaitingStudio && state.isStudioHost) || state.invitingProfileIds.isNotEmpty()) {
            runAction {
                awaitInvitations()
                canvas.flush().getOrThrow()
                requireNotNull(groups).open().getOrThrow()
                input.update { it.copy(stage = HuddleStage.GROUP) }
                Result.success(Unit)
            }
        }
    }
}
