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
import com.kotlinfoundation.koko.domain.model.canvas.CanvasBounds
import com.kotlinfoundation.koko.domain.model.canvas.CanvasCommand
import com.kotlinfoundation.koko.domain.model.canvas.CanvasContent
import com.kotlinfoundation.koko.domain.model.canvas.CanvasDocument
import com.kotlinfoundation.koko.domain.model.canvas.CanvasElement
import com.kotlinfoundation.koko.domain.model.canvas.CanvasOperation
import com.kotlinfoundation.koko.domain.model.canvas.CanvasPoint
import com.kotlinfoundation.koko.domain.model.canvas.CanvasReplay
import com.kotlinfoundation.koko.domain.model.canvas.CanvasTransform
import com.kotlinfoundation.koko.domain.model.drawing.Participant
import com.kotlinfoundation.koko.domain.model.drawing.RoomConnectionStatus
import com.kotlinfoundation.koko.presentation.components.canvas.CanvasEditorController
import com.kotlinfoundation.koko.presentation.screens.canvasworkspace.CanvasExportScope
import com.kotlinfoundation.koko.presentation.screens.canvasworkspace.CanvasGameAction
import com.kotlinfoundation.koko.presentation.screens.canvasworkspace.CanvasPersonUiState
import com.kotlinfoundation.koko.presentation.screens.canvasworkspace.CanvasViewport
import com.kotlinfoundation.koko.presentation.screens.canvasworkspace.CanvasWorkspaceEffect
import com.kotlinfoundation.koko.presentation.screens.canvasworkspace.CanvasWorkspaceSharedState
import com.kotlinfoundation.koko.presentation.screens.canvasworkspace.CanvasWorkspaceUiEvent
import io.github.vinceglb.filekit.FileKit
import io.github.vinceglb.filekit.dialogs.FileKitType
import io.github.vinceglb.filekit.dialogs.openFilePicker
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
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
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
    private val checkpoints = linkedMapOf<String, CanvasSavedWork>()
    private val checkpointMutex = Mutex()
    private val startedAt = mutableMapOf<String, Long>()
    private val accepted = mutableSetOf<String>()
    private val signatures = mutableMapOf<String, CheckpointSignature>()
    private val knownParticipants = mutableMapOf<String, List<Participant>>()
    private val replays = mutableMapOf<String, CanvasReplay>()
    private var checkpointJob: Job? = null
    private var fileJob: Job? = null
    private var privateHost: CanvasHost? = null
    private var selectedWork: CanvasSavedWork? = null
    private var privateAssets = emptyMap<String, ByteArray>()
    private var privateMode = false
    private var closed = false

    init {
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
                if (queued.documentId != editor.uiState.value.document.id) continue
                if (effect is CanvasWorkspaceEffect.ImportPhoto || effect is CanvasWorkspaceEffect.ImportFile || effect is CanvasWorkspaceEffect.DownloadAsset || effect is CanvasWorkspaceEffect.Export) {
                    if (fileJob?.isActive == true) {
                        report(IllegalStateException("Finish the current file action before starting another."))
                    } else {
                        fileJob = scope.launch { safely { consume(effect) } }
                    }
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
                combine(repository.canvasState, session.state, repository.peopleState) { live, room, people -> Triple(live, room, people) }.collect { (live, room, people) ->
                    if (room.status == RoomConnectionStatus.CONNECTED && live.ready && live.document.id != "canvas") {
                        if (room.participants.size > 1 || !room.isHost) accepted += live.document.id
                        checkpoint(live.document, if (live.document.id in accepted) CanvasSavedWorkKind.HUDDLE else CanvasSavedWorkKind.DRAFT)
                    }
                    if (!privateMode) publishShared(live.asWorkspace(room, people).copy(replay = replays[live.document.id]))
                    live.error?.let { editor.reportError(it) }
                }
            }
        }
    }

    fun onUiEvent(event: CanvasWorkspaceUiEvent) = editor.onUiEvent(event)

    /** Switching views never replaces the native host's live document. */
    fun openLive() {
        fileJob?.cancel()
        privateMode = false
        privateHost = null
        trimReplayMemory()
        selectedWork = null
        privateAssets = emptyMap()
        nearby?.let { publishShared(it.canvasState.value.asWorkspace(session.state.value, it.peopleState.value).copy(replay = replays[it.canvasState.value.document.id])) }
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
        if (saved.kind == CanvasSavedWorkKind.DRAFT && nearby?.canvasState?.value?.document?.id == id && session.state.value.status != RoomConnectionStatus.IDLE) {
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
        checkpointJob?.cancel()
        checkpointJob = null
        return flushPending()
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
        effects.close()
        previews.close()
        presence.close()
        checkpointJob?.cancel()
        val finalScope = CoroutineScope(scope.coroutineContext.minusKey(Job) + SupervisorJob())
        finalScope.launch {
            try {
                withContext(NonCancellable) { flushPending().onFailure(onError) }
            } finally {
                finalScope.cancel()
            }
        }
    }

    private fun effect(effect: CanvasWorkspaceEffect) {
        if (closed) return
        when (effect) {
            is CanvasWorkspaceEffect.InkPreview -> previews.trySend(effect)
            is CanvasWorkspaceEffect.PresenceChanged -> presence.trySend(effect)
            else -> if (effects.trySend(QueuedEffect.Work(effect, editor.uiState.value.document.id)).isFailure) report(IllegalStateException("The canvas is catching up. Wait before making another change."))
        }
    }

    private suspend fun consume(effect: CanvasWorkspaceEffect) {
        when (effect) {
            is CanvasWorkspaceEffect.Commit -> commit(effect.command)

            is CanvasWorkspaceEffect.ImportPhoto -> importAsset(effect.center, photo = true)

            is CanvasWorkspaceEffect.ImportFile -> importAsset(effect.center, photo = false)

            is CanvasWorkspaceEffect.DownloadAsset -> download(effect.assetId)

            is CanvasWorkspaceEffect.Export -> export(effect)

            is CanvasWorkspaceEffect.SavePrivateDraft -> {
                requireStorage()
                val document = if (privateMode && selectedWork?.kind != CanvasSavedWorkKind.HUDDLE) effect.document else effect.document.copy(id = uuid4().toString())
                checkpoint(document, CanvasSavedWorkKind.DRAFT)
                flush(drainEffects = false).getOrThrow()
            }

            CanvasWorkspaceEffect.OpenHistory -> {
                flush(drainEffects = false).getOrThrow()
                onHistory()
            }

            CanvasWorkspaceEffect.Leave -> {
                fileJob?.cancel()
                flush(drainEffects = false).getOrThrow()
                onLeave()
            }

            is CanvasWorkspaceEffect.Game -> game(effect.action)

            is CanvasWorkspaceEffect.InkPreview, is CanvasWorkspaceEffect.PresenceChanged -> Unit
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

    private suspend fun openPrivate(document: CanvasDocument, saved: CanvasSavedWork?) {
        fileJob?.cancel()
        val authority = CanvasHost(actorId(), document, validateDocument = {
            CanvasDocumentCodec.encode(it)
        })
        val replay = saved?.replayJson?.takeIf { it.isNotBlank() }?.let(CanvasReplayCodec::decode) ?: CanvasReplay(document)
        privateMode = true
        selectedWork = saved
        privateHost = authority
        privateAssets = emptyMap()
        replays[document.id] = replay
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
                people = listOf(CanvasPersonUiState(actorId(), profile?.displayName ?: "You", profile?.orbColor ?: com.kotlinfoundation.koko.domain.model.OrbColor.EMERALD, profile?.photoBytes.orEmpty())),
                assets = privateAssets,
                canUndo = host.canUndo(actorId()),
                canRedo = host.canRedo(actorId()),
                readOnly = selectedWork?.kind == CanvasSavedWorkKind.HUDDLE,
                isHost = true,
                leases = host.leases(now()).associate { it.elementId to it.actorId },
                replay = replays[host.document.id],
            ),
        )
    }

    private suspend fun importAsset(center: CanvasPoint, photo: Boolean) {
        require(editor.uiState.value.canEdit) { "Make an editable copy before importing files." }
        require(editor.uiState.value.activeGameId == null) { "Use the drawing tools inside a game." }
        val targetId = editor.uiState.value.document.id
        val file = FileKit.openFilePicker(type = if (photo) FileKitType.Image else FileKitType.File()) ?: return
        val asset = if (photo) requireAssets().importPhoto(file).getOrThrow() else requireAssets().importFile(file).getOrThrow()
        require(editor.uiState.value.document.id == targetId && editor.uiState.value.canEdit) { "The canvas changed while picking the file. Add it again to the current canvas." }
        if (privateMode) {
            if (photo) privateAssets = boundedCanvasPhotoCache(listOf(asset.id) + privateAssets.keys, privateAssets + (asset.id to asset.bytes.toByteArray()))
        } else {
            requireNotNull(nearby).registerCanvasAsset(asset).getOrThrow()
        }
        val photoScale = if (photo) 360.0 / maxOf(asset.width, asset.height) else 1.0
        val width = if (photo) asset.width * photoScale else 300.0
        val height = if (photo) asset.height * photoScale else 130.0
        val content = if (photo) CanvasContent.Photo(asset.id) else CanvasContent.FileCard(asset.id, asset.name, asset.mimeType, asset.bytes.size.toLong())
        commit(CanvasCommand.Add(CanvasElement(uuid4().toString(), actorId(), CanvasBounds(center.x - width / 2, center.y - height / 2, width, height), content, zIndex = editor.uiState.value.elements.maxOfOrNull { it.zIndex }?.plus(1) ?: 0)))
    }

    private suspend fun export(effect: CanvasWorkspaceEffect.Export) {
        val state = editor.uiState.value
        val visible = effect.document ?: state.document
        val elements = effect.document?.elements ?: state.elements
        val selected = when (effect.scope) {
            CanvasExportScope.SELECTION -> elements.filter { it.id in effect.selection }

            CanvasExportScope.ALL -> elements

            CanvasExportScope.VIEWPORT -> elements.filter { element ->
                val area = extent(listOf(element))
                area.x <= effect.viewport.x + effect.viewport.width && area.x + area.width >= effect.viewport.x &&
                    area.y <= effect.viewport.y + effect.viewport.height && area.y + area.height >= effect.viewport.y
            }
        }
        require(selected.isNotEmpty()) { "Add something to the canvas before exporting." }
        val document = visible.copy(elements = selected)
        val bounds = if (effect.scope == CanvasExportScope.VIEWPORT) effect.viewport else extent(selected)
        val renderer = requireNotNull(effect.renderer) { "Wait for the canvas to finish loading before exporting." }
        val photoAssets = resolveCanvasExportAssets(
            document,
            load = { requireAssets().get(it).getOrThrow() },
            request = { id ->
                require(!privateMode) { "An exported photo is not available on this device." }
                requireNotNull(nearby).requestCanvasAsset(id).getOrThrow()
            },
        )
        requireAssets().exportPng("Huddle.png") {
            renderer(document, photoAssets, bounds, 4096)
        }.getOrThrow()
    }

    private suspend fun download(id: String) {
        val repository = requireAssets()
        if (repository.get(id).getOrThrow() == null) {
            require(!privateMode) { "This file is not available on this device." }
            requireNotNull(nearby).requestCanvasAsset(id).getOrThrow()
            val arrived = withTimeoutOrNull(30_000) {
                while (repository.get(id).getOrThrow() == null) delay(100)
                true
            } ?: false
            check(arrived) { "This file has not finished arriving. Keep the host nearby and try Download again." }
        }
        repository.download(id).getOrThrow()
    }

    private suspend fun game(action: CanvasGameAction) {
        require(!privateMode) { "Create a huddle with other people before playing a game." }
        val repository = requireNotNull(nearby)
        when (action) {
            is CanvasGameAction.Create -> repository.canvasGame("create", "", "${action.center.x},${action.center.y}").getOrThrow()

            is CanvasGameAction.Join -> repository.canvasGame("join", action.activityId).getOrThrow()

            is CanvasGameAction.Start -> repository.canvasGame("start", action.activityId).getOrThrow()

            is CanvasGameAction.Guess -> repository.canvasGame("guess", action.activityId, action.text).getOrThrow()

            is CanvasGameAction.Advance -> repository.canvasGame("advance", action.activityId).getOrThrow()

            is CanvasGameAction.Leave -> repository.canvasGame("leave", action.activityId).getOrThrow()

            is CanvasGameAction.Draw -> {
                val document = repository.canvasState.value.gameDocuments[action.activityId] ?: CanvasDocument(id = action.activityId)
                repository.canvasGame("draw", action.activityId, CanvasDocumentCodec.encodeOperation(CanvasOperation(uuid4().toString(), document.generation, action.command))).getOrThrow()
            }
        }
    }

    private fun checkpoint(document: CanvasDocument, kind: CanvasSavedWorkKind) {
        if (storage == null) return
        try {
            require(document.id in checkpoints || checkpoints.size < 100) { "Saved canvases are waiting for storage. Free some device space before starting another." }
            val saved = selectedWork?.takeIf { it.id == document.id }
            val time = now()
            val owner = saved?.ownerId ?: actorId()
            val participants = if (kind == CanvasSavedWorkKind.HUDDLE) session.state.value.participants else listOf(Participant(owner, nearby?.peopleState?.value?.profile?.displayName?.ifBlank { "You" } ?: "You"))
            val currentPeople = participants.ifEmpty { listOf(Participant(owner, "You")) }
            val people = if (kind == CanvasSavedWorkKind.HUDDLE) {
                val currentIds = currentPeople.map { it.id }.toSet()
                (currentPeople + knownParticipants[document.id].orEmpty().filterNot { it.id in currentIds }).take(48)
            } else {
                currentPeople
            }
            val signature = CheckpointSignature(document.revision, document.generation, kind, people)
            if (signatures[document.id] == signature) return
            val title = saved?.title ?: people.take(2).joinToString(" & ") { it.name }.take(160)
            val replayJson = try {
                val replay = CanvasReplayCodec.appendBounded(replays[document.id], document)
                replays[document.id] = replay
                CanvasReplayCodec.encode(replay)
            } catch (_: IllegalArgumentException) {
                // Optional replay overhead must never prevent the canonical document checkpoint.
                replays.remove(document.id)
                ""
            }
            val work = CanvasSavedWork(document.id, title, kind, owner, people, CanvasDocumentCodec.encode(document), saved?.startedAtEpochMillis ?: startedAt.getOrPut(document.id) { time }, time, document.assetIds.sorted(), replayJson = replayJson)
            val pendingBytes = checkpoints.values.filterNot { it.id == work.id }.sumOf { it.documentJson.encodeToByteArray().size.toLong() + it.replayJson.encodeToByteArray().size }
            require(pendingBytes + work.documentJson.encodeToByteArray().size + work.replayJson.encodeToByteArray().size <= 32L * 1024 * 1024) { "Saved canvases are waiting for storage. Free some device space before continuing." }
            checkpoints[document.id] = work
            signatures[document.id] = signature
            knownParticipants[document.id] = people
            trimReplayMemory()
            scheduleCheckpoint()
        } catch (error: Exception) {
            if (error is CancellationException) throw error
            report(error)
        }
    }

    /** Other journals are already encoded in pending/durable checkpoints and need no memory cache. */
    private fun trimReplayMemory() {
        val visible = setOfNotNull(privateHost?.document?.id, nearby?.canvasState?.value?.document?.id)
        replays.keys.retainAll(visible)
    }

    private fun scheduleCheckpoint() {
        if (checkpointJob?.isActive == true || closed) return
        checkpointJob = scope.launch {
            delay(500)
            val result = flushPending()
            result.onFailure(::report)
            checkpointJob = null
            if (result.isSuccess && checkpoints.isNotEmpty()) scheduleCheckpoint()
        }
    }

    private suspend fun flushPending(): Result<Unit> = checkpointMutex.withLock {
        val repository = storage ?: return@withLock Result.success(Unit)
        for (work in checkpoints.values.toList()) {
            val result = repository.save(work)
            if (result.isFailure) return@withLock result
            if (checkpoints[work.id] === work) checkpoints.remove(work.id)
        }
        Result.success(Unit)
    }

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
        return PhotoViewKey(state.shared.document.id, state.shared.document.revision, state.shared.document.generation, state.replayIndex, state.activeGameId, state.viewport, privateMode)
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
            editor.updateShared(editor.uiState.value.shared.copy(assets = privateAssets))
        }
    }

    private fun publishShared(shared: CanvasWorkspaceSharedState) {
        val state = editor.uiState.value
        val visible = if (state.replayIndex != null && state.shared.document.id == shared.document.id) {
            shared.replay?.let { it.frame(state.replayIndex.coerceIn(0, it.frameCount - 1)) } ?: shared.document
        } else {
            shared.document
        }
        val ids = visibleCanvasPhotoIds(visible, state.viewport.bounds)
        val cached = boundedCanvasPhotoCache(ids, shared.assets + privateAssets)
        editor.updateShared(shared.copy(assets = cached))
    }
    private fun actorId(): String = nearby?.peopleState?.value?.profile?.id ?: session.state.value.participantId.ifBlank { "local" }
    private fun requireStorage(): CanvasStorageRepository = requireNotNull(storage) { "Canvas storage is unavailable." }
    private fun requireAssets(): CanvasAssetRepository = requireNotNull(assets) { "Canvas file storage is unavailable." }
    private fun now(): Long = Clock.System.now().toEpochMilliseconds()
    private fun extent(elements: List<CanvasElement>): CanvasBounds {
        val corners = elements.flatMap { element ->
            val bounds = element.bounds
            val rotation = CanvasTransform(rotationDegrees = element.rotationDegrees, pivot = bounds.center)
            listOf(CanvasPoint(bounds.x, bounds.y), CanvasPoint(bounds.x + bounds.width, bounds.y), CanvasPoint(bounds.x + bounds.width, bounds.y + bounds.height), CanvasPoint(bounds.x, bounds.y + bounds.height)).map(rotation::apply)
        }
        val left = corners.minOf { it.x } - 24
        val top = corners.minOf { it.y } - 24
        val right = corners.maxOf { it.x } + 24
        val bottom = corners.maxOf { it.y } + 24
        return CanvasBounds(left, top, right - left, bottom - top)
    }
    private data class CheckpointSignature(val revision: Long, val generation: Long, val kind: CanvasSavedWorkKind, val participants: List<Participant>)
    private data class PhotoViewKey(val documentId: String, val revision: Long, val generation: Long, val replayIndex: Int?, val gameId: String?, val viewport: CanvasViewport, val local: Boolean)
    private sealed interface QueuedEffect {
        data class Work(val effect: CanvasWorkspaceEffect, val documentId: String) : QueuedEffect
        data class Barrier(val complete: CompletableDeferred<Unit>) : QueuedEffect
    }
}
