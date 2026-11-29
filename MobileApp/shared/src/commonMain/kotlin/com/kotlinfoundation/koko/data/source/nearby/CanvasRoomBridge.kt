package com.kotlinfoundation.koko.data.source.nearby

import com.benasher44.uuid.uuid4
import com.kotlinfoundation.koko.data.repository.CanvasAssetRepository
import com.kotlinfoundation.koko.data.source.local.canvas.CanvasDocumentCodec
import com.kotlinfoundation.koko.domain.canvas.CanvasHost
import com.kotlinfoundation.koko.domain.model.CanvasAsset
import com.kotlinfoundation.koko.domain.model.canvas.CanvasBounds
import com.kotlinfoundation.koko.domain.model.canvas.CanvasCommand
import com.kotlinfoundation.koko.domain.model.canvas.CanvasContent
import com.kotlinfoundation.koko.domain.model.canvas.CanvasDocument
import com.kotlinfoundation.koko.domain.model.canvas.CanvasElement
import com.kotlinfoundation.koko.domain.model.canvas.CanvasLimits
import com.kotlinfoundation.koko.domain.model.canvas.CanvasOperation
import com.kotlinfoundation.koko.domain.model.canvas.CanvasPoint
import com.kotlinfoundation.koko.domain.model.canvas.DrawGuessPhase
import com.kotlinfoundation.koko.domain.model.drawing.Participant
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.decodeFromString
import kotlinx.serialization.encodeToString
import kotlin.time.Clock

/** Admitted-only rich documents. Bulk pages yield between sends so ink/control traffic can run. */
class CanvasRoomBridge(
    private val scope: CoroutineScope,
    private val send: suspend (String, CanvasWireMessage) -> Unit,
    assets: CanvasAssetRepository? = null,
    private val nowMillis: () -> Long = { Clock.System.now().toEpochMilliseconds() },
) {
    private val mutex = Mutex()
    private val mutable = MutableStateFlow(CanvasLiveState())
    val state = mutable.asStateFlow()
    private var activityId = ""
    private var selfId = ""
    private var owner = Participant("local", "You")
    private var hostEndpoint: String? = null
    private var host: CanvasHost? = null
    private var members: Map<String, Participant> = emptyMap()
    private val assembler = CanvasBlobAssembler(nowMillis)
    private val bulk = Channel<CanvasRoomTransfer>(64)
    private val pendingDeltas = mutableListOf<CanvasDeltaResponse>()
    private var queuedBulkBytes = 0L
    private var sessionEpoch = 0L
    private var ticker: Job? = null
    private val transients = CanvasRoomTransients(mutable, ::context, nowMillis, ::validatePreviewActor, ::ensureTicker)
    private val media = CanvasRoomMedia(mutable, ::context, assets, send, ::queue)
    private val games =
        CanvasRoomGames(
            state = mutable,
            context = ::context,
            nowMillis = nowMillis,
            send = send,
            queue = ::queue,
            applyCanvas = ::apply,
            clearPreviews = transients::clearGamePreviews,
            ensureTicker = ::ensureTicker,
        )

    private fun context(): CanvasRoomContext = CanvasRoomContext(activityId, selfId, owner, members, hostEndpoint, host != null)

    init {
        scope.launch {
            for (transfer in bulk) {
                try {
                    for (packet in CanvasBlobAssembler.split(transfer.activityId, transfer.kind, transfer.metadata, transfer.bytes)) {
                        val allowed =
                            mutex.withLock {
                                isAllowed(transfer.endpoint) && activityId == transfer.activityId && sessionEpoch == transfer.epoch
                            }
                        if (!allowed) break
                        send(transfer.endpoint, packet)
                        delay(2)
                    }
                } catch (error: Exception) {
                    if (error is CancellationException) throw error
                    mutable.update { it.copy(error = "A canvas transfer stopped. Reconnect to retry.") }
                } finally {
                    mutex.withLock {
                        if (sessionEpoch == transfer.epoch) {
                            queuedBulkBytes = (queuedBulkBytes - transfer.bytes.size).coerceAtLeast(0)
                        }
                    }
                }
            }
        }
    }

    private fun ensureTicker() {
        if (ticker?.isActive == true) return
        ticker =
            scope.launch {
                while (
                    activityId.isNotEmpty() &&
                    (games.hasDrawingGames || (host != null && mutable.value.leases.isNotEmpty()) || transients.hasRemoteActivity)
                ) {
                    delay(1_000)
                    mutex.withLock {
                        val now = nowMillis()
                        transients.expire(now)
                        host?.let { authority ->
                            val leases = authority.leases(now).associate { it.elementId to it.actorId }
                            if (leases != mutable.value.leases) {
                                mutable.value = mutable.value.copy(leases = leases)
                                broadcast(CanvasLeaseResponse(activityId, leases))
                            }
                            games.tick(now)
                        }
                    }
                }
            }
    }

    /** Starts/reconfigures a host session using only peers admitted by the invitation layer. */
    suspend fun configureHost(
        id: String,
        owner: Participant,
        admitted: Map<String, Participant>,
        initial: CanvasDocument,
    ) = mutex.withLock {
        if (activityId != id || host == null) {
            reset(id, owner.id)
            host =
                CanvasHost(owner.id, initial.copy(id = id), admitted.values.map { it.id }.toSet() + owner.id, validateDocument = {
                    CanvasDocumentCodec.encode(it)
                })
        }
        this.owner = owner
        members = admitted
        games.updateParticipants()
        host?.updateParticipants(admitted.values.map { it.id }.toSet() + owner.id)
        refreshHost()
        media.ensurePhotos()
    }

    /** Configures the accepted host endpoint; a snapshot must arrive before client edits are ready. */
    suspend fun configureClient(
        id: String,
        ownId: String,
        endpoint: String,
        initial: CanvasDocument,
    ) = mutex.withLock {
        if (activityId != id || host != null) {
            reset(id, ownId)
            mutable.value = CanvasLiveState(initial.copy(id = id), ready = false)
        }
        hostEndpoint = endpoint
        media.ensurePhotos()
    }

    suspend fun admitted(endpoint: String) =
        mutex.withLock {
            if (host != null && endpoint in members) {
                snapshot(endpoint)
                games.publish(endpoint)
            }
        }

    suspend fun requestSnapshot() = mutex.withLock { hostEndpoint?.let { send(it, CanvasSnapshotRequest(activityId)) } }

    suspend fun submit(command: CanvasCommand) =
        mutex.withLock {
            check(activityId.isNotEmpty()) { "Create a huddle before editing." }
            val operation = CanvasOperation(uuid4().toString(), mutable.value.document.generation, command)
            if (host != null) {
                apply(operation, selfId)
            } else {
                send(requireNotNull(hostEndpoint), CanvasOperationRequest(activityId, CanvasDocumentCodec.encodeOperation(operation)))
            }
        }

    suspend fun restore(document: CanvasDocument) =
        mutex.withLock {
            val authority = requireNotNull(host) { "Only the host can open a document in this huddle." }
            require(authority.document.elements.isEmpty()) { "Start a new huddle before opening a saved copy." }
            host =
                CanvasHost(selfId, document.copy(id = activityId), members.values.map { it.id }.toSet() + selfId, validateDocument = {
                    CanvasDocumentCodec.encode(it)
                })
            refreshHost()
            media.ensurePhotos()
            members.keys.forEach { snapshot(it) }
        }

    suspend fun preview(
        element: CanvasElement?,
        gameId: String? = null,
    ) = mutex.withLock {
        if (activityId.isEmpty()) return@withLock
        validatePreviewActor(selfId, gameId, clearing = element == null)
        if (!transients.canSendPreview(clearing = element == null)) return@withLock
        require(element == null || element.content is CanvasContent.Ink) { "Only ink has a transient preview." }
        val encoded = element?.let { CanvasInkPreviewCodec.encode(it, gameId ?: activityId) ?: return@withLock }
        if (host != null) {
            broadcast(CanvasPreviewResponse(activityId, selfId, encoded, gameId))
        } else {
            hostEndpoint?.let { send(it, CanvasPreviewRequest(activityId, encoded, gameId)) }
        }
    }

    suspend fun presence(
        cursor: CanvasPoint?,
        viewport: CanvasBounds,
    ) = mutex.withLock {
        if (activityId.isEmpty()) return@withLock
        media.updateViewport(viewport)
        val packet = CanvasPresenceRequest(activityId, cursor?.x, cursor?.y, viewport.x, viewport.y, viewport.width, viewport.height)
        if (!transients.canSendPresence(packet)) return@withLock
        if (host != null) broadcast(CanvasPresenceResponse(activityId, selfId, packet)) else hostEndpoint?.let { send(it, packet) }
    }

    suspend fun registerAsset(asset: CanvasAsset) = mutex.withLock { media.register(asset) }

    suspend fun ensureAssets(viewport: CanvasBounds? = null) = mutex.withLock { media.ensure(viewport) }

    /** FILE cards call this only after an explicit download action. */
    suspend fun requestAsset(id: String) = mutex.withLock { media.request(id) }

    /** Profile identity is already checked by the caller; this independently enforces activity admission. */
    suspend fun receive(
        endpoint: String,
        packet: CanvasWireMessage,
    ) = mutex.withLock {
        require(packet.activityId == activityId && isAllowed(endpoint)) { "Accept an invitation before accessing this canvas." }
        when (packet) {
            is CanvasOperationRequest -> {
                require(host != null) { "Only a canvas host accepts edits." }
                val operation = CanvasDocumentCodec.decodeOperation(packet.operation)
                try {
                    apply(operation, members.getValue(endpoint).id)
                } catch (error: Exception) {
                    if (error is CancellationException) throw error
                    send(
                        endpoint,
                        CanvasErrorResponse(activityId, operation.id, error.message?.take(180) ?: "This edit could not be applied."),
                    )
                }
            }

            is CanvasSnapshotRequest -> {
                require(host != null)
                if (packet.gameId == null) {
                    snapshot(endpoint)
                    games.publish(endpoint)
                } else {
                    games.snapshot(endpoint, packet.gameId)
                }
            }

            is CanvasGameDeltaResponse -> {
                requireHost(endpoint)
                games.acceptDelta(packet)
            }

            is CanvasDeltaResponse -> {
                requireHost(endpoint)
                acceptDelta(packet)
            }

            is CanvasLeaseResponse -> {
                requireHost(endpoint)
                require(packet.leases.size <= CanvasLimits.MAX_ELEMENTS)
                mutable.value = mutable.value.copy(leases = packet.leases.toMap())
            }

            is CanvasErrorResponse -> {
                requireHost(endpoint)
                mutable.value = mutable.value.copy(error = packet.message.take(200))
                if (packet.refreshRequired) send(endpoint, CanvasSnapshotRequest(activityId))
            }

            is CanvasPreviewRequest -> {
                require(host != null)
                val actor = members.getValue(endpoint).id
                try {
                    validatePreviewActor(actor, packet.gameId, clearing = packet.element == null)
                    val last = transients.lastPreviewAt(actor, packet.gameId)
                    if (packet.element != null && last != null && nowMillis() - last < PREVIEW_INTERVAL_MILLIS) return@withLock
                    transients.acceptPreview(actor, packet.element, packet.gameId)
                    val element = transients.previewElement(actor, packet.gameId)
                    val encoded = element?.let { CanvasInkPreviewCodec.encode(it, packet.gameId ?: activityId) ?: return@withLock }
                    broadcast(CanvasPreviewResponse(activityId, actor, encoded, packet.gameId), except = endpoint)
                } catch (error: IllegalArgumentException) {
                    send(
                        endpoint,
                        CanvasErrorResponse(
                            activityId,
                            "",
                            error.message?.take(180) ?: "This preview was rejected.",
                            refreshRequired = false,
                        ),
                    )
                }
            }

            is CanvasPreviewResponse -> {
                requireHost(endpoint)
                val currentGame = packet.gameId?.let { mutable.value.games[it] }
                // In-flight transient ink can arrive after the host has advanced the round.
                val currentArtist =
                    packet.gameId == null || currentGame?.let {
                        it.phase == DrawGuessPhase.DRAWING && it.artistId == packet.personId
                    } == true
                if (packet.personId != selfId && currentArtist) transients.acceptPreview(packet.personId, packet.element, packet.gameId)
            }

            is CanvasPresenceRequest -> {
                require(host != null)
                val actor = members.getValue(endpoint).id
                val last = transients.lastPresenceAt(actor)
                if (last != null && nowMillis() - last < CanvasRoomTransients.PRESENCE_INTERVAL_MILLIS) return@withLock
                transients.acceptPresence(actor, packet)
                broadcast(CanvasPresenceResponse(activityId, actor, packet), except = endpoint)
            }

            is CanvasPresenceResponse -> {
                requireHost(endpoint)
                if (packet.personId != selfId) transients.acceptPresence(packet.personId, packet.presence)
            }

            is CanvasAssetRequest -> {
                media.receiveRequest(endpoint, packet.assetId)
            }

            is CanvasBlobResponse -> {
                // Reject guest checkpoints before they can reserve any reassembly memory.
                if (packet.kind != "asset") requireHost(endpoint)
                assembler.accept(endpoint, packet)?.let { completeBlob(endpoint, it) }
            }

            is CanvasGameRequest -> {
                require(host != null)
                try {
                    games.action(members.getValue(endpoint).id, packet)
                } catch (error: Exception) {
                    if (error is CancellationException) throw error
                    send(
                        endpoint,
                        CanvasErrorResponse(
                            activityId,
                            "",
                            error.message?.take(180) ?: "This game action was rejected.",
                            refreshRequired = false,
                        ),
                    )
                }
            }

            is CanvasGameResponse -> {
                requireHost(endpoint)
                games.acceptProjection(CanvasDocumentCodec.decodeProjection(packet.projection))
            }
        }
    }

    suspend fun game(
        action: String,
        id: String = "",
        value: String = "",
    ) = mutex.withLock {
        val request = CanvasGameRequest(activityId, id, action, value)
        if (host != null) {
            try {
                games.action(selfId, request)
            } catch (error: Exception) {
                if (error is CancellationException) throw error
                mutable.value = mutable.value.copy(error = error.message?.take(180) ?: "This game action was rejected.")
            }
        } else {
            send(requireNotNull(hostEndpoint), request)
        }
    }

    suspend fun disconnected(endpoint: String) =
        mutex.withLock {
            assembler.forget(endpoint)
            val hostDisconnected = host == null && endpoint == hostEndpoint
            transients.disconnected(members[endpoint]?.id, hostDisconnected)
            if (hostDisconnected) pendingDeltas.clear()
            media.disconnected(endpoint, hostDisconnected)
        }

    suspend fun end() = mutex.withLock { clearSession(retainDocument = true) }

    private fun clearSession(retainDocument: Boolean = false) {
        val accepted = mutable.value
        ticker?.cancel()
        ticker = null
        host = null
        hostEndpoint = null
        members = emptyMap()
        assembler.clear()
        games.clear()
        media.clear()
        transients.clear()
        pendingDeltas.clear()
        sessionEpoch++
        queuedBulkBytes = 0
        while (bulk.tryReceive().isSuccess) {
            // Drain queued transfers from the previous session.
        }
        activityId = ""
        selfId = ""
        mutable.value =
            if (retainDocument) {
                accepted.copy(
                    ready = false,
                    leases = emptyMap(),
                    canUndo = false,
                    canRedo = false,
                    presence = emptyList(),
                    previews = emptyList(),
                    gamePreviews = emptyMap(),
                    gameCanUndo = emptyMap(),
                    gameCanRedo = emptyMap(),
                    games = accepted.games.mapValues { it.value.copy(secretWord = null) },
                )
            } else {
                CanvasLiveState()
            }
    }

    fun clearError() {
        mutable.value = mutable.value.copy(error = null)
    }

    private fun reset(
        id: String,
        ownerId: String,
    ) {
        clearSession()
        activityId = id
        selfId = ownerId
        pendingDeltas.clear()
        mutable.value = CanvasLiveState(CanvasDocument(id = id))
    }

    private fun refreshHost() {
        host?.let { authority ->
            mutable.value =
                mutable.value.copy(
                    document = authority.document,
                    leases = authority.leases(nowMillis()).associate { it.elementId to it.actorId },
                    canUndo = authority.canUndo(selfId),
                    canRedo = authority.canRedo(selfId),
                    ready = true,
                    error = null,
                )
        }
    }

    private suspend fun apply(
        operation: CanvasOperation,
        actor: String,
    ) {
        val authority = requireNotNull(host)
        val previous = authority.document
        val previousLeases = mutable.value.leases
        val next = authority.apply(operation, actor, nowMillis())
        refreshHost()
        media.ensurePhotos()
        val ids = members.values.map { it.id } + selfId
        if (next != previous) {
            val previousById = previous.elements.associateBy { it.id }
            val changed = next.elements.filter { it != previousById[it.id] }
            val deleted = previous.elements.map { it.id }.filter { id -> next.elements.none { it.id == id } }
            val encoded = CanvasDocumentCodec.encode(next.copy(elements = changed))
            if (encoded.encodeToByteArray().size > 80 * 1024) {
                members.keys.forEach { snapshot(it) }
            } else {
                broadcast(
                    CanvasDeltaResponse(
                        activityId,
                        operation.id,
                        encoded,
                        deleted,
                        ids.filter(authority::canUndo),
                        ids.filter(authority::canRedo),
                    ),
                )
            }
        }
        if (previousLeases != mutable.value.leases) broadcast(CanvasLeaseResponse(activityId, mutable.value.leases))
        ensureTicker()
    }

    private suspend fun acceptDelta(packet: CanvasDeltaResponse) {
        val delta = CanvasDocumentCodec.decode(packet.document)
        require(delta.id == activityId) { "The delta belongs to another huddle." }
        require(
            packet.deleted.size <= CanvasLimits.MAX_ELEMENTS &&
                packet.deleted.distinct().size == packet.deleted.size &&
                packet.deleted.none { id -> delta.elements.any { it.id == id } },
        ) { "Invalid deleted objects." }
        val previous = mutable.value.document
        if (!mutable.value.ready) {
            require(pendingDeltas.size < 128) { "Refresh the canvas snapshot." }
            pendingDeltas += packet
            return
        }
        if (delta.revision <= previous.revision) return
        if (delta.revision != previous.revision + 1) {
            mutable.value = mutable.value.copy(ready = false)
            send(requireNotNull(hostEndpoint), CanvasSnapshotRequest(activityId))
            pendingDeltas += packet
            return
        }
        val changed = delta.elements.associateBy { it.id }
        val existingIds = previous.elements.map { it.id }.toSet()
        val merged =
            delta.copy(
                elements =
                    previous.elements.mapNotNull { old ->
                        if (old.id in packet.deleted) null else changed[old.id] ?: old
                    } + delta.elements.filterNot { it.id in existingIds },
            )
        mutable.value =
            mutable.value.copy(
                document = merged,
                canUndo = selfId in packet.undo,
                canRedo = selfId in packet.redo,
                error = null,
            )
        media.ensurePhotos()
    }

    private suspend fun snapshot(endpoint: String) {
        val doc = requireNotNull(host).document
        val actor = members.getValue(endpoint).id
        val metadata =
            canvasRoomMetadataJson.encodeToString(
                CanvasSnapshotMetadataResponse(requireNotNull(host).canUndo(actor), requireNotNull(host).canRedo(actor)),
            )
        queue(CanvasRoomTransfer(endpoint, activityId, "document", metadata, CanvasDocumentCodec.encode(doc).encodeToByteArray()))
        send(endpoint, CanvasLeaseResponse(activityId, mutable.value.leases))
    }

    private fun queue(transfer: CanvasRoomTransfer) {
        check(queuedBulkBytes + transfer.bytes.size <= MAX_QUEUED_BULK_BYTES) { "Canvas transfers are busy. Retry shortly." }
        check(bulk.trySend(transfer.copy(epoch = sessionEpoch)).isSuccess) { "Canvas transfers are busy. Retry shortly." }
        queuedBulkBytes += transfer.bytes.size
    }

    private suspend fun completeBlob(
        endpoint: String,
        blob: CanvasBlobAssembler.Completed,
    ) {
        when (blob.kind) {
            "document" -> {
                requireHost(endpoint)
                val doc = CanvasDocumentCodec.decode(blob.bytes.decodeToString(throwOnInvalidSequence = true))
                require(doc.id == activityId) { "The document belongs to another huddle." }
                if (doc.revision >= mutable.value.document.revision || !mutable.value.ready) {
                    val metadata = canvasRoomMetadataJson.decodeFromString<CanvasSnapshotMetadataResponse>(blob.metadata)
                    mutable.value =
                        mutable.value.copy(
                            document = doc,
                            ready = true,
                            canUndo = metadata.canUndo,
                            canRedo = metadata.canRedo,
                            error = null,
                        )
                }
                val queued = pendingDeltas.toList().sortedBy { CanvasDocumentCodec.decode(it.document).revision }
                pendingDeltas.clear()
                queued.forEach { acceptDelta(it) }
                media.ensurePhotos()
            }

            "asset" -> {
                media.acceptBlob(endpoint, blob)
            }

            "game_projection" -> {
                requireHost(endpoint)
                games.acceptProjection(CanvasDocumentCodec.decodeProjection(blob.bytes.decodeToString(throwOnInvalidSequence = true)))
            }

            "game_document" -> {
                requireHost(endpoint)
                games.acceptDocument(blob)
            }
        }
    }

    private fun validatePreviewActor(
        actor: String,
        gameId: String?,
        clearing: Boolean = false,
    ) {
        if (gameId != null) games.validatePreviewActor(actor, gameId, clearing)
    }

    private fun isAllowed(endpoint: String): Boolean = if (host != null) endpoint in members else endpoint == hostEndpoint

    private fun requireHost(endpoint: String) {
        require(host == null && endpoint == hostEndpoint) { "Only the admitted host can update this canvas." }
    }

    private suspend fun broadcast(
        packet: CanvasWireMessage,
        except: String? = null,
    ) {
        for (endpoint in members.keys.filter { it != except }) send(endpoint, packet)
    }

    companion object {
        internal const val PREVIEW_INTERVAL_MILLIS = 200L
        private const val MAX_QUEUED_BULK_BYTES = 64L * 1024 * 1024
    }
}
