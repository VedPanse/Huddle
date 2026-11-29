package com.kotlinfoundation.koko.presentation.screens.huddle

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.benasher44.uuid.uuid4
import com.kotlinfoundation.koko.data.repository.CanvasAssetRepository
import com.kotlinfoundation.koko.data.repository.CanvasStorageRepository
import com.kotlinfoundation.koko.data.repository.DrawingRoomRepository
import com.kotlinfoundation.koko.data.repository.DrawingSession
import com.kotlinfoundation.koko.data.repository.HuddleHistoryRepository
import com.kotlinfoundation.koko.data.repository.NearbyRoomRepository
import com.kotlinfoundation.koko.data.repository.ProfilePhotoLoader
import com.kotlinfoundation.koko.domain.model.CanvasSavedWorkKind
import com.kotlinfoundation.koko.domain.model.OrbColor
import com.kotlinfoundation.koko.domain.model.drawing.DrawingLimits
import com.kotlinfoundation.koko.domain.model.drawing.DrawingPoint
import com.kotlinfoundation.koko.domain.model.drawing.DrawingStroke
import com.kotlinfoundation.koko.domain.model.drawing.RoomConnectionStatus
import com.kotlinfoundation.koko.domain.model.nearby.NearbyPeopleState
import com.kotlinfoundation.koko.presentation.canvas.HuddleCanvasRuntime
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.channels.Channel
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
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.TimeMark
import kotlin.time.TimeSource

/**
 * Maps room state to presentation state and batches pointer samples into ordered stroke updates.
 * Intermediate updates may be skipped under backpressure; each completed stroke is queued in order.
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
) : ViewModel() {
    constructor(repository: DrawingRoomRepository) : this(repository, repository, null, null, null, null, null, false)
    constructor(
        repository: NearbyRoomRepository,
        photoLoader: ProfilePhotoLoader,
        historyRepository: HuddleHistoryRepository? = null,
        storage: CanvasStorageRepository? = null,
        assets: CanvasAssetRepository? = null,
        showProfileOnLaunch: Boolean = false,
    ) : this(repository, null, repository, photoLoader, historyRepository, storage, assets, showProfileOnLaunch)
    internal constructor(repository: DrawingSession) : this(repository, null, null, null, null, null, null, false)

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
    private val pendingStrokes = Channel<PendingStroke>(capacity = 64)
    private val historyLimit = MutableStateFlow(HISTORY_PAGE_SIZE)
    private var drawingGeneration = 0L
    private var activeBoardGeneration: Long? = null
    private var lastSentAt: TimeMark? = null
    private val canvasLimit = MutableStateFlow(HISTORY_PAGE_SIZE)
    private val canvas =
        HuddleCanvasRuntime(
            scope = viewModelScope,
            session = repository,
            nearby = nearby,
            storage = storage,
            assets = assets,
            onError = ::showError,
            onHistory = { changeStage(HuddleStage.NEARBY) },
            onLeave = { onUiEvent(HuddleUiEvent.Leave) },
        )

    private val people: Flow<NearbyPeopleState?> = nearby?.peopleState ?: flowOf(null)
    val uiState: StateFlow<HuddleUiState> =
        combine(repository.state, input, people, canvas.uiState) { room, local, people, workspace ->
            local.copy(nearby = people, workspace = workspace).withRoomState(room)
        }.stateIn(viewModelScope, SharingStarted.Eagerly, input.value)

    init {
        if (nearby != null) {
            viewModelScope.launch {
                nearby.initialize().onFailure(::showError)
                if (showProfileOnLaunch) onUiEvent(HuddleUiEvent.EditProfile)
            }
        }
        historyRepository?.let(::observeSavedHuddles)
        storage?.let(::observeCanvases)
        viewModelScope.launch {
            var previousStatus = repository.state.value.status
            var previousBoardGeneration = repository.state.value.board.generation
            var previousError = repository.state.value.error
            var previouslyAdmitted = HuddleUiState(room = repository.state.value).hasRoom
            repository.state.collect { room ->
                if (room.board.generation != previousBoardGeneration ||
                    (room.status != RoomConnectionStatus.CONNECTED && previousStatus == RoomConnectionStatus.CONNECTED) ||
                    (room.error != null && room.error != previousError)
                ) {
                    discardDraft()
                }
                input.update { local ->
                    local.copy(
                        stage =
                            if (nearby != null && !previouslyAdmitted && HuddleUiState(room = room).hasRoom &&
                                local.stage != HuddleStage.CANVAS
                            ) {
                                HuddleStage.ROOM
                            } else {
                                local.copy(nearby = nearby?.peopleState?.value).withRoomState(room).stage
                            },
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
                previouslyAdmitted = HuddleUiState(room = room).hasRoom
            }
        }
        viewModelScope.launch {
            for (pending in pendingStrokes) {
                if (pending.generation == drawingGeneration && repository.state.value.status == RoomConnectionStatus.CONNECTED) {
                    repository.sendStroke(pending.stroke, pending.boardGeneration).onFailure(::showError)
                }
            }
        }
    }

    fun onUiEvent(event: HuddleUiEvent) {
        when (event) {
            is HuddleUiEvent.NameChanged -> {
                input.update { it.copy(displayName = event.value.take(DrawingLimits.MAX_NAME_LENGTH)) }
            }

            is HuddleUiEvent.ConnectionTextChanged -> {
                input.update { it.copy(connectionText = event.value.take(256)) }
            }

            is HuddleUiEvent.ColorSelected -> {
                if (event.argb in HuddleUiState.BRUSH_COLORS) {
                    input.update { it.copy(selectedColor = event.argb) }
                }
            }

            is HuddleUiEvent.BrushWidthChanged -> {
                if (event.value.isFinite()) {
                    input.update {
                        it.copy(
                            brushWidth = event.value.coerceIn(HuddleUiState.MIN_BRUSH_WIDTH, HuddleUiState.MAX_BRUSH_WIDTH),
                        )
                    }
                }
            }

            is HuddleUiEvent.PeerSelected -> {
                nearby?.let { runAction { it.invite(event.endpointId) } }
            }

            is HuddleUiEvent.PeerInvitationAccepted -> {
                nearby?.let {
                    runAction {
                        canvas.flush().getOrThrow()
                        it.acceptInvitation(event.id).onSuccess {
                            canvas.openLive()
                            input.update { local -> local.copy(isPrivateCanvas = false) }
                        }
                    }
                }
            }

            is HuddleUiEvent.PeerInvitationDeclined -> {
                nearby?.let { runAction { it.declineInvitation(event.id) } }
            }

            is HuddleUiEvent.ProfilePhotoSelected -> {
                if (photoLoader != null) {
                    runAction {
                        photoLoader.load(event.file).map { bytes -> input.update { it.copy(profilePhoto = bytes) } }
                    }
                }
            }

            is HuddleUiEvent.ProfileOrbColorSelected -> {
                input.update { it.copy(profileOrbColor = event.color) }
            }

            is HuddleUiEvent.Workspace -> {
                canvas.onUiEvent(event.event)
            }

            is HuddleUiEvent.SavedCanvasSelected -> {
                runAction {
                    val saved = canvas.openSaved(event.id)
                    input.update {
                        it.copy(
                            isPrivateCanvas = true,
                            selectedHistory = null,
                            stage =
                                if (saved.kind ==
                                    CanvasSavedWorkKind.DRAFT
                                ) {
                                    HuddleStage.CANVAS
                                } else {
                                    HuddleStage.HISTORY
                                },
                        )
                    }
                    Result.success(Unit)
                }
            }

            HuddleUiEvent.LoadMoreCanvases -> {
                if (input.value.hasMoreCanvases) canvasLimit.update { (it + HISTORY_PAGE_SIZE).coerceAtMost(999) }
            }

            HuddleUiEvent.DuplicateSavedCanvas -> {
                runAction {
                    canvas.duplicateSaved()
                    input.update { it.copy(isPrivateCanvas = true, selectedHistory = null, stage = HuddleStage.CANVAS) }
                    Result.success(Unit)
                }
            }

            HuddleUiEvent.NewPrivateCanvas -> {
                runAction {
                    canvas.newPrivate()
                    input.update { it.copy(isPrivateCanvas = true, selectedHistory = null, stage = HuddleStage.CANVAS) }
                    Result.success(Unit)
                }
            }

            is HuddleUiEvent.HistorySelected -> {
                historyRepository?.let { history ->
                    runAction {
                        val saved =
                            history.get(event.id).getOrElse { return@runAction Result.failure(it) }
                                ?: return@runAction Result.failure(IllegalStateException("This saved huddle is no longer available."))
                        input.update { it.copy(selectedHistory = saved, stage = HuddleStage.HISTORY) }
                        Result.success(Unit)
                    }
                }
            }

            HuddleUiEvent.LoadMoreHistory -> {
                if (input.value.hasMoreHistory && !input.value.isLoadingHistory) {
                    input.update { it.copy(isLoadingHistory = true) }
                    historyLimit.update { it + HISTORY_PAGE_SIZE }
                }
            }

            HuddleUiEvent.OpenNearby -> {
                if (nearby != null) changeStage(HuddleStage.NEARBY)
            }

            HuddleUiEvent.StartDiscovery -> {
                nearby?.let {
                    viewModelScope.launch {
                        it
                            .startDiscovery()
                            .onSuccess { input.update { it.copy(actionError = null) } }
                            .onFailure(::showError)
                    }
                }
            }

            HuddleUiEvent.StopDiscovery -> {
                nearby?.let {
                    viewModelScope.launch { it.stopDiscovery().onFailure(::showError) }
                }
            }

            HuddleUiEvent.EditProfile -> {
                val profile = nearby?.peopleState?.value?.profile
                input.update {
                    it.copy(
                        isEditingProfile = true,
                        displayName = profile?.displayName.orEmpty(),
                        profilePhoto = profile?.photoBytes.orEmpty(),
                        profileOrbColor = profile?.orbColor ?: OrbColor.EMERALD,
                    )
                }
            }

            HuddleUiEvent.DismissProfile -> {
                input.update { it.copy(isEditingProfile = false) }
            }

            HuddleUiEvent.SaveProfile -> {
                nearby?.let { people ->
                    runAction {
                        people
                            .saveProfile(input.value.displayName.trim(), input.value.profilePhoto, input.value.profileOrbColor)
                            .onSuccess { input.update { it.copy(isEditingProfile = false) } }
                    }
                }
            }

            HuddleUiEvent.RemoveProfilePhoto -> {
                input.update { it.copy(profilePhoto = emptyList()) }
            }

            HuddleUiEvent.OpenJoin -> {
                if (!uiState.value.hasRoom) changeStage(HuddleStage.JOIN)
            }

            HuddleUiEvent.OpenRoom -> {
                if (uiState.value.hasRoom) changeStage(if (nearby != null) HuddleStage.NEARBY else HuddleStage.ROOM)
            }

            HuddleUiEvent.OpenCanvas -> {
                if (uiState.value.hasRoom) {
                    canvas.openLive()
                    input.update { it.copy(isPrivateCanvas = false) }
                    changeStage(HuddleStage.CANVAS)
                }
            }

            HuddleUiEvent.CreateHuddle -> {
                if (uiState.value.canCreateHuddle) {
                    if (uiState.value.hasRoom) {
                        canvas.openLive()
                        input.update { it.copy(isPrivateCanvas = false) }
                        changeStage(HuddleStage.CANVAS)
                    } else {
                        nearby?.let { people ->
                            runAction {
                                canvas.flush().getOrThrow()
                                people.createHuddle().onSuccess {
                                    canvas.openLive()
                                    input.update { it.copy(stage = HuddleStage.CANVAS, selectedHistory = null, isPrivateCanvas = false) }
                                }
                            }
                        }
                    }
                }
            }

            HuddleUiEvent.OpenTools -> {
                if (uiState.value.hasRoom) changeStage(HuddleStage.TOOLS)
            }

            HuddleUiEvent.Back -> {
                goBack()
            }

            is HuddleUiEvent.StrokeStarted -> {
                startStroke(event.point)
            }

            is HuddleUiEvent.StrokeMoved -> {
                appendPoint(event.point)
            }

            HuddleUiEvent.StrokeEnded -> {
                finishStroke()
            }

            HuddleUiEvent.Host -> {
                if (invitations != null && uiState.value.canCreate) {
                    runAction {
                        val prepared = prepareNewRoom()
                        if (prepared.isFailure) prepared else invitations.host(input.value.displayName.trim())
                    }
                }
            }

            HuddleUiEvent.Join -> {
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

            HuddleUiEvent.Reconnect -> {
                runAction { nearby?.reconnect() ?: requireNotNull(invitations).reconnect() }
            }

            HuddleUiEvent.Leave -> {
                runAction {
                    canvas.flush().getOrThrow()
                    if (input.value.isPrivateCanvas) {
                        canvas.openLive()
                        input.update { it.copy(stage = homeStage, isPrivateCanvas = false, selectedHistory = null) }
                        Result.success(Unit)
                    } else {
                        repository.leave().onSuccess { input.update { it.copy(stage = homeStage, isPrivateCanvas = false) } }
                    }
                }
            }

            HuddleUiEvent.ClearBoard -> {
                if (repository.state.value.isHost) runAction { repository.clearBoard() }
            }
        }
    }

    private fun startStroke(point: DrawingPoint) {
        if (!uiState.value.canDraw) return
        // The channel bounds pending samples; this bounds completed gestures and their previews
        // as well, so a slow peer cannot create an unbounded queue of suspended final sends.
        if (input.value.pendingPreviews.size >= MAX_PENDING_STROKES) {
            showError(IllegalStateException("Drawing is catching up. Wait for the shared canvas before adding more strokes."))
            return
        }
        val stroke =
            DrawingStroke(
                id = uuid4().toString(),
                authorId = repository.state.value.participantId,
                colorArgb = input.value.selectedColor,
                width = input.value.brushWidth,
                points = listOf(point),
            )
        activeBoardGeneration = repository.state.value.board.generation
        input.update { it.copy(draftStroke = stroke, actionError = null) }
        pendingStrokes.trySend(PendingStroke(drawingGeneration, activeBoardGeneration ?: return, stroke))
        lastSentAt = TimeSource.Monotonic.markNow()
    }

    private fun appendPoint(point: DrawingPoint) {
        if (!uiState.value.canDraw) return
        val previous = input.value.draftStroke ?: return
        if (previous.points.last() == point) return
        if (previous.points.size >= DrawingLimits.MAX_POINTS_PER_STROKE) {
            finishStroke()
            startStroke(previous.points.last())
            appendPoint(point)
            return
        }
        val stroke = previous.copy(points = previous.points + point)
        input.update { it.copy(draftStroke = stroke) }
        if (lastSentAt?.elapsedNow()?.let { it >= 40.milliseconds } != false) {
            if (pendingStrokes.trySend(PendingStroke(drawingGeneration, activeBoardGeneration ?: return, stroke)).isSuccess) {
                lastSentAt = TimeSource.Monotonic.markNow()
            }
        }
    }

    private fun finishStroke() {
        val stroke = input.value.draftStroke ?: return
        val pending = PendingStroke(drawingGeneration, activeBoardGeneration ?: return, stroke)
        // UNDISPATCHED preserves final-update ordering even if a new gesture starts immediately.
        viewModelScope.launch(start = CoroutineStart.UNDISPATCHED) {
            pendingStrokes.send(pending)
        }
        input.update { it.copy(draftStroke = null, pendingPreviews = it.pendingPreviews + stroke) }
        activeBoardGeneration = null
        lastSentAt = null
    }

    private fun discardDraft() {
        drawingGeneration += 1
        input.update { it.copy(draftStroke = null, pendingPreviews = emptyList()) }
        activeBoardGeneration = null
        lastSentAt = null
    }

    private fun changeStage(stage: HuddleStage) {
        if (input.value.isWorking) return
        // Commit an in-flight gesture before opening tools; accepted work remains in the room.
        finishStroke()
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

    private fun goBack() {
        if (input.value.isPrivateCanvas && uiState.value.stage in setOf(HuddleStage.CANVAS, HuddleStage.HISTORY)) {
            runAction {
                canvas.flush().getOrThrow()
                canvas.openLive()
                input.update { it.copy(stage = homeStage, isPrivateCanvas = false, selectedHistory = null) }
                Result.success(Unit)
            }
            return
        }
        val next =
            when (uiState.value.stage) {
                HuddleStage.ENTRY -> return
                HuddleStage.NEARBY -> if (uiState.value.hasRoom) HuddleStage.CANVAS else return
                HuddleStage.JOIN -> HuddleStage.ENTRY
                HuddleStage.ROOM -> HuddleStage.CANVAS
                HuddleStage.CANVAS -> if (nearby != null) HuddleStage.NEARBY else HuddleStage.ROOM
                HuddleStage.TOOLS -> HuddleStage.CANVAS
                HuddleStage.HISTORY -> HuddleStage.NEARBY
            }
        if (next == HuddleStage.ENTRY && repository.state.value.status == RoomConnectionStatus.DISCONNECTED && !uiState.value.hasRoom) {
            runAction { repository.leave().onSuccess { input.update { it.copy(stage = next) } } }
        } else {
            changeStage(next)
        }
    }

    private suspend fun prepareNewRoom(): Result<Unit> =
        if (repository.state.value.status == RoomConnectionStatus.DISCONNECTED) {
            repository.leave()
        } else {
            Result.success(Unit)
        }

    private fun runAction(action: suspend () -> Result<Unit>) {
        if (input.value.isWorking) return
        discardDraft()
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
                }.catch {
                    showError(it)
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
        pendingStrokes.close()
        repository.close()
        super.onCleared()
    }

    private data class PendingStroke(
        val generation: Long,
        val boardGeneration: Long,
        val stroke: DrawingStroke,
    )

    private companion object {
        const val MAX_PENDING_STROKES = 32
        const val HISTORY_PAGE_SIZE = 20
    }
}
