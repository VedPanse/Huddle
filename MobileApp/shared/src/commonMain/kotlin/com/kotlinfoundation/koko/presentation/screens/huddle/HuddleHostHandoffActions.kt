package com.kotlinfoundation.koko.presentation.screens.huddle

import com.kotlinfoundation.koko.data.repository.NearbyRoomRepository
import com.kotlinfoundation.koko.domain.model.nearby.NearbyHostHandoffStage
import com.kotlinfoundation.koko.domain.model.nearby.NearbyHostHandoffState
import com.kotlinfoundation.koko.presentation.canvas.HuddleCanvasRuntime
import com.kotlinfoundation.koko.presentation.screens.canvasworkspace.CanvasHostHandoffPresentation
import com.kotlinfoundation.koko.presentation.screens.canvasworkspace.CanvasHostHandoffUiEvent
import com.kotlinfoundation.koko.presentation.screens.canvasworkspace.CanvasPanel
import com.kotlinfoundation.koko.presentation.screens.canvasworkspace.CanvasWorkspaceUiEvent
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch

/** Foreground handoff effects drain both ink queues before acknowledging either sealed checkpoint. */
internal class HuddleHostHandoffActions(
    private val scope: CoroutineScope,
    private val nearby: NearbyRoomRepository,
    private val canvas: HuddleCanvasRuntime,
    private val strokes: HuddleStrokeController,
    private val onShow: () -> Unit,
    private val onError: (Throwable) -> Unit,
) {
    private var action: Job? = null

    init {
        scope.launch {
            nearby.peopleState.map { it.hostHandoff }.distinctUntilChanged().collect { handoff ->
                val previous =
                    canvas.uiState.value.hostHandoff
                        ?.state
                        ?.proposalId
                canvas.editor.reportStatus(
                    hostHandoff =
                        handoff?.let {
                            CanvasHostHandoffPresentation(it, name(it.sourceHostProfileId), name(it.successorProfileId))
                        },
                )
                if (handoff != null && previous != handoff.proposalId) {
                    onShow()
                    if (canvas.uiState.value.panel != CanvasPanel.PEOPLE) {
                        canvas.onUiEvent(CanvasWorkspaceUiEvent.PanelSelected(CanvasPanel.PEOPLE))
                    }
                }
            }
        }
        scope.launch {
            nearby.peopleState.map { it.hostHandoff?.barrier() }.distinctUntilChanged().collectLatest { barrier ->
                val handoff = nearby.peopleState.value.hostHandoff
                canvas.inputGate.handoff(handoff?.blocksEditing == true)
                if (barrier != null) {
                    safely {
                        if (barrier.needsQuiesce || barrier.needsCommit) {
                            val finalCheckpoint = barrier.needsCommit || barrier.stage == NearbyHostHandoffStage.READY
                            flush(requireNotNull(handoff).sourceActivityId, requireUnchanged = finalCheckpoint)
                            if (barrier.needsQuiesce) nearby.confirmHostHandoffQuiesced(barrier.id).getOrThrow()
                            if (barrier.needsCommit) nearby.commitHostHandoff(barrier.id).getOrThrow()
                        }
                    }
                }
            }
        }
    }

    fun handle(event: CanvasHostHandoffUiEvent) {
        if (action?.isActive == true) return
        action =
            scope.launch {
                try {
                    safely {
                        when (event) {
                            is CanvasHostHandoffUiEvent.Request -> {
                                require(canvas.uiState.value.shared.canPassHosting && !canvas.uiState.value.offline.isWorking) {
                                    "Finish the current canvas action before passing hosting."
                                }
                                canvas.inputGate.handoff(true)
                                flush(requireNotNull(nearby.peopleState.value.activity).id)
                                nearby.requestHostHandoff(event.profileId).getOrThrow()
                            }

                            is CanvasHostHandoffUiEvent.Accept -> {
                                require(
                                    nearby.peopleState.value.hostHandoff
                                        ?.let { it.proposalId == event.proposalId && it.canAccept } == true,
                                ) {
                                    "This hosting invitation is no longer available."
                                }
                                canvas.inputGate.handoff(true)
                                flush(requireNotNull(nearby.peopleState.value.hostHandoff).sourceActivityId)
                                nearby.acceptHostHandoff(event.proposalId).getOrThrow()
                            }

                            is CanvasHostHandoffUiEvent.Reject -> {
                                nearby.rejectHostHandoff(event.proposalId).getOrThrow()
                            }

                            is CanvasHostHandoffUiEvent.Cancel -> {
                                nearby.cancelHostHandoff(event.proposalId).getOrThrow()
                            }

                            is CanvasHostHandoffUiEvent.Commit -> {
                                canvas.inputGate.handoff(true)
                                flush(requireNotNull(nearby.peopleState.value.hostHandoff).sourceActivityId, requireUnchanged = true)
                                nearby.commitHostHandoff(event.proposalId).getOrThrow()
                            }
                        }
                    }
                } finally {
                    canvas.inputGate.handoff(
                        nearby.peopleState.value.hostHandoff
                            ?.blocksEditing == true,
                    )
                }
            }
    }

    private suspend fun flush(
        sourceActivityId: String,
        requireUnchanged: Boolean = false,
    ) {
        strokes.flush()
        canvas.handoffCheckpoint.flush(sourceActivityId, requireUnchanged).getOrThrow()
    }

    private fun name(id: String): String {
        val people = nearby.peopleState.value
        val self = people.profile?.takeIf { it.id == id }
        val admitted =
            nearby.state.value.participants
                .firstOrNull { it.id == id }
        val discovered = people.people.firstOrNull { it.profile.id == id }?.profile
        return self?.displayName ?: admitted?.name ?: discovered?.displayName ?: id
    }

    // Native consent, storage and transport failures are shown by the lifecycle owner; cancellation is preserved.
    @Suppress("TooGenericExceptionCaught")
    private suspend fun safely(action: suspend () -> Unit) {
        try {
            action()
        } catch (error: Exception) {
            if (error is CancellationException) throw error
            onError(error)
        }
    }
}

private data class HandoffBarrier(
    val id: String,
    val stage: NearbyHostHandoffStage,
    val needsQuiesce: Boolean,
    val needsCommit: Boolean,
    val blocksEditing: Boolean,
)

private fun NearbyHostHandoffState.barrier(): HandoffBarrier = HandoffBarrier(proposalId, stage, needsQuiesce, needsCommit, blocksEditing)
