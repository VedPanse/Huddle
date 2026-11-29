package com.kotlinfoundation.koko.presentation.canvas

import com.benasher44.uuid.uuid4
import com.kotlinfoundation.koko.data.repository.CanvasAssetRepository
import com.kotlinfoundation.koko.data.repository.CanvasStorageRepository
import com.kotlinfoundation.koko.data.repository.DrawingSession
import com.kotlinfoundation.koko.data.repository.NearbyRoomRepository
import com.kotlinfoundation.koko.data.source.local.canvas.CanvasDocumentCodec
import com.kotlinfoundation.koko.data.source.local.canvas.CanvasReplayCodec
import com.kotlinfoundation.koko.domain.canvas.CanvasHost
import com.kotlinfoundation.koko.domain.model.CanvasAssetKind
import com.kotlinfoundation.koko.domain.model.CanvasSavedWork
import com.kotlinfoundation.koko.domain.model.CanvasSavedWorkKind
import com.kotlinfoundation.koko.domain.model.canvas.CanvasCommand
import com.kotlinfoundation.koko.domain.model.canvas.CanvasDocument
import com.kotlinfoundation.koko.domain.model.canvas.CanvasOperation
import com.kotlinfoundation.koko.domain.model.canvas.CanvasReplay
import com.kotlinfoundation.koko.domain.model.drawing.Participant
import com.kotlinfoundation.koko.domain.model.drawing.RoomConnectionStatus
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
) {
    val editor = CanvasEditorController(::effect)
    val uiState = editor.uiState
    private val effects = Channel<QueuedEffect>(128)
    private val previews = Channel<CanvasWorkspaceEffect.InkPreview>(Channel.CONFLATED)
    private val presence = Channel<CanvasWorkspaceEffect.PresenceChanged>(Channel.CONFLATED)
    private val checkpoints = CanvasCheckpointJournal(scope, storage, ::report)
    private val accepted = mutableSetOf<String>()
    private var privateHost: CanvasHost? = null
    private var selectedWork: CanvasSavedWork? = null
    private var privateAssets = emptyMap<String, ByteArray>()
    private var privateMode = false
    private var closed = false
    private var fileViewEpoch = 0L
    private var fileActionQueued = false
    private val fileOperations =
        CanvasFileOperations(
            assets = assets,
            nearby = nearby,
            currentState = { editor.uiState.value },
            isPrivate = { privateMode },
            actorId = ::actorId,
            cachePrivatePhoto = { asset ->
                privateAssets =
                    boundedCanvasPhotoCache(
                        listOf(asset.id) + privateAssets.keys,
                        privateAssets + (asset.id to asset.bytes.toByteArray()),
                    )
            },
            commit = ::commit,
        )
    private val fileActions =
        CanvasFileActions(scope, ::fileContext, editor::reportFileAction) { effect ->
            fileOperations.execute(effect, this)
        }

    init {
        scope.launch {
            editor.uiState
                .map { fileContext() }
                .distinctUntilChanged()
                .collect { fileActions.contextChanged() }
        }
        scope.launch {
            editor.uiState.map { photoViewKey() }.distinctUntilChanged().collectLatest { key ->
                delay(80)
                safely { refreshVisiblePhotos(key) }
            }
        }
        scope.launch {
            for (queued in effects) {
                if (queued is QueuedEffect.Barrier) {
                    queued.complete.complete(Unit)
                    continue
                }
                queued as QueuedEffect.Work
                val effect = queued.effect
                if (effect.isFileAction()) fileActionQueued = false
                if (queued.documentId != editor.uiState.value.document.id) continue
                if (effect.isFileAction()) {
                    fileActions.start(effect, requireNotNull(queued.fileContext))
                } else {
                    safely { consume(effect) }
                }
            }
        }
        scope.launch {
            for (preview in previews) if (!privateMode) safely { nearby?.previewCanvas(preview.element, preview.gameId)?.getOrThrow() }
        }
        scope.launch {
            for (update in presence) if (!privateMode) safely { nearby?.presenceCanvas(update.cursor, update.viewport)?.getOrThrow() }
        }
        nearby?.let { repository ->
            scope.launch {
                combine(
                    repository.canvasState,
                    session.state,
                    repository.peopleState,
                ) { live, room, people -> Triple(live, room, people) }.collect { (live, room, people) ->
                    if (room.status == RoomConnectionStatus.CONNECTED && live.ready && live.document.id != "canvas") {
                        if (room.participants.size > 1 || !room.isHost) accepted += live.document.id
                        checkpoint(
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
                    if (!privateMode) publishShared(live.asWorkspace(room, people).copy(replay = checkpoints.replay(live.document.id)))
                    live.error?.let { editor.reportError(it) }
                }
            }
        }
    }

    fun onUiEvent(event: CanvasWorkspaceUiEvent) {
        when (event) {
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

    /** Switching views never replaces the native host's live document. */
    fun openLive() {
        invalidateFileActions()
        privateMode = false
        privateHost = null
        trimReplayMemory()
        selectedWork = null
        privateAssets = emptyMap()
        nearby?.let {
            publishShared(
                it.canvasState.value
                    .asWorkspace(session.state.value, it.peopleState.value)
                    .copy(replay = checkpoints.replay(it.canvasState.value.document.id)),
            )
        }
    }

    suspend fun newPrivate() {
        flush().getOrThrow()
        openPrivate(CanvasDocument(id = uuid4().toString()), null)
        checkpoint(privateHost!!.document, CanvasSavedWorkKind.DRAFT)
        refreshPrivate()
    }

    suspend fun openSaved(id: String): CanvasSavedWork {
        flush().getOrThrow()
        var saved = requireStorage().get(id).getOrThrow() ?: error("This saved canvas is no longer available.")
        if (saved.kind == CanvasSavedWorkKind.DRAFT && nearby
                ?.canvasState
                ?.value
                ?.document
                ?.id == id && session.state.value.status != RoomConnectionStatus.IDLE
        ) {
            saved = requireStorage().fork(id).getOrThrow()
        }
        openPrivate(CanvasDocumentCodec.decode(saved.documentJson), saved)
        return saved
    }

    suspend fun duplicateSaved(): CanvasSavedWork {
        val saved = requireNotNull(selectedWork) { "Open a saved canvas before making a copy." }
        flush().getOrThrow()
        val copy = requireStorage().fork(saved.id).getOrThrow()
        openPrivate(CanvasDocumentCodec.decode(copy.documentJson), copy)
        return copy
    }

    suspend fun flush(drainEffects: Boolean = true): Result<Unit> {
        if (drainEffects && !closed) {
            val complete = CompletableDeferred<Unit>()
            effects.send(QueuedEffect.Barrier(complete))
            complete.await()
        }
        return checkpoints.flush()
    }

    /** The final write uses a short-lived scope because ViewModel's own scope is already cancelled. */
    fun close() {
        if (closed) return
        nearby?.let { repository ->
            val live = repository.canvasState.value
            val room = session.state.value
            if (room.status == RoomConnectionStatus.CONNECTED && live.ready && live.document.id != "canvas") {
                if (room.participants.size > 1 || !room.isHost) accepted += live.document.id
                checkpoint(live.document, if (live.document.id in accepted) CanvasSavedWorkKind.HUDDLE else CanvasSavedWorkKind.DRAFT)
            }
        }
        closed = true
        fileActions.close()
        effects.close()
        previews.close()
        presence.close()
        checkpoints.close()
        val finalScope = CoroutineScope(scope.coroutineContext.minusKey(Job) + SupervisorJob())
        finalScope.launch {
            try {
                withContext(NonCancellable) { checkpoints.flush().onFailure(onError) }
            } finally {
                finalScope.cancel()
            }
        }
    }

    private fun effect(effect: CanvasWorkspaceEffect) {
        if (closed) return
        if (effect.isFileAction()) {
            if (fileActionQueued || fileActions.isBusy) return
            fileActionQueued = true
        }
        when (effect) {
            is CanvasWorkspaceEffect.InkPreview -> {
                previews.trySend(effect)
            }

            is CanvasWorkspaceEffect.PresenceChanged -> {
                presence.trySend(effect)
            }

            else -> {
                if (effects
                        .trySend(
                            QueuedEffect.Work(
                                effect,
                                editor.uiState.value.document.id,
                                if (effect.isFileAction()) fileContext() else null,
                            ),
                        ).isFailure
                ) {
                    if (effect.isFileAction()) fileActionQueued = false
                    report(IllegalStateException("The canvas is catching up. Wait before making another change."))
                }
            }
        }
    }

    private suspend fun consume(effect: CanvasWorkspaceEffect) {
        when (effect) {
            is CanvasWorkspaceEffect.Commit -> {
                commit(effect.command)
            }

            is CanvasWorkspaceEffect.ImportPhoto,
            is CanvasWorkspaceEffect.ImportFile,
            is CanvasWorkspaceEffect.DownloadAsset,
            is CanvasWorkspaceEffect.Export,
            -> {
                error("File actions must use their owned worker.")
            }

            is CanvasWorkspaceEffect.SavePrivateDraft -> {
                requireStorage()
                val document =
                    if (privateMode &&
                        selectedWork?.kind != CanvasSavedWorkKind.HUDDLE
                    ) {
                        effect.document
                    } else {
                        effect.document.copy(id = uuid4().toString())
                    }
                checkpoint(document, CanvasSavedWorkKind.DRAFT)
                flush(drainEffects = false).getOrThrow()
            }

            CanvasWorkspaceEffect.OpenHistory -> {
                invalidateFileActions()
                flush(drainEffects = false).getOrThrow()
                onHistory()
            }

            CanvasWorkspaceEffect.Leave -> {
                invalidateFileActions()
                flush(drainEffects = false).getOrThrow()
                onLeave()
            }

            is CanvasWorkspaceEffect.Game -> {
                game(effect.action)
            }

            is CanvasWorkspaceEffect.InkPreview, is CanvasWorkspaceEffect.PresenceChanged -> {}
        }
    }

    private suspend fun commit(command: CanvasCommand) {
        val authority = privateHost
        if (privateMode) {
            require(selectedWork?.kind != CanvasSavedWorkKind.HUDDLE) { "Make a copy to edit this saved huddle." }
            val host = requireNotNull(authority)
            host.apply(CanvasOperation(uuid4().toString(), host.document.generation, command), actorId(), now())
            checkpoint(host.document, CanvasSavedWorkKind.DRAFT)
            refreshPrivate()
        } else {
            requireNotNull(nearby) { "Nearby canvas editing is unavailable." }.submitCanvas(command).getOrThrow()
        }
    }

    private suspend fun openPrivate(
        document: CanvasDocument,
        saved: CanvasSavedWork?,
    ) {
        invalidateFileActions()
        val authority =
            CanvasHost(actorId(), document, validateDocument = {
                CanvasDocumentCodec.encode(it)
            })
        val replay = saved?.replayJson?.takeIf { it.isNotBlank() }?.let(CanvasReplayCodec::decode) ?: CanvasReplay(document)
        privateMode = true
        selectedWork = saved
        privateHost = authority
        privateAssets = emptyMap()
        checkpoints.restoreReplay(document.id, replay)
        trimReplayMemory()
        refreshPrivate()
    }

    private fun refreshPrivate() {
        val host = privateHost ?: return
        val profile = nearby?.peopleState?.value?.profile
        publishShared(
            CanvasWorkspaceSharedState(
                document = host.document,
                userId = actorId(),
                people =
                    listOf(
                        CanvasPersonUiState(
                            actorId(),
                            profile?.displayName ?: "You",
                            profile?.orbColor ?: com.kotlinfoundation.koko.domain.model.OrbColor.EMERALD,
                            profile?.photoBytes.orEmpty(),
                        ),
                    ),
                assets = privateAssets,
                canUndo = host.canUndo(actorId()),
                canRedo = host.canRedo(actorId()),
                readOnly = selectedWork?.kind == CanvasSavedWorkKind.HUDDLE,
                isConnected = true,
                isHost = true,
                leases = host.leases(now()).associate { it.elementId to it.actorId },
                replay = checkpoints.replay(host.document.id),
            ),
        )
    }

    private suspend fun game(action: CanvasGameAction) {
        require(!privateMode) { "Create a huddle with other people before playing a game." }
        val repository = requireNotNull(nearby)
        when (action) {
            is CanvasGameAction.Create -> {
                repository.canvasGame("create", "", "${action.center.x},${action.center.y}").getOrThrow()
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
                val document = repository.canvasState.value.gameDocuments[action.activityId] ?: CanvasDocument(id = action.activityId)
                repository
                    .canvasGame(
                        "draw",
                        action.activityId,
                        CanvasDocumentCodec.encodeOperation(CanvasOperation(uuid4().toString(), document.generation, action.command)),
                    ).getOrThrow()
            }
        }
    }

    private fun checkpoint(
        document: CanvasDocument,
        kind: CanvasSavedWorkKind,
    ) {
        if (storage == null) return
        checkpoints.record(document, kind) {
            val saved = selectedWork?.takeIf { it.id == document.id }
            val time = now()
            val owner = saved?.ownerId ?: actorId()
            val participants =
                if (kind == CanvasSavedWorkKind.HUDDLE) {
                    session.state.value.participants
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
            CanvasCheckpointJournal.Metadata(saved, owner, participants, time, visibleDocumentIds())
        }
    }

    private fun visibleDocumentIds(): Set<String> =
        setOfNotNull(
            privateHost?.document?.id,
            nearby
                ?.canvasState
                ?.value
                ?.document
                ?.id,
        )

    private fun trimReplayMemory() = checkpoints.retainReplays(visibleDocumentIds())

    private suspend fun safely(action: suspend () -> Unit) {
        try {
            action()
        } catch (error: Exception) {
            if (error is CancellationException) throw error
            report(error)
        }
    }

    private fun report(error: Throwable) {
        editor.reportError(error.message ?: "This canvas action could not finish.")
        onError(error)
    }

    private fun photoViewKey(): PhotoViewKey {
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

    private suspend fun refreshVisiblePhotos(key: PhotoViewKey) {
        if (closed || assets == null) return
        val state = editor.uiState.value
        val ids = visibleCanvasPhotoIds(state.document, state.viewport.bounds)
        val available = state.shared.assets.toMutableMap()
        for (id in ids.filterNot { it in available }) {
            val asset = assets.get(id).getOrThrow() ?: continue
            if (asset.kind == CanvasAssetKind.PHOTO) available[id] = asset.bytes.toByteArray()
        }
        if (closed || key != photoViewKey()) return
        privateAssets = boundedCanvasPhotoCache(ids, available)
        if (state.shared.assets.keys != privateAssets.keys || state.shared.assets.any { (id, bytes) -> privateAssets[id] !== bytes }) {
            editor.updateShared(
                editor.uiState.value.shared
                    .copy(assets = privateAssets),
            )
        }
    }

    private fun publishShared(shared: CanvasWorkspaceSharedState) {
        val state = editor.uiState.value
        val visible =
            if (state.replayIndex != null && state.shared.document.id == shared.document.id) {
                shared.replay?.let { it.frame(state.replayIndex.coerceIn(0, it.frameCount - 1)) } ?: shared.document
            } else {
                shared.document
            }
        val ids = visibleCanvasPhotoIds(visible, state.viewport.bounds)
        val cached = boundedCanvasPhotoCache(ids, shared.assets + privateAssets)
        editor.updateShared(shared.copy(assets = cached))
    }

    private fun actorId(): String =
        nearby
            ?.peopleState
            ?.value
            ?.profile
            ?.id ?: session.state.value.participantId
            .ifBlank { "local" }

    private fun requireStorage(): CanvasStorageRepository = requireNotNull(storage) { "Canvas storage is unavailable." }

    private fun now(): Long = Clock.System.now().toEpochMilliseconds()

    private fun fileContext(): CanvasFileContext {
        val state = editor.uiState.value
        return CanvasFileContext(
            documentId = state.document.id,
            generation = state.document.generation,
            actorId = actorId(),
            viewEpoch = fileViewEpoch,
            privateMode = privateMode,
            gameId = state.activeGameId,
            replayIndex = state.replayIndex,
            connectionStatus = if (privateMode) null else session.state.value.status,
        )
    }

    private fun invalidateFileActions() {
        fileViewEpoch++
        fileActions.contextChanged()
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
