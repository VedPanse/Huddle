package com.kotlinfoundation.koko.presentation.canvas

import com.kotlinfoundation.koko.data.repository.CanvasAssetRepository
import com.kotlinfoundation.koko.data.repository.CanvasBranchRepository
import com.kotlinfoundation.koko.data.repository.CanvasHuddleLineageRepository
import com.kotlinfoundation.koko.data.repository.CanvasStorageRepository
import com.kotlinfoundation.koko.data.repository.NearbyRoomRepository
import com.kotlinfoundation.koko.data.source.local.canvas.CanvasDocumentCodec
import com.kotlinfoundation.koko.domain.canvas.CanvasMergePlanner
import com.kotlinfoundation.koko.domain.canvas.planCanvasBranchMerge
import com.kotlinfoundation.koko.domain.model.CanvasBranchSummary
import com.kotlinfoundation.koko.domain.model.CanvasHuddleLineage
import com.kotlinfoundation.koko.domain.model.CanvasSavedWork
import com.kotlinfoundation.koko.domain.model.CanvasSavedWorkKind
import com.kotlinfoundation.koko.domain.model.canvas.CanvasBranchMergeTarget
import com.kotlinfoundation.koko.domain.model.canvas.CanvasCommand
import com.kotlinfoundation.koko.domain.model.canvas.CanvasDocument
import com.kotlinfoundation.koko.domain.model.canvas.CanvasMergeChange
import com.kotlinfoundation.koko.domain.model.drawing.Participant
import com.kotlinfoundation.koko.domain.model.drawing.RoomConnectionStatus
import com.kotlinfoundation.koko.domain.model.nearby.NearbyActivityPhase
import com.kotlinfoundation.koko.presentation.components.canvas.CanvasEditorController
import com.kotlinfoundation.koko.presentation.screens.canvasworkspace.CanvasOfflineReview
import com.kotlinfoundation.koko.presentation.screens.canvasworkspace.CanvasOfflineUiEvent
import com.kotlinfoundation.koko.presentation.screens.canvasworkspace.CanvasOfflineUiState
import com.kotlinfoundation.koko.presentation.screens.canvasworkspace.CanvasPanel
import com.kotlinfoundation.koko.presentation.screens.canvasworkspace.CanvasWorkspaceUiEvent
import com.kotlinfoundation.koko.util.defaultAsyncDispatcher
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

internal data class CanvasBranchServices(
    val branches: CanvasBranchRepository,
    val saved: CanvasStorageRepository,
    val assets: CanvasAssetRepository?,
    val dispatcher: CoroutineDispatcher = defaultAsyncDispatcher,
    val lineage: CanvasHuddleLineageRepository? = null,
)

internal data class CanvasBranchNavigation(
    val isPrivate: () -> Boolean,
    val flush: suspend () -> Unit,
    val openWork: (CanvasSavedWork) -> Unit,
    val openLive: () -> Unit,
    val pause: (Boolean) -> Unit,
    val prepareCopy: suspend () -> Unit = flush,
)

/** Owns durable fork/review effects. The editor renders state and host-confirmed commands remain authoritative. */
internal class CanvasBranchesRuntime(
    private val scope: CoroutineScope,
    private val editor: CanvasEditorController,
    private val nearby: NearbyRoomRepository,
    private val data: CanvasBranchServices,
    private val navigation: CanvasBranchNavigation,
) {
    private val state = MutableStateFlow(CanvasOfflineUiState(available = true))
    private val reload = MutableStateFlow(0L)
    private val observers = mutableListOf<Job>()
    private var scene: BranchScene? = null
    private var readyActivityId: String? = null
    private var epoch = 0L
    private var work: Job? = null
    private var closed = false

    init {
        observers += scope.launch { state.collect { editor.reportStatus(offline = it) } }
        observers +=
            scope.launch {
                combine(nearby.peopleState, nearby.canvasState, nearby.state, editor.uiState, reload) { _, _, _, _, reload ->
                    currentScene() to reload
                }.distinctUntilChanged()
                    .collectLatest { (next, _) -> observeSafely(next) }
            }
        observers +=
            scope.launch {
                nearby.canvasState
                    .map { Triple(it.document.id, it.document.generation, it.document.revision) }
                    .distinctUntilChanged()
                    .collect { (id, generation, revision) ->
                        state.update { current ->
                            val review = current.review ?: return@update current
                            val stale =
                                id != review.plan.remote.id || generation != review.plan.remote.generation ||
                                    revision != review.plan.remote.revision
                            current.copy(review = review.copy(isStale = stale))
                        }
                    }
            }
    }

    fun handle(event: CanvasOfflineUiEvent) {
        when (event) {
            is CanvasOfflineUiEvent.CreateCopy -> {
                start { createCopy(event.title) }
            }

            CanvasOfflineUiEvent.ReturnToShared -> {
                if (!state.value.canReturnToShared || state.value.isWorking) return
                start {
                    navigation.flush()
                    navigation.openLive()
                }
            }

            is CanvasOfflineUiEvent.Review -> {
                start { review(event.branchId) }
            }

            is CanvasOfflineUiEvent.Choose -> {
                choose(event)
            }

            CanvasOfflineUiEvent.Refresh -> {
                val review = state.value.review
                if (review != null) start { review(review.branch.id) } else reload.update { it + 1 }
            }

            CanvasOfflineUiEvent.Apply -> {
                start { applyReview() }
            }

            CanvasOfflineUiEvent.DismissReview -> {
                if (!state.value.isWorking) state.update { it.copy(review = null, error = null) }
            }
        }
    }

    fun close() {
        closed = true
        epoch++
        work?.cancel()
        observers.forEach { it.cancel() }
        navigation.pause(false)
    }

    // DAO observation may fail independently of editing; expose retry without losing the private draft.
    @Suppress("TooGenericExceptionCaught")
    private suspend fun observeSafely(next: BranchScene) {
        try {
            observeScene(next)
        } catch (error: Exception) {
            if (error is CancellationException) throw error
            state.update { it.copy(error = error.branchMessage()) }
        }
    }

    private suspend fun observeScene(next: BranchScene) {
        if (closed) return
        if (scene?.sameOwner(next) != true) {
            epoch++
            work?.cancel()
            navigation.pause(false)
            state.value = CanvasOfflineUiState(available = true)
        }
        scene = next
        if (next.ready) readyActivityId = next.activityId
        if (readyActivityId != next.activityId) readyActivityId = null
        val currentBranch = next.privateOwnerId?.let { data.branches.summary(next.documentId, it).getOrThrow() }
        val pendingSource = next.pendingSource
        val nativeDocument = nearby.canvasState.value.document
        val lineage =
            pendingSource?.takeIf { it.first == nativeDocument.id }?.let {
                data.recordedLineage(nativeDocument, it.second, requireNotNull(next.hostId))
            }
        val sources = lineage?.sourceDocumentIds ?: listOfNotNull(next.activityId)
        val canReturn =
            if (next.canReturnTo(currentBranch, sources)) {
                data.branches
                    .allowsHost(
                        requireNotNull(currentBranch).id,
                        requireNotNull(next.ownerId),
                        requireNotNull(next.hostId),
                    ).getOrThrow()
            } else {
                false
            }
        state.update {
            it.copy(
                currentBranch = currentBranch,
                canCreate = next.canCreate(readyActivityId),
                canReview = next.canReview,
                canReturnToShared = canReturn,
            )
        }
        if (pendingSource != null) {
            data.branches
                .observePending(sources, pendingSource.first, pendingSource.second, requireNotNull(next.hostId))
                .collect { pending -> state.update { it.copy(pending = pending) } }
        } else {
            state.update { it.copy(pending = emptyList()) }
        }
    }

    // Preparation/storage failures belong to this review; cancellation never becomes a spurious error.
    @Suppress("TooGenericExceptionCaught")
    private fun start(action: suspend () -> Unit) {
        if (closed || state.value.isWorking) return
        val expectedEpoch = epoch
        val expectedScene = currentScene()
        work =
            scope.launch {
                state.update { it.copy(isWorking = true, error = null) }
                try {
                    requireCurrent(expectedEpoch, expectedScene)
                    action()
                } catch (error: Exception) {
                    if (error is CancellationException) throw error
                    if (epoch == expectedEpoch) {
                        state.update { it.copy(error = error.branchMessage()) }
                        editor.onUiEvent(CanvasWorkspaceUiEvent.PanelSelected(CanvasPanel.OFFLINE))
                    }
                } finally {
                    // A cancelled worker must never release a newer scene's independently started action.
                    if (epoch == expectedEpoch) {
                        navigation.pause(false)
                        state.update { it.copy(isWorking = false, review = it.review?.copy(isApplying = false)) }
                    }
                }
            }
    }

    private suspend fun createCopy(title: String) {
        require(state.value.canCreate) { "Open an admitted shared canvas before creating an offline copy." }
        editor.onUiEvent(CanvasWorkspaceUiEvent.PointerUp)
        val workspace = editor.uiState.value
        val source = requireNotNull(nearby.peopleState.value.activity)
        val owner = requireNotNull(nearby.peopleState.value.profile).id
        val captured = currentScene()
        val sourceEpoch = epoch
        require(workspace.shared.userId == owner && workspace.shared.document.id == source.id) {
            "The accepted canvas changed before its private copy was captured."
        }
        navigation.pause(true)
        val origin =
            data.saved.captureCanvasBranchSource(
                workspace,
                source.id,
                source.hostProfileId,
                title,
                workspace.shared.people.map { Participant(it.id, it.name) },
            )
        requireCurrent(sourceEpoch, captured)
        val saved = data.branches.create(origin).getOrThrow()
        requireCurrent(sourceEpoch, captured)
        navigation.prepareCopy()
        requireCurrent(sourceEpoch, captured)
        navigation.openWork(saved)
        if (workspace.panel == CanvasPanel.OFFLINE) {
            editor.onUiEvent(CanvasWorkspaceUiEvent.PanelSelected(CanvasPanel.OFFLINE))
        }
    }

    private suspend fun review(id: String) {
        navigation.flush()
        val captured = currentScene()
        require(captured.ready && captured.ordinaryView) { "Rejoin the source huddle's canvas before reviewing offline changes." }
        val owner = requireNotNull(captured.ownerId)
        val branch = data.branches.get(id, owner).getOrThrow() ?: error("This offline merge base is not available.")
        val saved = data.saved.get(id).getOrThrow() ?: error("This offline copy is no longer saved.")
        require(saved.kind == CanvasSavedWorkKind.DRAFT && saved.ownerId == owner) { "Only your private offline copies can be merged." }
        val remote = nearby.canvasState.value.document
        val target =
            CanvasBranchMergeTarget(
                remote,
                owner,
                requireNotNull(captured.hostId),
                data.recordedLineage(
                    remote,
                    owner,
                    requireNotNull(captured.hostId),
                ),
            )
        val sourceEpoch = epoch
        val plan =
            withContext(data.dispatcher) {
                planCanvasBranchMerge(
                    branch,
                    CanvasDocumentCodec.decode(branch.baseDocumentJson),
                    CanvasDocumentCodec.decode(saved.documentJson),
                    target,
                    saved.participants,
                )
            }
        requireCurrent(sourceEpoch, captured)
        val summary = requireNotNull(data.branches.summary(id, owner).getOrThrow())
        require(summary.localRevision == plan.local.revision) { "The private copy changed. Refresh this review." }
        val review =
            CanvasOfflineReview(
                summary,
                plan,
                emptyMap(),
                CanvasMergePlanner.resolve(plan),
                isStale = nearby.canvasState.value.document != remote,
            )
        state.update { it.copy(review = review, error = null) }
        editor.onUiEvent(CanvasWorkspaceUiEvent.PanelSelected(CanvasPanel.OFFLINE))
    }

    private fun choose(event: CanvasOfflineUiEvent.Choose) {
        val current = state.value
        val review = current.review ?: return
        if (current.isWorking || review.isStale) return
        val choices = review.choices + (event.elementId to event.choice)
        val resolution = CanvasMergePlanner.resolve(review.plan, choices)
        state.value = current.copy(review = review.copy(choices = choices, resolution = resolution), error = null)
    }

    private suspend fun applyReview() {
        val review = requireNotNull(state.value.review) { "Review an offline copy first." }
        require(!review.isStale && review.resolution.canApply) { "Review all conflicts against the current shared board first." }
        val captured = currentScene()
        require(
            captured.ready && captured.ordinaryView && captured.activityId == review.plan.remote.id,
        ) { "Rejoin the source canvas first." }
        require(nearby.canvasState.value.document == review.plan.remote) { "The board changed after review. Refresh the merge preview." }
        navigation.pause(true)
        state.update { it.copy(review = review.copy(isApplying = true)) }
        val sourceEpoch = epoch
        val resolution = review.resolution
        prepareBranchAssets(resolution.changes, review.plan.remote.assetIds, data.assets, nearby)
        requireCurrent(sourceEpoch, captured)
        val revision =
            if (resolution.hasChanges) {
                val command =
                    CanvasCommand.Merge(
                        resolution.documentId,
                        resolution.expectedGeneration,
                        resolution.expectedRevision,
                        resolution.changes,
                    )
                nearby.submitCanvasConfirmed(command).getOrThrow()
            } else {
                resolution.expectedRevision
            }
        requireCurrent(sourceEpoch, captured)
        data.branches
            .markMerged(
                review.branch.id,
                requireNotNull(captured.ownerId),
                review.plan.local.revision,
                revision,
                review.plan.remote.id,
            ).getOrThrow()
        state.update { it.copy(review = null, error = null) }
        navigation.openLive()
        editor.onUiEvent(CanvasWorkspaceUiEvent.PanelSelected(CanvasPanel.NONE))
    }

    private fun requireCurrent(
        expectedEpoch: Long,
        expected: BranchScene,
    ) {
        if (closed || epoch != expectedEpoch || !expected.sameOwner(currentScene())) {
            throw CancellationException("The canvas changed before this offline action finished.")
        }
    }

    private fun currentScene(): BranchScene {
        val people = nearby.peopleState.value
        val activity = people.activity?.takeIf { it.phase == NearbyActivityPhase.CANVAS }
        val workspace = editor.uiState.value
        return BranchScene(
            activity?.id,
            activity?.hostProfileId,
            people.profile?.id,
            workspace.document.id,
            navigation.isPrivate(),
            workspace.activeGameId == null && workspace.replayIndex == null,
            activity != null && nearby.canvasState.value.document.id == activity.id && nearby.canvasState.value.ready &&
                nearby.state.value.status == RoomConnectionStatus.CONNECTED,
            people.hostHandoff?.blocksEditing == true,
        )
    }
}

private data class BranchScene(
    val activityId: String?,
    val hostId: String?,
    val ownerId: String?,
    val documentId: String,
    val privateMode: Boolean,
    val ordinaryView: Boolean,
    val ready: Boolean,
    val blocked: Boolean,
) {
    val privateOwnerId: String? get() = ownerId.takeIf { privateMode }
    val canReview: Boolean get() = ready && ordinaryView && !blocked
    val pendingSource: Pair<String, String>?
        get() = if (activityId != null && ownerId != null) activityId to ownerId else null

    /** A previously ready shared canvas can be copied during a disconnect without inventing a new source. */
    fun canCreate(lastReadyActivityId: String?): Boolean = visibleSharedCanvas && lastReadyActivityId == activityId && !blocked

    fun canReturnTo(
        branch: CanvasBranchSummary?,
        sourceDocumentIds: List<String>,
    ): Boolean =
        branch != null && branch.sourceDocumentId in sourceDocumentIds && ready &&
            (branch.sourceDocumentId != activityId || branch.sourceHostProfileId == hostId)

    fun sameOwner(other: BranchScene): Boolean = copy(ready = other.ready) == other

    private val visibleSharedCanvas: Boolean
        get() = !privateMode && ordinaryView && activityId != null && documentId == activityId
}

private suspend fun CanvasBranchServices.recordedLineage(
    document: CanvasDocument,
    ownerId: String,
    hostProfileId: String,
): CanvasHuddleLineage? {
    val value = lineage?.get(document.id, ownerId)?.getOrThrow()
    require(value == null || value.hostProfileId == hostProfileId) { "The huddle ancestry belongs to another admitted host." }
    value?.requireCompatible(document)
    return value
}

/** Resolve durable media before requesting host acceptance; cancellation propagates through each awaited effect. */
private suspend fun prepareBranchAssets(
    changes: List<CanvasMergeChange>,
    sharedIds: Set<String>,
    assets: CanvasAssetRepository?,
    nearby: NearbyRoomRepository,
) {
    val elements =
        changes.mapNotNull { change ->
            when (change) {
                is CanvasMergeChange.Add -> change.element
                is CanvasMergeChange.Update -> change.element
                is CanvasMergeChange.Restore -> change.element
                is CanvasMergeChange.Delete -> null
            }
        }
    val assetIds = CanvasDocument(elements = elements).assetIds - sharedIds
    for (id in assetIds) {
        val asset = requireNotNull(assets).get(id).getOrThrow() ?: error("An offline photo or file is unavailable on this device.")
        nearby.registerCanvasAsset(asset).getOrThrow()
    }
}

private const val MAX_BRANCH_ERROR_LENGTH = 240

private fun Exception.branchMessage(): String = message?.take(MAX_BRANCH_ERROR_LENGTH) ?: "This offline copy could not be prepared."
