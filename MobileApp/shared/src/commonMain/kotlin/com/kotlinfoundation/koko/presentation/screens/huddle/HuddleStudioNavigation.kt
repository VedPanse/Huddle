package com.kotlinfoundation.koko.presentation.screens.huddle

import com.kotlinfoundation.koko.domain.model.nearby.NearbyActivityPhase
import com.kotlinfoundation.koko.domain.model.nearby.NearbyPeopleState
import com.kotlinfoundation.koko.presentation.canvas.HuddleCanvasRuntime
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/** Waiting guests cannot open a board, and the host remains free to choose its invited group. */
internal fun HuddleUiState.withStudioState(): HuddleUiState {
    if (!isWaitingStudio || !hasRoom) return this
    val destination =
        when {
            !isStudioHost -> HuddleStage.ROOM
            stage == HuddleStage.GROUP -> HuddleStage.GROUP
            else -> HuddleStage.NEARBY
        }
    return copy(stage = destination)
}

/** Reacts once to authoritative activity transitions; ordinary view changes do not reopen a canvas. */
internal class HuddleStudioNavigation(
    private val people: StateFlow<NearbyPeopleState>,
    private val input: MutableStateFlow<HuddleUiState>,
    private val canvas: HuddleCanvasRuntime,
) {
    private var previous: StudioDestination? = null

    fun observe(scope: CoroutineScope) {
        scope.launch { people.collect(::activityChanged) }
    }

    private fun activityChanged(directory: NearbyPeopleState) {
        val activity = directory.activity
        val next = activity?.let { StudioDestination(it.id, it.phase) }
        if (next == previous) return
        val ended = previous != null && next == null
        previous = next
        if (activity != null) {
            if (activity.phase == NearbyActivityPhase.CANVAS) canvas.openLive()
            input.update {
                it.copy(
                    stage =
                        when {
                            activity.phase == NearbyActivityPhase.CANVAS -> HuddleStage.CANVAS
                            activity.hostProfileId != directory.profile?.id -> HuddleStage.ROOM
                            it.stage == HuddleStage.GROUP -> HuddleStage.GROUP
                            else -> HuddleStage.NEARBY
                        },
                    nearby = directory,
                    isPrivateCanvas = false,
                    selectedHistory = null,
                )
            }
        } else if (ended) {
            input.update { if (it.isPrivateCanvas) it else it.copy(stage = HuddleStage.NEARBY, nearby = directory) }
        }
    }

    private data class StudioDestination(
        val id: String,
        val phase: NearbyActivityPhase,
    )
}
