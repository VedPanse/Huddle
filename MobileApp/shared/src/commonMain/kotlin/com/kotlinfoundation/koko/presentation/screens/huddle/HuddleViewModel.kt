package com.kotlinfoundation.koko.presentation.screens.huddle

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.kotlinfoundation.koko.data.repository.CanvasAssetRepository
import com.kotlinfoundation.koko.data.repository.CanvasBranchRepository
import com.kotlinfoundation.koko.data.repository.CanvasHuddleLineageRepository
import com.kotlinfoundation.koko.data.repository.CanvasStorageRepository
import com.kotlinfoundation.koko.data.repository.DrawingRoomRepository
import com.kotlinfoundation.koko.data.repository.DrawingSession
import com.kotlinfoundation.koko.data.repository.HuddleHistoryRepository
import com.kotlinfoundation.koko.data.repository.NearbyRoomRepository
import com.kotlinfoundation.koko.data.repository.ProfilePhotoLoader
import com.kotlinfoundation.koko.domain.model.CanvasSavedWorkPage
import com.kotlinfoundation.koko.domain.model.drawing.RoomConnectionStatus
import com.kotlinfoundation.koko.domain.model.nearby.NearbyPeopleState
import com.kotlinfoundation.koko.presentation.canvas.HuddleCanvasRuntime
import com.kotlinfoundation.koko.presentation.screens.canvasworkspace.CanvasWorkspaceUiEvent
import com.kotlinfoundation.koko.presentation.screens.huddlegroup.HuddleGroupCoordinator
import com.kotlinfoundation.koko.presentation.screens.huddlegroup.HuddleGroupPresentation
import com.kotlinfoundation.koko.presentation.screens.huddlegroup.HuddleGroupUiEvent
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/**
 * Owns Huddle navigation, lifecycle and presentation state. Rich editing effects are delegated to
 * [HuddleCanvasRuntime]; legacy board gestures and ordered sends belong to [HuddleStrokeController].
 */
class HuddleViewModel private constructor(
    private val repository: DrawingSession,
    private val invitations: DrawingRoomRepository?,
    private val nearby: NearbyRoomRepository?,
    private val photoLoader: ProfilePhotoLoader?,
    private val historyRepository: HuddleHistoryRepository?,
    private val storage: CanvasStorageRepository?,
    assets: CanvasAssetRepository?,
    showProfileOnLaunch: Boolean,
    branches: CanvasBranchRepository?,
    lineage: CanvasHuddleLineageRepository? = null,
) : ViewModel() {
    constructor(repository: DrawingRoomRepository) : this(
        repository = repository,
        invitations = repository,
        nearby = null,
        photoLoader = null,
        historyRepository = null,
        storage = null,
        assets = null,
        showProfileOnLaunch = false,
        branches = null,
    )

    constructor(
        repository: NearbyRoomRepository,
        photoLoader: ProfilePhotoLoader,
        historyRepository: HuddleHistoryRepository? = null,
        storage: CanvasStorageRepository? = null,
        assets: CanvasAssetRepository? = null,
        showProfileOnLaunch: Boolean = false,
        branches: CanvasBranchRepository? = null,
        lineage: CanvasHuddleLineageRepository? = null,
    ) : this(
        repository = repository,
        invitations = null,
        nearby = repository,
        photoLoader = photoLoader,
        historyRepository = historyRepository,
        storage = storage,
        assets = assets,
        showProfileOnLaunch = showProfileOnLaunch,
        branches = branches,
        lineage = lineage,
    )

    internal constructor(repository: DrawingSession) : this(
        repository = repository,
        invitations = null,
        nearby = null,
        photoLoader = null,
        historyRepository = null,
        storage = null,
        assets = null,
        showProfileOnLaunch = false,
        branches = null,
    )

    private val homeStage = if (nearby == null) HuddleStage.ENTRY else HuddleStage.NEARBY
    private val input =
        MutableStateFlow(
            HuddleUiState(
                stage = homeStage,
                nearby = nearby?.peopleState?.value,
                displayName = if (nearby == null) "Guest" else "",
                canHost = invitations?.canHost == true,
                isEditingProfile = showProfileOnLaunch && nearby != null,
            ).withRoomState(repository.state.value),
        )
    private val strokes =
        HuddleStrokeController(
            scope = viewModelScope,
            repository = repository,
            input = input,
            canDraw = { uiState.value.canDraw },
            onError = ::showError,
        )

    private val historyLimit = MutableStateFlow(HISTORY_PAGE_SIZE)
    private val canvasLimit = MutableStateFlow(HISTORY_PAGE_SIZE)
    private val canvas =
        HuddleCanvasRuntime(
            scope = viewModelScope,
            session = repository,
            nearby = nearby,
            storage = storage,
            assets = assets,
            onError = ::showError,
            onHistory = ::returnFromCanvas,
            onLeave = { onUiEvent(HuddleUiEvent.Leave) },
        )

    private val people: Flow<NearbyPeopleState?> = nearby?.peopleState ?: flowOf(null)
    private val groups =
        nearby?.let { local ->
            HuddleGroupCoordinator(
                scope = viewModelScope,
                people = local.peopleState,
                loadPage = { ids, cursor -> storage?.groupPage(ids, cursor) ?: Result.success(CanvasSavedWorkPage(emptyList(), null)) },
                startHuddle = { activityId, ids, saved -> canvas.startGroup(activityId, ids, saved) },
                onStarted = {
                    input.update {
                        if (it.stage == HuddleStage.NEARBY) return@update it
                        it.copy(
                            stage = HuddleStage.CANVAS,
                            selectedHistory = null,
                            isPrivateCanvas = false,
                            actionError = null,
                        )
                    }
                },
            )
        }
    private val groupState: Flow<HuddleGroupPresentation> = groups?.state ?: flowOf(HuddleGroupPresentation())
    val uiState: StateFlow<HuddleUiState> =
        combine(repository.state, input, people, canvas.uiState, groupState) { room, local, people, workspace, group ->
            local
                .copy(
                    nearby = people,
                    workspace = workspace,
                    isWorking = local.isWorking || group.page.isStarting,
                    selectedNearbyProfileIds = group.selectedProfileIds + local.invitingProfileIds,
                    group =
                        group.page.copy(
                            isStarting = group.page.isStarting || local.isWorking,
                            error = group.page.error ?: local.actionError,
                        ),
                ).withRoomState(room)
                .withStudioState()
        }.stateIn(viewModelScope, SharingStarted.Eagerly, input.value)

    private val profileActions = HuddleProfileActions(input, nearby, photoLoader, ::runAction)
    private val historyActions = HuddleHistoryActions(input, uiState, historyRepository, canvas, historyLimit, canvasLimit, ::runAction)

    private val peopleActions =
        HuddlePeopleActions(input, uiState, nearby, canvas, viewModelScope, ::runAction, ::showError, ::changeStage, ::handleGroup)
    private val navigationActions =
        HuddleNavigationActions(
            input,
            uiState,
            nearby,
            groups,
            canvas,
            peopleActions::awaitInvitations,
            ::runAction,
            ::changeStage,
            ::goBack,
        )
    private val connectionActions = HuddleConnectionActions(input, uiState, repository, invitations, nearby, canvas, homeStage, ::runAction)
    private val handoffActions =
        nearby?.let {
            HuddleHostHandoffActions(
                scope = viewModelScope,
                nearby = it,
                canvas = canvas,
                strokes = strokes,
                onShow = { input.update { local -> local.copy(stage = HuddleStage.CANVAS, selectedHistory = null) } },
                onError = ::showError,
            )
        }

    init {
        branches?.let { localBranches ->
            canvas.enableOfflineCopies(localBranches, lineage) { privateMode ->
                input.update { it.copy(isPrivateCanvas = privateMode, selectedHistory = null, stage = HuddleStage.CANVAS) }
            }
        }
        nearby?.let { HuddleStudioNavigation(it.peopleState, input, canvas).observe(viewModelScope) }
        if (nearby != null) {
            viewModelScope.launch {
                nearby.recoveryState.collect { recovery -> input.update { it.copy(recovery = recovery) } }
            }
            viewModelScope.launch {
                nearby.initialize().onFailure(::showError)
                if (showProfileOnLaunch) onUiEvent(HuddleUiEvent.EditProfile)
            }
        }
        historyRepository?.let(::observeSavedHuddles)
        storage?.let(::observeCanvases)
        viewModelScope.launch {
            @Suppress("CanBeVal") // Updated after every room emission in the collection callback below.
            var previousStatus = repository.state.value.status

            @Suppress("CanBeVal") // Updated after every room emission in the collection callback below.
            var previousBoardGeneration = repository.state.value.board.generation

            @Suppress("CanBeVal") // Updated after every room emission in the collection callback below.
            var previousError = repository.state.value.error

            repository.state.collect { room ->
                val disconnected = room.status != RoomConnectionStatus.CONNECTED && previousStatus == RoomConnectionStatus.CONNECTED
                val changedError = room.error != null && room.error != previousError
                if (room.board.generation != previousBoardGeneration || disconnected || changedError) {
                    strokes.discardDraft()
                }
                input.update { local ->
                    local.copy(
                        stage =
                            local
                                .copy(nearby = nearby?.peopleState?.value)
                                .withRoomState(room)
                                .withStudioState()
                                .stage,
                        pendingPreviews =
                            local.pendingPreviews.filter { preview ->
                                room.board.strokes.none { accepted ->
                                    accepted.id == preview.id && accepted.points.size >= preview.points.size
                                }
                            },
                    )
                }
                previousStatus = room.status
                previousBoardGeneration = room.board.generation
                previousError = room.error
            }
        }
        viewModelScope.launch {
            strokes.sendPendingStrokes()
        }
    }

    fun onUiEvent(event: HuddleUiEvent) {
        when (event) {
            is HuddleUiEvent.NameChanged, is HuddleUiEvent.ProfilePhotoSelected,
            is HuddleUiEvent.ProfileOrbColorSelected, HuddleUiEvent.EditProfile,
            HuddleUiEvent.DismissProfile, HuddleUiEvent.SaveProfile,
            HuddleUiEvent.RemoveProfilePhoto,
            -> {
                profileActions.handle(event)
            }

            is HuddleUiEvent.ColorSelected, is HuddleUiEvent.BrushWidthChanged,
            is HuddleUiEvent.Workspace, is HuddleUiEvent.StrokeStarted,
            is HuddleUiEvent.StrokeMoved, HuddleUiEvent.StrokeEnded,
            HuddleUiEvent.ClearBoard,
            -> {
                handleDrawingEvent(event)
            }

            is HuddleUiEvent.PeerSelected, is HuddleUiEvent.Group,
            is HuddleUiEvent.PeerInvitationAccepted, is HuddleUiEvent.PeerInvitationDeclined,
            HuddleUiEvent.OpenNearby, HuddleUiEvent.StartDiscovery,
            HuddleUiEvent.StopDiscovery, HuddleUiEvent.CancelWaitingHuddle,
            is HuddleUiEvent.RetryPeerInvitation, is HuddleUiEvent.RemoveWaitingInvitee,
            -> {
                peopleActions.handle(event)
            }

            is HuddleUiEvent.SavedCanvasSelected, HuddleUiEvent.LoadMoreCanvases,
            HuddleUiEvent.DuplicateSavedCanvas, HuddleUiEvent.NewPrivateCanvas,
            is HuddleUiEvent.HistorySelected, HuddleUiEvent.LoadMoreHistory,
            -> {
                historyActions.handle(event)
            }

            HuddleUiEvent.OpenJoin, HuddleUiEvent.OpenRoom,
            HuddleUiEvent.OpenCanvas, HuddleUiEvent.CreateHuddle,
            HuddleUiEvent.OpenTools, HuddleUiEvent.Back,
            -> {
                navigationActions.handle(event)
            }

            is HuddleUiEvent.ConnectionTextChanged, HuddleUiEvent.Host,
            HuddleUiEvent.Join, HuddleUiEvent.Reconnect,
            HuddleUiEvent.Leave, is HuddleUiEvent.LeaveAndInvite,
            -> {
                if (event == HuddleUiEvent.Leave || event is HuddleUiEvent.LeaveAndInvite) peopleActions.cancelPendingInvitations()
                connectionActions.handle(event)
            }
        }
    }

    private fun handleDrawingEvent(event: HuddleUiEvent): Boolean =
        when (event) {
            is HuddleUiEvent.ColorSelected -> {
                if (event.argb in HuddleUiState.BRUSH_COLORS) {
                    input.update { it.copy(selectedColor = event.argb) }
                }
                true
            }

            is HuddleUiEvent.BrushWidthChanged -> {
                if (event.value.isFinite()) {
                    input.update {
                        it.copy(
                            brushWidth = event.value.coerceIn(HuddleUiState.MIN_BRUSH_WIDTH, HuddleUiState.MAX_BRUSH_WIDTH),
                        )
                    }
                }
                true
            }

            is HuddleUiEvent.Workspace -> {
                val workspaceEvent = event.event
                if (workspaceEvent == CanvasWorkspaceUiEvent.OpenHistory) {
                    browseFromCanvas()
                } else if (workspaceEvent == CanvasWorkspaceUiEvent.Leave) {
                    onUiEvent(HuddleUiEvent.Leave)
                } else if (workspaceEvent is CanvasWorkspaceUiEvent.HostHandoff) {
                    handoffActions?.handle(workspaceEvent.event)
                } else {
                    canvas.onUiEvent(workspaceEvent)
                }
                true
            }

            is HuddleUiEvent.StrokeStarted -> {
                strokes.startStroke(event.point)
                true
            }

            is HuddleUiEvent.StrokeMoved -> {
                strokes.appendPoint(event.point)
                true
            }

            HuddleUiEvent.StrokeEnded -> {
                strokes.finishStroke()
                true
            }

            HuddleUiEvent.ClearBoard -> {
                if (repository.state.value.isHost) runAction { repository.clearBoard() }
                true
            }

            else -> {
                false
            }
        }

    private fun changeStage(stage: HuddleStage) {
        if (input.value.isWorking) return
        // Commit an in-flight gesture before opening tools; accepted work remains in the room.
        strokes.finishStroke()
        input.update {
            it.copy(
                stage = stage,
                actionError = null,
                selectedHistory =
                    if (stage ==
                        HuddleStage.HISTORY
                    ) {
                        it.selectedHistory
                    } else {
                        null
                    },
            )
        }
    }

    private fun handleGroup(event: HuddleGroupUiEvent) {
        if (uiState.value.stage != HuddleStage.GROUP || uiState.value.isWorking) return
        when (event) {
            HuddleGroupUiEvent.StartNew -> {
                groups?.start()
            }

            is HuddleGroupUiEvent.Restart -> {
                groups?.start(event.id)
            }

            HuddleGroupUiEvent.LoadMore -> {
                groups?.more()
            }

            HuddleGroupUiEvent.Retry -> {
                input.update { it.copy(actionError = null) }
                groups?.retry()
            }

            HuddleGroupUiEvent.Back -> {
                goBack()
            }
        }
    }

    private fun goBack() {
        when {
            uiState.value.isWaitingStudio && !uiState.value.isStudioHost -> {
                onUiEvent(HuddleUiEvent.Leave)
            }

            uiState.value.isWaitingStudio && uiState.value.stage == HuddleStage.NEARBY -> {
                return
            }

            uiState.value.stage == HuddleStage.GROUP -> {
                groups?.close()
                changeStage(HuddleStage.NEARBY)
            }

            uiState.value.showsWorkspace() -> browseFromCanvas()

            input.value.isPrivateCanvas && uiState.value.stage in setOf(HuddleStage.CANVAS, HuddleStage.HISTORY) -> {
                runAction {
                    canvas.flush().getOrThrow()
                    canvas.openLive()
                    input.update { it.copy(stage = homeStage, isPrivateCanvas = false, selectedHistory = null) }
                    Result.success(Unit)
                }
            }

            else -> {
                navigateBack()
            }
        }
    }

    private fun browseFromCanvas() {
        runAction {
            input.update { it.copy(isBrowsingCanvas = true) }
            try {
                canvas.prepareToBrowse().onSuccess { returnFromCanvas() }
            } finally {
                input.update { it.copy(isBrowsingCanvas = false) }
            }
        }
    }

    /** The current document is checkpointed before replacing the canvas view. */
    private fun returnFromCanvas() {
        if (input.value.isPrivateCanvas) canvas.openLive()
        input.update {
            it.copy(stage = homeStage, isPrivateCanvas = false, selectedHistory = null, actionError = null)
        }
    }

    private fun navigateBack() {
        val next = previousStage(stage = uiState.value.stage, hasRoom = uiState.value.hasRoom, hasNearby = nearby != null)
        if (next != null) {
            if (next == HuddleStage.ENTRY && repository.state.value.status == RoomConnectionStatus.DISCONNECTED && !uiState.value.hasRoom) {
                runAction { repository.leave().onSuccess { input.update { it.copy(stage = next) } } }
            } else {
                changeStage(next)
            }
        }
    }

    // Navigation effects cross repository/platform boundaries; always clear busy state and rethrow cancellation.
    @Suppress("TooGenericExceptionCaught")
    private fun runAction(action: suspend () -> Result<Unit>) {
        if (input.value.isWorking || groups
                ?.state
                ?.value
                ?.page
                ?.isStarting == true
        ) {
            return
        }
        strokes.discardDraft()
        input.update { it.copy(isWorking = true, actionError = null) }
        viewModelScope.launch {
            try {
                action().onFailure(::showError)
            } catch (error: Exception) {
                if (error is CancellationException) throw error
                showError(error)
            } finally {
                input.update { it.copy(isWorking = false) }
            }
        }
    }

    private fun showError(error: Throwable) {
        input.update { it.copy(actionError = error.message ?: error::class.simpleName) }
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    private fun observeSavedHuddles(history: HuddleHistoryRepository) {
        input.update { it.copy(isLoadingHistory = true) }
        viewModelScope.launch {
            historyLimit
                .flatMapLatest { limit ->
                    history.observeHistory(limit + 1).map { saved -> saved to limit }
                }.catch { error ->
                    showError(error)
                    input.update { it.copy(isLoadingHistory = false) }
                }.collect { (saved, limit) ->
                    input.update { it.copy(history = saved.take(limit), hasMoreHistory = saved.size > limit, isLoadingHistory = false) }
                }
        }
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    private fun observeCanvases(storage: CanvasStorageRepository) {
        viewModelScope.launch {
            canvasLimit
                .flatMapLatest { limit -> storage.observeSaved(limit + 1).map { saved -> saved to limit } }
                .catch { showError(it) }
                .collect { (saved, limit) ->
                    input.update { it.copy(savedCanvases = saved.take(limit), hasMoreCanvases = saved.size > limit) }
                }
        }
    }

    override fun onCleared() {
        canvas.close()
        strokes.close()
        repository.close()
        super.onCleared()
    }

    private companion object {
        const val HISTORY_PAGE_SIZE = 20
    }
}

private fun previousStage(
    stage: HuddleStage,
    hasRoom: Boolean,
    hasNearby: Boolean,
): HuddleStage? =
    when (stage) {
        HuddleStage.ENTRY -> null
        HuddleStage.NEARBY -> if (hasRoom) HuddleStage.CANVAS else null
        HuddleStage.GROUP -> HuddleStage.NEARBY
        HuddleStage.JOIN -> HuddleStage.ENTRY
        HuddleStage.ROOM -> HuddleStage.CANVAS
        HuddleStage.CANVAS -> if (hasNearby) HuddleStage.NEARBY else HuddleStage.ROOM
        HuddleStage.TOOLS -> HuddleStage.CANVAS
        HuddleStage.HISTORY -> HuddleStage.NEARBY
    }
