package com.kotlinfoundation.koko.data.source.nearby

import com.benasher44.uuid.uuid4
import com.kotlinfoundation.koko.data.repository.CanvasAssetRepository
import com.kotlinfoundation.koko.data.source.local.canvas.CanvasDocumentCodec
import com.kotlinfoundation.koko.domain.canvas.CanvasHost
import com.kotlinfoundation.koko.domain.model.CanvasAsset
import com.kotlinfoundation.koko.domain.model.canvas.CanvasBounds
import com.kotlinfoundation.koko.domain.model.canvas.CanvasCommand
import com.kotlinfoundation.koko.domain.model.canvas.CanvasConnectFour
import com.kotlinfoundation.koko.domain.model.canvas.CanvasContent
import com.kotlinfoundation.koko.domain.model.canvas.CanvasDocument
import com.kotlinfoundation.koko.domain.model.canvas.CanvasElement
import com.kotlinfoundation.koko.domain.model.canvas.CanvasLimits
import com.kotlinfoundation.koko.domain.model.canvas.CanvasOperation
import com.kotlinfoundation.koko.domain.model.canvas.CanvasOperationReceipt
import com.kotlinfoundation.koko.domain.model.canvas.CanvasPoint
import com.kotlinfoundation.koko.domain.model.drawing.Participant
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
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
import kotlin.time.Clock
import kotlin.time.Duration.Companion.milliseconds

/**
 * Admitted-only rich documents. Bulk pages yield between sends so ink/control traffic can run.
 * Stable admitted-canvas entry points share one mutex and host authority;
 * media/game/transient state already has focused private owners.
 */
@Suppress("TooManyFunctions")
class CanvasRoomBridge(
    private val scope: CoroutineScope,
    private val send: suspend (String, CanvasWireMessage) -> Unit,
    private val assets: CanvasAssetRepository? = null,
    private val nowMillis: () -> Long = { Clock.System.now().toEpochMilliseconds() },
) {
    private val mutex = Mutex()
    private val mutable = MutableStateFlow(CanvasLiveState())
    val state = mutable.asStateFlow()
    private var activityId = ""
    private var selfId = ""
    private var owner = Participant("local", "You")
    private var hostEndpoint: String? = null
    private var hostProfileId: String? = null
    private var host: CanvasHost? = null
    private var members: Map<String, Participant> = emptyMap()
    private val assembler = CanvasBlobAssembler(nowMillis)
    private val receipts = CanvasOperationReceipts()
    private val bulk = Channel<CanvasRoomTransfer>(64)
    private val pendingDeltas = mutableListOf<CanvasDeltaResponse>()
    private var queuedBulkBytes = 0L
    private var sessionEpoch = 0L
    private var ticker: Job? = null
    private val transients = CanvasRoomTransients(mutable, ::context, nowMillis, ::validatePreviewActor, ::ensureTicker)
    private val media = CanvasRoomMedia(mutable, ::context, assets, send, ::queue, nowMillis, ::ensureTicker)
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

    private val receiver =
        CanvasRoomReceiver(
            state = mutable,
            context = ::context,
            games = games,
            media = media,
            transients = transients,
            assembler = assembler,
            apply = ::apply,
            snapshot = ::snapshot,
            acceptDelta = ::acceptDelta,
            requireHost = ::requireHost,
            validatePreviewActor = ::validatePreviewActor,
            send = send,
            broadcast = ::broadcast,
            completeBlob = ::completeBlob,
            nowMillis = nowMillis,
        ) { acknowledgement -> receipts.complete(acknowledgement) }

    private fun context(): CanvasRoomContext =
        CanvasRoomContext(activityId, selfId, owner, members, hostEndpoint, host != null, hostProfileId, mutable.value.document.generation)

    init {
        scope.launch {
            // Keep descriptive field names for records beyond the three-entry destructuring convention.
            @Suppress("DestructuringDeclaration")
            for (transfer in bulk) {
                // Canonical relay boundary maps any rejected operation/transfer to existing error state; cancellation is rethrown.
                @Suppress("TooGenericExceptionCaught")
                try {
                    for (packet in CanvasBlobAssembler.split(transfer.activityId, transfer.kind, transfer.metadata, transfer.bytes)) {
                        val allowed =
                            mutex.withLock {
                                isAllowed(transfer.endpoint) && activityId == transfer.activityId && sessionEpoch == transfer.epoch &&
                                    media.files.canSend(transfer)
                            }
                        if (!allowed) break
                        send(transfer.endpoint, packet)
                        delay(BULK_PAGE_YIELD_MILLIS.milliseconds)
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
                while (activityId.isNotEmpty() && needsTicks()) {
                    delay(TICK_INTERVAL_MILLIS.milliseconds)
                    mutex.withLock {
                        val now = nowMillis()
                        transients.expire(now)
                        media.files.tick()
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

    private fun needsTicks(): Boolean {
        val activeLeases = host != null && mutable.value.leases.isNotEmpty()
        return games.hasDrawingGames || activeLeases || transients.hasRemoteActivity || media.files.hasPending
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
                CanvasHost(
                    owner.id,
                    initial.copy(id = id),
                    admitted.values.map { it.id }.toSet() + owner.id,
                    validateDocument = {
                        CanvasDocumentCodec.encode(it)
                    },
                )
        }
        this.owner = owner
        hostProfileId = owner.id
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
        hostProfileId: String = endpoint,
    ) = mutex.withLock {
        if (activityId != id || host != null) {
            reset(id, ownId)
            mutable.value = CanvasLiveState(initial.copy(id = id), ready = false)
        }
        val changedHost = hostEndpoint != endpoint || this.hostProfileId != hostProfileId
        hostEndpoint = endpoint
        this.hostProfileId = hostProfileId
        media.files.synchronize(reconnecting = changedHost)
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
            check(activityId.isNotEmpty() && mutable.value.ready) { "Refresh the canvas before editing." }
            val operation = CanvasOperation(uuid4().toString(), mutable.value.document.generation, command)
            if (host != null) {
                apply(operation, selfId)
            } else {
                send(requireNotNull(hostEndpoint), CanvasOperationRequest(activityId, CanvasDocumentCodec.encodeOperation(operation)))
            }
        }

    /** Returns a confirmation handle; its receipt must be awaited outside both session mutexes. */
    internal suspend fun beginConfirmed(command: CanvasCommand): CanvasPendingOperation =
        mutex.withLock {
            check(activityId.isNotEmpty() && mutable.value.ready) { "Refresh the canvas before editing." }
            val operation = CanvasOperation(uuid4().toString(), mutable.value.document.generation, command)
            if (host != null) {
                apply(operation, selfId)
                val document = requireNotNull(host).document
                CanvasPendingOperation(
                    operation.id,
                    CompletableDeferred(CanvasOperationReceipt(operation.id, document.generation, document.revision)),
                )
            } else {
                val receipt = receipts.begin(activityId, operation.id, operation.generation)
                // Every failed/cancelled native send releases its bounded receipt before propagating the failure.
                @Suppress("TooGenericExceptionCaught")
                try {
                    send(
                        requireNotNull(hostEndpoint),
                        CanvasOperationRequest(activityId, CanvasDocumentCodec.encodeOperation(operation), requestAck = true),
                    )
                    CanvasPendingOperation(operation.id, receipt)
                } catch (error: Exception) {
                    receipts.forget(operation.id)
                    throw error
                }
            }
        }

    internal suspend fun forgetConfirmed(operationId: String) = mutex.withLock { receipts.forget(operationId) }

    suspend fun restore(document: CanvasDocument) =
        mutex.withLock {
            val authority = requireNotNull(host) { "Only the host can open a document in this huddle." }
            require(authority.document.elements.isEmpty()) { "Start a new huddle before opening a saved copy." }
            val restored = document.withFreshWidgetGames()
            games.validateRestore(restored)
            val missingFiles = media.missingStoredFiles(restored)
            host =
                CanvasHost(
                    selfId,
                    restored.copy(id = activityId),
                    members.values.map { it.id }.toSet() + selfId,
                    validateDocument = {
                        CanvasDocumentCodec.encode(it)
                    },
                )
            refreshHost()
            media.restored(missingFiles)
            games.restoreLobbies(restored)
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

    /** Cancels only local explicit download intent; durable bytes and other recipients are preserved. */
    suspend fun cancelAsset(id: String) = mutex.withLock { media.files.cancel(id) }

    /** Seals only accepted content; active private rounds and unfinished files cannot change hosts. */
    internal suspend fun handoffDocument(): CanvasDocument =
        mutex.withLock {
            val authority = requireNotNull(host) { "Only the current host can transfer this canvas." }
            require(mutable.value.ready && !games.hasDrawingGames) { "Finish the current drawing round before transferring hosting." }
            require(!media.files.hasPending) { "Finish or cancel file transfers before transferring hosting." }
            authority.document
        }

    /** Checks durable presence without fetching FILE bytes or relying on the photo display cache. */
    internal suspend fun validateHandoffDocument(document: CanvasDocument) {
        mutex.withLock {
            require(!media.files.hasPending) { "Finish or cancel file transfers before accepting hosting." }
            games.validateRestore(document)
        }
        CanvasDocumentCodec.encode(document)
        val photos = document.elements.mapNotNull { (it.content as? CanvasContent.Photo)?.assetId }.toSet()
        val files = document.elements.mapNotNull { (it.content as? CanvasContent.FileCard)?.assetId }.toSet()
        if (photos.isNotEmpty()) requireNotNull(assets).requirePhotosAvailable(photos).getOrThrow()
        val available = assets?.availableFileIds(files)?.getOrThrow().orEmpty()
        require(available.containsAll(files)) { "Download every shared file on this device before accepting hosting." }
    }

    /** A fresh activity resets undo/leases/transients while retaining canonical object identity and order. */
    internal suspend fun activateHandoffHost(
        id: String,
        person: Participant,
        admitted: Map<String, Participant>,
        document: CanvasDocument,
    ) = mutex.withLock {
        val initial = document.copy(id = id).withFreshWidgetGames()
        val replacement =
            CanvasHost(
                hostId = person.id,
                document = initial,
                participants = admitted.values.map { it.id }.toSet() + person.id,
            ) { accepted -> CanvasDocumentCodec.encode(accepted) }
        reset(id, person.id)
        owner = person
        hostProfileId = person.id
        host = replacement
        // Peers still belong to the old activity. Publish their lobbies only after fresh resume admission.
        games.restoreLobbies(initial)
        refreshHost()
        @Suppress("TooGenericExceptionCaught")
        try {
            media.ensurePhotos()
        } catch (error: Exception) {
            if (error is CancellationException) throw error
            mutable.update { it.copy(error = "Hosting transferred, but a photo could not be displayed. Refresh the canvas to retry.") }
        }
        members = admitted
    }

    /** Profile identity is already checked by the caller; this independently enforces activity admission. */
    suspend fun receive(
        endpoint: String,
        packet: CanvasWireMessage,
    ) = mutex.withLock {
        require(packet.activityId == activityId && isAllowed(endpoint)) { "Accept an invitation before accessing this canvas." }
        receiver.receive(endpoint, packet)
    }

    suspend fun game(
        action: String,
        id: String = "",
        value: String = "",
    ) = mutex.withLock {
        val request = CanvasGameRequest(activityId, id, action, value)
        if (host != null) {
            // Canonical relay boundary maps any rejected operation/transfer to existing error state; cancellation is rethrown.
            @Suppress("TooGenericExceptionCaught")
            try {
                games.action(selfId, request)
            } catch (error: Exception) {
                if (error is CancellationException) throw error
                mutable.value = mutable.value.copy(error = error.message?.take(MAX_REJECTION_LENGTH) ?: "This game action was rejected.")
            }
        } else {
            send(requireNotNull(hostEndpoint), request)
        }
    }

    suspend fun disconnected(
        endpoint: String,
        revoked: Boolean = false,
    ) = mutex.withLock {
        assembler.forget(endpoint)
        val hostDisconnected = host == null && endpoint == hostEndpoint
        if (hostDisconnected) receipts.clear()
        transients.disconnected(members[endpoint]?.id, hostDisconnected)
        if (hostDisconnected) pendingDeltas.clear()
        media.disconnected(endpoint, hostDisconnected, revoked)
    }

    suspend fun end() = mutex.withLock { clearSession(retainDocument = true) }

    /** Removes a failed preparation that never admitted a peer or published an accepted checkpoint. */
    internal suspend fun discardUnopened() =
        mutex.withLock {
            check(members.isEmpty()) { "An admitted huddle must leave normally instead of discarding its canvas." }
            clearSession()
        }

    private fun clearSession(retainDocument: Boolean = false) {
        val accepted = mutable.value
        ticker?.cancel()
        ticker = null
        host = null
        hostEndpoint = null
        hostProfileId = null
        members = emptyMap()
        assembler.clear()
        receipts.clear()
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
                    availableFileIds = emptySet(),
                    assetTransfers = emptyMap(),
                )
            } else {
                CanvasLiveState()
            }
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
        // The authority has committed. Delivery failures cannot turn its accepted edit into a rejection.
        @Suppress("TooGenericExceptionCaught")
        try {
            publishAccepted(operation, previous, next, previousLeases)
        } catch (error: Exception) {
            if (error is CancellationException) throw error
            mutable.update { it.copy(error = "The edit was accepted, but delivery stopped. Refresh the canvas to recover.") }
        }
        ensureTicker()
    }

    private suspend fun publishAccepted(
        operation: CanvasOperation,
        previous: CanvasDocument,
        next: CanvasDocument,
        previousLeases: Map<String, String>,
    ) {
        val authority = requireNotNull(host)
        media.ensurePhotos()
        val ids = members.values.map { it.id } + selfId
        if (next != previous) {
            val previousById = previous.elements.associateBy { it.id }
            val changed = next.elements.filter { it != previousById[it.id] }
            val deleted = previous.elements.map { it.id }.filter { id -> next.elements.none { it.id == id } }
            val encoded = CanvasDocumentCodec.encode(next.copy(elements = changed))
            if (encoded.encodeToByteArray().size > MAX_INLINE_DELTA_BYTES) {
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
            require(pendingDeltas.size < MAX_PENDING_DELTAS) { "Refresh the canvas snapshot." }
            pendingDeltas += packet
            return
        }
        if (delta.revision > previous.revision) {
            if (delta.revision != previous.revision + 1) {
                mutable.value = mutable.value.copy(ready = false)
                send(requireNotNull(hostEndpoint), CanvasSnapshotRequest(activityId))
                pendingDeltas += packet
            } else {
                mergeDelta(packet, delta, previous)
            }
        }
    }

    private suspend fun mergeDelta(
        packet: CanvasDeltaResponse,
        delta: CanvasDocument,
        previous: CanvasDocument,
    ) {
        val changed = delta.elements.associateBy { it.id }
        if (delta.generation != previous.generation) receipts.clearExcept(packet.operationId)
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
                    if (doc.generation != mutable.value.document.generation) receipts.clear()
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
                media.files.synchronize(freshSnapshot = true)
                media.ensurePhotos()
            }

            "asset" -> {
                media.acceptBlob(endpoint, blob)
            }

            "game_projection" -> {
                requireHost(endpoint)
                games.recovery.acceptProjection(
                    CanvasDocumentCodec.decodeProjection(blob.bytes.decodeToString(throwOnInvalidSequence = true)),
                )
            }

            "game_document" -> {
                requireHost(endpoint)
                games.recovery.acceptDocument(blob)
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

private const val TICK_INTERVAL_MILLIS = 1_000L
private const val MAX_REJECTION_LENGTH = 180
private const val MAX_INLINE_DELTA_BYTES = 80 * 1024
private const val MAX_PENDING_DELTAS = 128

private const val BULK_PAGE_YIELD_MILLIS = 2L

private fun CanvasDocument.withFreshWidgetGames(): CanvasDocument =
    copy(
        elements =
            elements.map { element ->
                val widget = (element.content as? CanvasContent.Widget)?.widget
                if (widget is CanvasConnectFour) element.copy(content = CanvasContent.Widget(CanvasConnectFour())) else element
            },
    )
