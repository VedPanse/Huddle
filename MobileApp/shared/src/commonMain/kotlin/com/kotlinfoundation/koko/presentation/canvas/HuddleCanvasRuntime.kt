package com.kotlinfoundation.koko.presentation.canvas

import com.benasher44.uuid.uuid4
import com.kotlinfoundation.koko.data.repository.CanvasAssetRepository
import com.kotlinfoundation.koko.data.repository.CanvasBranchRepository
import com.kotlinfoundation.koko.data.repository.CanvasHuddleLineageRepository
import com.kotlinfoundation.koko.data.repository.CanvasStorageRepository
import com.kotlinfoundation.koko.data.repository.DrawingSession
import com.kotlinfoundation.koko.data.repository.NearbyRoomRepository
import com.kotlinfoundation.koko.data.source.local.canvas.CanvasDocumentCodec
import com.kotlinfoundation.koko.data.source.local.canvas.CanvasReplayCodec
import com.kotlinfoundation.koko.data.source.nearby.CanvasLatestCadence
import com.kotlinfoundation.koko.data.source.nearby.monotonicCanvasMillis
import com.kotlinfoundation.koko.domain.canvas.CanvasHost
import com.kotlinfoundation.koko.domain.model.CanvasAssetKind
import com.kotlinfoundation.koko.domain.model.CanvasSavedWork
import com.kotlinfoundation.koko.domain.model.CanvasSavedWorkKind
import com.kotlinfoundation.koko.domain.model.canvas.CanvasCommand
import com.kotlinfoundation.koko.domain.model.canvas.CanvasDocument
import com.kotlinfoundation.koko.domain.model.canvas.CanvasInkPhase
import com.kotlinfoundation.koko.domain.model.canvas.CanvasIntentRejection
import com.kotlinfoundation.koko.domain.model.canvas.CanvasOperation
import com.kotlinfoundation.koko.domain.model.canvas.CanvasReplay
import com.kotlinfoundation.koko.domain.model.drawing.Participant
import com.kotlinfoundation.koko.domain.model.drawing.RoomConnectionStatus
import com.kotlinfoundation.koko.domain.model.nearby.NearbyActivityPhase
import com.kotlinfoundation.koko.presentation.components.canvas.CanvasEditorController
import com.kotlinfoundation.koko.presentation.screens.canvasworkspace.CanvasGameAction
import com.kotlinfoundation.koko.presentation.screens.canvasworkspace.CanvasPersonUiState
import com.kotlinfoundation.koko.presentation.screens.canvasworkspace.CanvasViewport
import com.kotlinfoundation.koko.presentation.screens.canvasworkspace.CanvasWorkspaceEffect
import com.kotlinfoundation.koko.presentation.screens.canvasworkspace.CanvasWorkspaceSharedState
import com.kotlinfoundation.koko.presentation.screens.canvasworkspace.CanvasWorkspaceUiEvent
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.time.Clock
import kotlin.time.Duration.Companion.milliseconds

/** Coordinates editor effects and bounded local checkpoints without putting transport into UI code. */
internal class HuddleCanvasRuntime(
    private val scope: CoroutineScope,
    private val session: DrawingSession,
    private val nearby: NearbyRoomRepository?,
    private val storage: CanvasStorageRepository?,
    private val assets: CanvasAssetRepository?,
    private val onError: (Throwable) -> Unit,
    private val onHistory: () -> Unit,
    private val onLeave: () -> Unit,
    private val nowEpochMillis: () -> Long = { Clock.System.now().toEpochMilliseconds() },
    inkClock: () -> Long = monotonicCanvasMillis(),
) {
    private val actions = RuntimeEffects(this)
    private val projection = RuntimeProjection(this)
    private val liveProjection = CanvasLiveProjection()
    private val privateView = PrivateCanvasView(this)

    /** Private effect dispatch collaborator; lifecycle and mutable ownership stay with the runtime. */
    private class RuntimeEffects(
        private val owner: HuddleCanvasRuntime,
    ) {
        fun effect(effect: CanvasWorkspaceEffect) {
            with(owner) {
                if (closed) return
                if (effect.isFileAction()) {
                    if (fileActionQueued || fileActions.isBusy) return
                    fileActionQueued = true
                }
                when (effect) {
                    is CanvasWorkspaceEffect.InkPreview -> {
                        effect.emission?.let(previews::offer)
                    }

                    is CanvasWorkspaceEffect.PresenceChanged -> {
                        presence.offer(effect)
                    }

                    else -> {
                        if (effects
                                .trySend(
                                    QueuedEffect.Work(
                                        effect,
                                        editor.uiState.value.document.id,
                                        if (effect.isFileAction()) projection.fileContext() else null,
                                    ),
                                ).isFailure
                        ) {
                            if (effect.isFileAction()) fileActionQueued = false
                            actions.report(
                                IllegalStateException("The canvas is catching up. Wait before making another change."),
                            )
                        }
                    }
                }
            }
        }

        suspend fun consume(effect: CanvasWorkspaceEffect) {
            with(owner) {
                when (effect) {
                    is CanvasWorkspaceEffect.Commit -> {
                        actions.commit(effect.command, effect.intentId)
                    }

                    is CanvasWorkspaceEffect.Offline -> {
                        offline?.handle(effect.event)
                    }

                    is CanvasWorkspaceEffect.ImportPhoto,
                    is CanvasWorkspaceEffect.ImportFile,
                    is CanvasWorkspaceEffect.DownloadAsset,
                    is CanvasWorkspaceEffect.Export,
                    -> {
                        error("File actions must use their owned worker.")
                    }

                    is CanvasWorkspaceEffect.SavePrivateDraft -> {
                        projection.requireStorage()
                        val document =
                            if (privateMode &&
                                selectedWork?.kind != CanvasSavedWorkKind.HUDDLE
                            ) {
                                effect.document
                            } else {
                                effect.document.copy(id = uuid4().toString())
                            }
                        projection.checkpoint(document, CanvasSavedWorkKind.DRAFT)
                        flush(drainEffects = false).getOrThrow()
                    }

                    CanvasWorkspaceEffect.OpenHistory -> {
                        projection.invalidateFileActions()
                        flush(drainEffects = false).getOrThrow()
                        onHistory()
                    }

                    CanvasWorkspaceEffect.Leave -> {
                        projection.invalidateFileActions()
                        flush(drainEffects = false).getOrThrow()
                        onLeave()
                    }

                    is CanvasWorkspaceEffect.Game -> {
                        actions.game(effect.action)
                    }

                    is CanvasWorkspaceEffect.InkPreview, is CanvasWorkspaceEffect.PresenceChanged -> {}
                }
            }
        }

        suspend fun commit(
            command: CanvasCommand,
            intentId: String? = null,
        ) {
            with(owner) {
                val authority = privateHost
                if (privateMode) {
                    require(selectedWork?.kind != CanvasSavedWorkKind.HUDDLE) { "Make a copy to edit this saved huddle." }
                    val host = requireNotNull(authority)
                    val operation = CanvasOperation(uuid4().toString(), host.document.generation, command)
                    try {
                        host.apply(operation, projection.actorId(), projection.now())
                    } catch (error: IllegalArgumentException) {
                        if (intentId != null) {
                            editor.reportError(
                                error.message,
                                CanvasIntentRejection(
                                    operation.id,
                                    intentId,
                                    host.document.id,
                                    operation.generation,
                                    error.message ?: "This edit could not be applied.",
                                ),
                            )
                        }
                        throw error
                    }
                    projection.checkpoint(host.document, CanvasSavedWorkKind.DRAFT)
                    privateView.refresh()
                } else {
                    requireNotNull(nearby) { "Nearby canvas editing is unavailable." }.submitCanvas(command, intentId).getOrThrow()
                }
            }
        }

        /** A successful navigation flush must include the latest editable private authority, even after a dropped autosave. */
        fun checkpointPrivate(): Result<Unit> =
            with(owner) {
                val document = privateHost?.document?.takeIf { privateMode && selectedWork?.kind != CanvasSavedWorkKind.HUDDLE }
                document?.let { projection.checkpoint(it, CanvasSavedWorkKind.DRAFT) } ?: Result.success(Unit)
            }

        /** The editor observer may lag a just-confirmed quorum write; flush the actual native accepted checkpoint. */
        fun checkpointLive(): Result<Unit> =
            with(owner) {
                val native = nearby ?: return Result.success(Unit)
                if (privateMode) return Result.success(Unit)
                val live = native.canvasState.value
                val activity = native.peopleState.value.activity
                if (!live.ready) return Result.success(Unit)
                if (activity?.phase != NearbyActivityPhase.CANVAS || activity.id != live.document.id) return Result.success(Unit)
                val shared = live.wasShared || live.document.id in accepted || session.state.value.participants.size > 1
                if (shared) accepted += live.document.id
                projection.checkpoint(live.document, if (shared) CanvasSavedWorkKind.HUDDLE else CanvasSavedWorkKind.DRAFT)
            }

        /** A private copy must remain available when shared authority cannot obtain a quorum. */
        suspend fun prepareOfflineCopy() {
            with(owner) {
                if (!closed) drainQueuedEffects()
                checkpointLive().getOrThrow()
                checkpoints.flush().getOrThrow()
            }
        }

        suspend fun drainQueuedEffects() {
            with(owner) {
                val complete = CompletableDeferred<Unit>()
                effects.send(QueuedEffect.Barrier(complete))
                complete.await()
            }
        }

        /** Drain older queued work before retrying a private capture that could not fit in the bounded queue. */
        suspend fun flushClosed(privateCapture: Result<Unit>) {
            with(owner) {
                val flushed = checkpoints.flush()
                flushed.onFailure(onError)
                if (flushed.isSuccess && privateCapture.isFailure && checkpointPrivate().isSuccess) {
                    checkpoints.flush().onFailure(onError)
                }
            }
        }

        suspend fun game(action: CanvasGameAction) {
            with(owner) {
                require(!privateMode) { "Create a huddle with other people before playing a game." }
                val repository = requireNotNull(nearby)
                when (action) {
                    is CanvasGameAction.Create -> {
                        repository
                            .canvasGame(
                                "create",
                                "",
                                "${action.center.x},${action.center.y}",
                            ).getOrThrow()
                    }

                    is CanvasGameAction.Join -> {
                        repository.canvasGame("join", action.activityId).getOrThrow()
                    }

                    is CanvasGameAction.Start -> {
                        repository.canvasGame("start", action.activityId).getOrThrow()
                    }

                    is CanvasGameAction.Guess -> {
                        repository.canvasGame("guess", action.activityId, action.text).getOrThrow()
                    }

                    is CanvasGameAction.Advance -> {
                        repository.canvasGame("advance", action.activityId).getOrThrow()
                    }

                    is CanvasGameAction.Leave -> {
                        repository.canvasGame("leave", action.activityId).getOrThrow()
                    }

                    is CanvasGameAction.Draw -> {
                        val document =
                            repository.canvasState.value.gameDocuments[action.activityId]
                                ?: CanvasDocument(id = action.activityId)
                        repository
                            .canvasGame(
                                "draw",
                                action.activityId,
                                CanvasDocumentCodec.encodeOperation(
                                    CanvasOperation(uuid4().toString(), document.generation, action.command),
                                ),
                            ).getOrThrow()
                    }
                }
            }
        }

        // Editor effects cross platform/storage boundaries; report any failure but preserve cancellation.
        @Suppress("TooGenericExceptionCaught")
        suspend fun safely(action: suspend () -> Unit) {
            with(owner) {
                try {
                    action()
                } catch (error: Exception) {
                    if (error is CancellationException) throw error
                    actions.report(error)
                }
            }
        }

        fun report(error: Throwable) {
            with(owner) {
                editor.reportError(error.message ?: "This canvas action could not finish.")
                onError(error)
            }
        }
    }

    /** Private projection/checkpoint collaborator; lifecycle and mutable ownership stay with the runtime. */
    private class RuntimeProjection(
        private val owner: HuddleCanvasRuntime,
    ) {
        private var photoDocument: CanvasDocument? = null
        private var photoViewport: CanvasViewport? = null
        private var photoSource: Map<String, ByteArray>? = null
        private var photoPrivate: Map<String, ByteArray>? = null
        private var checkpointDocument: CanvasDocument? = null
        private var checkpointKind: CanvasSavedWorkKind? = null
        private var checkpointPeople: List<Participant>? = null

        fun checkpoint(
            document: CanvasDocument,
            kind: CanvasSavedWorkKind,
        ): Result<Unit> =
            with(owner) {
                if (storage == null) return Result.success(Unit)
                val roster = session.state.value.participants
                if (checkpointDocument === document && checkpointKind == kind && checkpointPeople == roster) return Result.success(Unit)
                val result =
                    checkpoints.record(document, kind) {
                        val actor = projection.actorId()
                        val saved = selectedWork?.takeIf { it.id == document.id && it.ownerId == actor }
                        val time = projection.now()
                        val owner = saved?.ownerId ?: actor
                        val participants =
                            if (kind == CanvasSavedWorkKind.HUDDLE) {
                                session.state.value.participants
                            } else if (privateMode && saved?.kind == CanvasSavedWorkKind.DRAFT) {
                                saved.participants
                            } else {
                                listOf(
                                    Participant(
                                        owner,
                                        nearby
                                            ?.peopleState
                                            ?.value
                                            ?.profile
                                            ?.displayName
                                            ?.ifBlank { "You" } ?: "You",
                                    ),
                                )
                            }
                        CanvasCheckpointJournal.Metadata(saved, owner, participants, time, projection.visibleDocumentIds())
                    }
                if (result.isSuccess) {
                    checkpointDocument = document
                    checkpointKind = kind
                    checkpointPeople = roster
                }
                result
            }

        fun visibleDocumentIds(): Set<String> =
            with(owner) {
                setOfNotNull(
                    privateHost?.document?.id,
                    nearby
                        ?.canvasState
                        ?.value
                        ?.document
                        ?.id,
                )
            }

        fun trimReplayMemory() =
            with(owner) {
                checkpoints.retainReplays(projection.visibleDocumentIds())
            }

        fun photoViewKey(): PhotoViewKey {
            with(owner) {
                val state = editor.uiState.value
                return PhotoViewKey(
                    state.shared.document.id,
                    state.shared.document.revision,
                    state.shared.document.generation,
                    state.replayIndex,
                    state.activeGameId,
                    state.viewport,
                    privateMode,
                )
            }
        }

        suspend fun refreshVisiblePhotos(key: PhotoViewKey) {
            with(owner) {
                if (closed || assets == null) return
                val state = editor.uiState.value
                val ids = visibleCanvasPhotoIds(state.document, state.viewport.bounds)
                val available = state.shared.assets.toMutableMap()
                for (id in ids.filterNot { it in available }) {
                    val asset = assets.get(id).getOrThrow() ?: continue
                    if (asset.kind == CanvasAssetKind.PHOTO) available[id] = asset.bytes.toByteArray()
                }
                if (closed || key != projection.photoViewKey()) return
                privateAssets = boundedCanvasPhotoCache(ids, available)
                if (state.shared.assets.keys != privateAssets.keys ||
                    state.shared.assets.any { (id, bytes) -> privateAssets[id] !== bytes }
                ) {
                    editor.updateShared(
                        editor.uiState.value.shared
                            .copy(assets = privateAssets),
                    )
                }
            }
        }

        fun publishShared(shared: CanvasWorkspaceSharedState) {
            with(owner) {
                val state = editor.uiState.value
                if (state.shared.document.id != shared.document.id ||
                    state.shared.document.generation != shared.document.generation ||
                    state.shared.isConnected != shared.isConnected
                ) {
                    previews.clear()
                    presence.clear()
                }
                val visible =
                    if (state.replayIndex != null && state.shared.document.id == shared.document.id) {
                        shared.replay?.let {
                            it.frame(state.replayIndex.coerceIn(0, it.frameCount - 1))
                        } ?: shared.document
                    } else {
                        shared.document
                    }
                val unchangedPhotos =
                    photoDocument === visible && photoViewport == state.viewport &&
                        photoSource === shared.assets && photoPrivate === privateAssets
                val cached =
                    if (unchangedPhotos) {
                        state.shared.assets
                    } else {
                        photoDocument = visible
                        photoViewport = state.viewport
                        photoSource = shared.assets
                        photoPrivate = privateAssets
                        val ids = visibleCanvasPhotoIds(visible, state.viewport.bounds)
                        boundedCanvasPhotoCache(ids, shared.assets + privateAssets)
                    }
                editor.updateShared(shared.copy(assets = cached))
            }
        }

        fun actorId(): String =
            with(owner) {
                nearby
                    ?.peopleState
                    ?.value
                    ?.profile
                    ?.id ?: session.state.value.participantId
                    .ifBlank { "local" }
            }

        fun requireStorage(): CanvasStorageRepository =
            with(owner) {
                requireNotNull(storage) { "Canvas storage is unavailable." }
            }

        fun now(): Long = owner.nowEpochMillis()

        fun fileContext(): CanvasFileContext {
            with(owner) {
                val state = editor.uiState.value
                return CanvasFileContext(
                    documentId = state.document.id,
                    generation = state.document.generation,
                    actorId = projection.actorId(),
                    viewEpoch = fileViewEpoch,
                    privateMode = privateMode,
                    gameId = state.activeGameId,
                    replayIndex = state.replayIndex,
                    connectionStatus = if (privateMode) null else session.state.value.status,
                    activityId =
                        if (privateMode) {
                            null
                        } else {
                            nearby
                                ?.peopleState
                                ?.value
                                ?.activity
                                ?.id
                        },
                    hostProfileId =
                        if (privateMode) {
                            null
                        } else {
                            nearby
                                ?.peopleState
                                ?.value
                                ?.activity
                                ?.hostProfileId
                        },
                )
            }
        }

        fun invalidateFileActions() {
            with(owner) {
                fileViewEpoch++
                fileActions.contextChanged()
            }
        }
    }

    val editor = CanvasEditorController(actions::effect)
    val uiState = editor.uiState
    private val effects = Channel<QueuedEffect>(128)
    private val previews =
        CanvasInkEffects(scope, { emission ->
            val state = editor.uiState.value
            val game = emission.gameId?.let { id -> state.shared.games.firstOrNull { it.id == id } }
            val document = if (emission.gameId == null) state.shared.document else game?.document
            val visibleUpdate = emission.phase != CanvasInkPhase.UPDATE || state.activeGameId == emission.gameId
            if (!privateMode && document != null && document.id == emission.documentId) {
                val currentEmission =
                    document.generation == emission.generation && visibleUpdate && game?.turn == emission.turnIndex
                if (currentEmission) actions.safely { nearby?.previewCanvas(emission)?.getOrThrow() }
            }
        }, inkClock)
    private val presence =
        CanvasLatestCadence<CanvasWorkspaceEffect.PresenceChanged>(scope, 500L, { effect ->
            if (!privateMode) actions.safely { nearby?.presenceCanvas(effect.cursor, effect.viewport)?.getOrThrow() }
        })
    private val checkpoints = CanvasCheckpointJournal(scope, storage, actions::report)
    private val accepted = mutableSetOf<String>()
    private var privateHost: CanvasHost? = null
    private var selectedWork: CanvasSavedWork? = null
    private var privateAssets = emptyMap<String, ByteArray>()
    private var privateMode = false
    private var closed = false
    private var fileViewEpoch = 0L
    private var fileActionQueued = false
    private var offline: CanvasBranchesRuntime? = null
    private val fileOperations =
        CanvasFileOperations(
            assets = assets,
            nearby = nearby,
            currentState = { editor.uiState.value },
            isPrivate = { privateMode },
            actorId = projection::actorId,
            cachePrivatePhoto = { asset ->
                privateAssets =
                    boundedCanvasPhotoCache(
                        listOf(asset.id) + privateAssets.keys,
                        privateAssets + (asset.id to asset.bytes.toByteArray()),
                    )
            },
            commit = { actions.commit(it) },
        )
    private val fileActions =
        CanvasFileActions(scope, projection::fileContext, { editor.reportStatus(fileAction = it) }) { effect ->
            fileOperations.execute(effect, this)
        }
    val inputGate = CanvasInputGate(editor, projection::invalidateFileActions)
    val handoffCheckpoint =
        CanvasHandoffCheckpoint(
            nearby,
            session,
            checkpoints,
            { flush() },
            projection::now,
            projection::visibleDocumentIds,
        )

    init {
        scope.launch {
            editor.uiState
                .map { projection.fileContext() }
                .distinctUntilChanged()
                .collect { fileActions.contextChanged() }
        }
        scope.launch {
            editor.uiState.map { projection.photoViewKey() }.distinctUntilChanged().collectLatest { key ->
                delay(VISIBLE_PHOTO_COALESCE_MILLIS.milliseconds)
                actions.safely { projection.refreshVisiblePhotos(key) }
            }
        }
        scope.launch {
            for (queued in effects) {
                when (queued) {
                    is QueuedEffect.Barrier -> {
                        queued.complete.complete(Unit)
                    }

                    is QueuedEffect.Work -> {
                        val effect = queued.effect
                        if (effect.isFileAction()) fileActionQueued = false
                        if (queued.documentId == editor.uiState.value.document.id) {
                            if (effect.isFileAction()) {
                                fileActions.start(effect, requireNotNull(queued.fileContext))
                            } else {
                                actions.safely { actions.consume(effect) }
                            }
                        }
                    }
                }
            }
        }
        nearby?.let { repository ->
            scope.launch {
                combine(
                    repository.canvasState,
                    session.state,
                    repository.peopleState,
                ) { live, room, people -> Triple(live, room, people) }.collect { (live, room, people) ->
                    val canvasOpen = people.activity?.phase == NearbyActivityPhase.CANVAS
                    val readyLiveCanvas =
                        room.status == RoomConnectionStatus.CONNECTED && live.ready &&
                            live.document.id != "canvas" && people.activity?.id == live.document.id
                    if (canvasOpen && readyLiveCanvas) {
                        if (live.wasShared || room.participants.size > 1 || !room.isHost) accepted += live.document.id
                        projection.checkpoint(
                            live.document,
                            if (live.document.id in
                                accepted
                            ) {
                                CanvasSavedWorkKind.HUDDLE
                            } else {
                                CanvasSavedWorkKind.DRAFT
                            },
                        )
                    }
                    if (!privateMode) {
                        val shared =
                            if (canvasOpen) {
                                liveProjection.project(live, room, people).copy(replay = checkpoints.replay(live.document.id))
                            } else {
                                CanvasWorkspaceSharedState(userId = people.profile?.id.orEmpty(), isConnected = false)
                            }
                        projection.publishShared(shared)
                        live.rejectedIntents.forEach { editor.reportError(it.message, it) }
                        if (readyLiveCanvas) inputGate.recovery(false)
                    }
                    live.error?.let { editor.reportError(it) }
                }
            }
        }
    }

    /** Keeps private-view setup and projection together without changing the native live document. */
    private class PrivateCanvasView(
        private val owner: HuddleCanvasRuntime,
    ) {
        fun open(
            document: CanvasDocument,
            saved: CanvasSavedWork?,
        ) {
            with(owner) {
                previews.clear()
                presence.clear()
                inputGate.recovery(false)
                projection.invalidateFileActions()
                val authority =
                    CanvasHost(
                        projection.actorId(),
                        document,
                        validateDocument = {
                            CanvasDocumentCodec.encode(it)
                        },
                    )
                val replay =
                    saved?.replayJson?.takeIf { it.isNotBlank() }?.let(CanvasReplayCodec::decode)
                        ?: CanvasReplay(document)
                privateMode = true
                selectedWork = saved
                privateHost = authority
                privateAssets = emptyMap()
                checkpoints.restoreReplay(document.id, replay)
                projection.trimReplayMemory()
                privateView.refresh()
            }
        }

        fun refresh() {
            with(owner) {
                val host = privateHost ?: return
                val profile = nearby?.peopleState?.value?.profile
                projection.publishShared(
                    CanvasWorkspaceSharedState(
                        document = host.document,
                        userId = projection.actorId(),
                        people =
                            listOf(
                                CanvasPersonUiState(
                                    projection.actorId(),
                                    profile?.displayName ?: "You",
                                    profile?.orbColor ?: com.kotlinfoundation.koko.domain.model.OrbColor.EMERALD,
                                    profile?.photoBytes.orEmpty(),
                                ),
                            ),
                        assets = privateAssets,
                        canUndo = host.canUndo(projection.actorId()),
                        canRedo = host.canRedo(projection.actorId()),
                        readOnly = selectedWork?.kind == CanvasSavedWorkKind.HUDDLE,
                        isConnected = true,
                        isHost = true,
                        leases = host.leases(projection.now()).associate { it.elementId to it.actorId },
                        replay = checkpoints.replay(host.document.id),
                    ),
                )
            }
        }
    }

    fun onUiEvent(event: CanvasWorkspaceUiEvent) {
        when (event) {
            CanvasWorkspaceUiEvent.SendMessage -> {
                sendMessage()
            }

            is CanvasWorkspaceUiEvent.CancelFileAction -> {
                fileActions.cancel(event.id)
            }

            is CanvasWorkspaceUiEvent.RetryFileAction -> {
                if (!fileActionQueued) fileActions.retry(event.id)
            }

            is CanvasWorkspaceUiEvent.DismissFileAction -> {
                fileActions.dismiss(event.id)
            }

            else -> {
                editor.onUiEvent(event)
                fileActions.contextChanged()
            }
        }
    }

    private fun sendMessage() {
        val repository = nearby ?: return
        val activityId = editor.uiState.value.shared.messageActivityId ?: return
        val pending = editor.beginMessage()
        if (pending != null) {
            scope.launch {
                val result = repository.sendTextMessage(activityId, pending.text)
                editor.finishMessage(pending, delivered = result.isSuccess)
            }
        }
    }

    /** Installs local branch effects after lifecycle navigation is available; legacy sessions stay unchanged. */
    fun enableOfflineCopies(
        branches: CanvasBranchRepository,
        lineage: CanvasHuddleLineageRepository? = null,
        onModeChanged: (privateMode: Boolean) -> Unit,
    ) {
        val native = nearby ?: return
        val saved = storage ?: return
        check(offline == null) { "Offline copies are already configured." }
        offline =
            CanvasBranchesRuntime(
                scope,
                editor,
                native,
                CanvasBranchServices(branches, saved, assets, lineage = lineage),
                CanvasBranchNavigation(
                    isPrivate = { privateMode },
                    flush = { flush().getOrThrow() },
                    openWork = { work ->
                        privateView.open(CanvasDocumentCodec.decode(work.documentJson), work)
                        onModeChanged(true)
                    },
                    openLive = {
                        openLive()
                        onModeChanged(false)
                    },
                    pause = inputGate::offline,
                    prepareCopy = actions::prepareOfflineCopy,
                ),
            )
        val recoveryDrafts = CanvasRecoveryDrafts(branches, saved)
        native.setBeforeRecoveryReplacement {
            if (!privateMode) {
                val activity = native.peopleState.value.activity
                if (activity?.phase == NearbyActivityPhase.CANVAS && editor.uiState.value.shared.document.id == activity.id) {
                    inputGate.recovery(true)
                    val captured = editor.uiState.value
                    recoveryDrafts.preserve(captured, activity.id, activity.hostProfileId, session.state.value.participants)
                }
            }
        }
    }

    /** Browsing keeps live edits in the same runtime and admission, even while radio delivery catches up. */
    suspend fun prepareToBrowse(): Result<Unit> {
        onUiEvent(CanvasWorkspaceUiEvent.PointerUp)
        projection.invalidateFileActions()
        if (privateMode || nearby == null) return flush()
        val checkpoint = actions.checkpointLive()
        return if (checkpoint.isFailure) checkpoint else checkpoints.flush()
    }

    /** Switching views never replaces the native host's live document. */
    fun openLive() {
        projection.invalidateFileActions()
        previews.clear()
        presence.clear()
        privateMode = false
        privateHost = null
        projection.trimReplayMemory()
        selectedWork = null
        privateAssets = emptyMap()
        nearby?.let {
            projection.publishShared(
                it.canvasState.value
                    .asWorkspace(session.state.value, it.peopleState.value)
                    .copy(replay = checkpoints.replay(it.canvasState.value.document.id)),
            )
        }
    }

    suspend fun newPrivate() {
        flush().getOrThrow()
        privateView.open(CanvasDocument(id = uuid4().toString()), null)
        projection.checkpoint(privateHost!!.document, CanvasSavedWorkKind.DRAFT)
        privateView.refresh()
    }

    /** Restarts an accepted board as a fresh native session; its original archive remains read-only. */
    suspend fun startGroup(
        activityId: String,
        profileIds: Set<String>,
        savedId: String?,
    ) {
        flush().getOrThrow()
        val native = requireNotNull(nearby) { "Nearby sharing is unavailable on this platform." }
        val self = requireNotNull(native.peopleState.value.profile) { "Save your profile before inviting people." }
        val document =
            savedId?.let { id ->
                val saved =
                    projection.requireStorage().get(id).getOrThrow()
                        ?: error("This saved huddle is no longer available.")
                require(saved.kind == CanvasSavedWorkKind.HUDDLE) { "Choose an accepted huddle to restart." }
                require(
                    saved.participants
                        .map { it.id }
                        .toSet()
                        .containsAll(profileIds + self.id),
                ) {
                    "This saved huddle must include everyone you invited."
                }
                CanvasDocumentCodec.decode(saved.documentJson)
            }
        native.openHostedCanvas(activityId, profileIds, document).getOrThrow()
        openLive()
    }

    suspend fun openSaved(id: String): CanvasSavedWork {
        flush().getOrThrow()
        var saved =
            projection.requireStorage().get(id).getOrThrow()
                ?: error("This saved canvas is no longer available.")
        if (saved.kind == CanvasSavedWorkKind.DRAFT && nearby
                ?.canvasState
                ?.value
                ?.document
                ?.id == id && session.state.value.status != RoomConnectionStatus.IDLE
        ) {
            saved = projection.requireStorage().fork(id).getOrThrow()
        }
        privateView.open(CanvasDocumentCodec.decode(saved.documentJson), saved)
        return saved
    }

    suspend fun duplicateSaved(): CanvasSavedWork {
        val saved = requireNotNull(selectedWork) { "Open a saved canvas before making a copy." }
        flush().getOrThrow()
        val copy = projection.requireStorage().fork(saved.id).getOrThrow()
        privateView.open(CanvasDocumentCodec.decode(copy.documentJson), copy)
        return copy
    }

    suspend fun flush(drainEffects: Boolean = true): Result<Unit> {
        if (drainEffects && !closed) actions.drainQueuedEffects()
        if (!privateMode) nearby?.flushCanvasCommits()?.let { if (it.isFailure) return it }
        val capture = if (privateMode) actions.checkpointPrivate() else actions.checkpointLive()
        return if (capture.isFailure) capture else checkpoints.flush()
    }

    /** The final write uses a short-lived scope because ViewModel's own scope is already cancelled. */
    fun close() {
        if (closed) return
        val privateCapture = actions.checkpointPrivate()
        nearby?.let { repository ->
            val live = repository.canvasState.value
            val room = session.state.value
            val canvasOpen =
                repository.peopleState.value.activity
                    ?.phase == NearbyActivityPhase.CANVAS
            val readyLiveCanvas = room.status == RoomConnectionStatus.CONNECTED && live.ready && live.document.id != "canvas"
            if (canvasOpen && readyLiveCanvas) {
                if (room.participants.size > 1 || !room.isHost) accepted += live.document.id
                projection.checkpoint(
                    live.document,
                    if (live.document.id in accepted) CanvasSavedWorkKind.HUDDLE else CanvasSavedWorkKind.DRAFT,
                )
            }
        }
        closed = true
        offline?.close()
        fileActions.close()
        effects.close()
        previews.close()
        presence.close()
        checkpoints.close()
        val finalScope = CoroutineScope(scope.coroutineContext.minusKey(Job) + SupervisorJob())
        finalScope.launch {
            try {
                withContext(NonCancellable) { actions.flushClosed(privateCapture) }
            } finally {
                finalScope.cancel()
            }
        }
    }

    private data class PhotoViewKey(
        val documentId: String,
        val revision: Long,
        val generation: Long,
        val replayIndex: Int?,
        val gameId: String?,
        val viewport: CanvasViewport,
        val local: Boolean,
    )

    private sealed interface QueuedEffect {
        data class Work(
            val effect: CanvasWorkspaceEffect,
            val documentId: String,
            val fileContext: CanvasFileContext?,
        ) : QueuedEffect

        data class Barrier(
            val complete: CompletableDeferred<Unit>,
        ) : QueuedEffect
    }
}

private const val VISIBLE_PHOTO_COALESCE_MILLIS = 80L
