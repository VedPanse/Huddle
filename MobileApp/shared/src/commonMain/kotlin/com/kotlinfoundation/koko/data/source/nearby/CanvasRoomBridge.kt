package com.kotlinfoundation.koko.data.source.nearby

import com.benasher44.uuid.uuid4
import com.kotlinfoundation.koko.data.repository.CanvasAssetRepository
import com.kotlinfoundation.koko.data.source.local.canvas.CanvasDocumentCodec
import com.kotlinfoundation.koko.domain.canvas.CanvasHost
import com.kotlinfoundation.koko.domain.canvas.DrawGuessEngine
import com.kotlinfoundation.koko.domain.model.CanvasAsset
import com.kotlinfoundation.koko.domain.model.CanvasAssetKind
import com.kotlinfoundation.koko.domain.model.canvas.*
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
import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.decodeFromString
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.*
import kotlin.time.Clock

data class CanvasRemotePresence(val personId: String, val cursor: CanvasPoint?, val viewport: CanvasBounds, val seenAtMillis: Long)
data class CanvasLiveState(
    val document: CanvasDocument = CanvasDocument(),
    val leases: Map<String, String> = emptyMap(),
    val canUndo: Boolean = false,
    val canRedo: Boolean = false,
    val presence: List<CanvasRemotePresence> = emptyList(),
    val previews: List<CanvasElement> = emptyList(),
    val assets: Map<String, ByteArray> = emptyMap(),
    val games: Map<String, DrawGuessProjection> = emptyMap(),
    val gameDocuments: Map<String, CanvasDocument> = emptyMap(),
    val gamePreviews: Map<String, List<CanvasElement>> = emptyMap(),
    val gameCanUndo: Map<String, Boolean> = emptyMap(),
    val gameCanRedo: Map<String, Boolean> = emptyMap(),
    val ready: Boolean = true,
    val error: String? = null,
)

/** Admitted-only rich documents. Bulk pages yield between sends so ink/control traffic can run. */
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
    private var host: CanvasHost? = null
    private var members: Map<String, Participant> = emptyMap()
    private val assembler = CanvasBlobAssembler(nowMillis)
    private val bulk = Channel<BulkTransfer>(64)
    private val pendingDeltas = mutableListOf<CanvasDeltaResponse>()
    private val pendingGameDocuments = mutableMapOf<Pair<String, Int>, PendingGameDocument>()
    private val pendingGameDeltas = mutableListOf<CanvasGameDeltaResponse>()
    private val requestedGameSnapshots = mutableSetOf<Pair<String, Int>>()
    private val games = linkedMapOf<String, DrawGuessState>()
    private val gameHosts = mutableMapOf<String, CanvasHost>()
    private val previewTimes = mutableMapOf<String, Long>()
    private val previewElements = mutableMapOf<String, CanvasElement>()
    private val gamePreviewElements = mutableMapOf<String, MutableMap<String, CanvasElement>>()
    private val gamePreviewTimes = mutableMapOf<Pair<String, String>, Long>()
    private val galleries = mutableMapOf<String, List<DrawGuessRoundGallery>>()
    private val requestedAssets = mutableSetOf<String>()
    private val automaticPhotoRequests = mutableSetOf<String>()
    private val deferredAssetRequests = mutableSetOf<Pair<String, String>>()
    private var localViewport: CanvasBounds? = null
    private var queuedBulkBytes = 0L
    private var sessionEpoch = 0L
    private val assetOwners = mutableMapOf<String, String>()
    private var lastPreview: Long? = null
    private var lastPresence: Long? = null
    private var lastSentPresence: CanvasPresenceRequest? = null
    private var ticker: Job? = null

    init {
        scope.launch {
            for (transfer in bulk) {
                try {
                    for (packet in CanvasBlobAssembler.split(transfer.activityId, transfer.kind, transfer.metadata, transfer.bytes)) {
                        val allowed = mutex.withLock { isAllowed(transfer.endpoint) && activityId == transfer.activityId && sessionEpoch == transfer.epoch }
                        if (!allowed) break
                        send(transfer.endpoint, packet)
                        delay(2)
                    }
                } catch (error: Exception) {
                    if (error is CancellationException) throw error
                    mutable.update { it.copy(error = "A canvas transfer stopped. Reconnect to retry.") }
                } finally {
                    mutex.withLock { if (sessionEpoch == transfer.epoch) queuedBulkBytes = (queuedBulkBytes - transfer.bytes.size).coerceAtLeast(0) }
                }
            }
        }
    }

    private fun ensureTicker() {
        if (ticker?.isActive == true) return
        ticker = scope.launch {
            while (activityId.isNotEmpty() && (games.values.any { it.phase == DrawGuessPhase.DRAWING } || (host != null && mutable.value.leases.isNotEmpty()) || mutable.value.presence.isNotEmpty() || previewTimes.isNotEmpty() || gamePreviewTimes.isNotEmpty())) {
                delay(1_000)
                mutex.withLock {
                    val now = nowMillis()
                    previewTimes.filterValues { now - it > 2_000 }.keys.toList().forEach {
                        previewTimes.remove(it)
                        previewElements.remove(it)
                    }
                    gamePreviewTimes.filterValues { now - it > 2_000 }.keys.toList().forEach { (game, actor) ->
                        gamePreviewTimes.remove(game to actor)
                        gamePreviewElements[game]?.remove(actor)
                    }
                    mutable.value = mutable.value.copy(presence = mutable.value.presence.filter { now - it.seenAtMillis < 15_000 }, previews = previewElements.values.toList(), gamePreviews = gamePreviewElements.mapValues { it.value.values.toList() })
                    host?.let { authority ->
                        val leases = authority.leases(now).associate { it.elementId to it.actorId }
                        if (leases != mutable.value.leases) {
                            mutable.value = mutable.value.copy(leases = leases)
                            broadcast(CanvasLeaseResponse(activityId, leases))
                        }
                        games.keys.toList().forEach { id ->
                            val old = games.getValue(id)
                            val next = DrawGuessEngine.tick(old, now)
                            if (next != old) updateGame(next)
                        }
                    }
                }
            }
        }
    }

    suspend fun configureHost(id: String, owner: Participant, admitted: Map<String, Participant>, initial: CanvasDocument) = mutex.withLock {
        if (activityId != id || host == null) {
            reset(id, owner.id)
            host = CanvasHost(owner.id, initial.copy(id = id), admitted.values.map { it.id }.toSet() + owner.id, validateDocument = {
                CanvasDocumentCodec.encode(it)
            })
        }
        this.owner = owner
        members = admitted
        gameHosts.values.forEach { it.updateParticipants(admitted.values.map { person -> person.id }.toSet() + owner.id) }
        host?.updateParticipants(admitted.values.map { it.id }.toSet() + owner.id)
        refreshHost()
        ensurePhotoAssets()
    }

    suspend fun configureClient(id: String, ownId: String, endpoint: String, initial: CanvasDocument) = mutex.withLock {
        if (activityId != id || host != null) {
            reset(id, ownId)
            mutable.value = CanvasLiveState(initial.copy(id = id), ready = false)
        }
        hostEndpoint = endpoint
        ensurePhotoAssets()
    }

    suspend fun admitted(endpoint: String) = mutex.withLock {
        if (host != null && endpoint in members) {
            snapshot(endpoint)
            publishGames(endpoint)
        }
    }

    suspend fun requestSnapshot() = mutex.withLock { hostEndpoint?.let { send(it, CanvasSnapshotRequest(activityId)) } }

    suspend fun submit(command: CanvasCommand) = mutex.withLock {
        check(activityId.isNotEmpty()) { "Create a huddle before editing." }
        val operation = CanvasOperation(uuid4().toString(), mutable.value.document.generation, command)
        if (host != null) apply(operation, selfId) else send(requireNotNull(hostEndpoint), CanvasOperationRequest(activityId, CanvasDocumentCodec.encodeOperation(operation)))
    }

    suspend fun restore(document: CanvasDocument) = mutex.withLock {
        val authority = requireNotNull(host) { "Only the host can open a document in this huddle." }
        require(authority.document.elements.isEmpty()) { "Start a new huddle before opening a saved copy." }
        host = CanvasHost(selfId, document.copy(id = activityId), members.values.map { it.id }.toSet() + selfId, validateDocument = {
            CanvasDocumentCodec.encode(it)
        })
        refreshHost()
        ensurePhotoAssets()
        members.keys.forEach { snapshot(it) }
    }

    suspend fun preview(element: CanvasElement?, gameId: String? = null) = mutex.withLock {
        if (activityId.isEmpty()) return@withLock
        validatePreviewActor(selfId, gameId, clearing = element == null)
        if (element != null && lastPreview?.let { nowMillis() - it < PREVIEW_INTERVAL_MILLIS } == true) return@withLock
        lastPreview = if (element == null) null else nowMillis()
        require(element == null || element.content is CanvasContent.Ink) { "Only ink has a transient preview." }
        val encoded = element?.let { CanvasInkPreviewCodec.encode(it, gameId ?: activityId) ?: return@withLock }
        if (host != null) {
            broadcast(CanvasPreviewResponse(activityId, selfId, encoded, gameId))
        } else {
            hostEndpoint?.let { send(it, CanvasPreviewRequest(activityId, encoded, gameId)) }
        }
    }

    suspend fun presence(cursor: CanvasPoint?, viewport: CanvasBounds) = mutex.withLock {
        if (activityId.isEmpty()) return@withLock
        if (localViewport != viewport) {
            localViewport = viewport
            ensurePhotoAssets()
        }
        val packet = CanvasPresenceRequest(activityId, cursor?.x, cursor?.y, viewport.x, viewport.y, viewport.width, viewport.height)
        val elapsed = lastPresence?.let { nowMillis() - it }
        if (elapsed != null && (elapsed < PRESENCE_INTERVAL_MILLIS || (packet == lastSentPresence && elapsed < 5_000))) return@withLock
        lastPresence = nowMillis()
        lastSentPresence = packet
        if (host != null) broadcast(CanvasPresenceResponse(activityId, selfId, packet)) else hostEndpoint?.let { send(it, packet) }
    }

    suspend fun registerAsset(asset: CanvasAsset) = mutex.withLock {
        require(activityId.isNotEmpty()) { "Create a huddle before sharing media." }
        require(assetOwners.size < 256 || asset.id in assetOwners) { "This huddle has too many media assets." }
        assets?.storeReceived(asset)?.getOrThrow()
        assetOwners[asset.id] = selfId
        if (asset.kind == CanvasAssetKind.PHOTO) cacheAsset(asset.id, asset.bytes.toByteArray())
        // Registering an attachment is the sender's explicit share action. FILE bytes are never
        // pushed onward to other recipients; they request them after an explicit download action.
        hostEndpoint?.let { queueAsset(it, asset) }
        serveAssetRequests(asset)
    }

    suspend fun ensureAssets(viewport: CanvasBounds? = null) = mutex.withLock {
        if (viewport != null) localViewport = viewport
        ensurePhotoAssets()
    }

    /** Called only from document/camera/transfer events while holding [mutex], never a state collector. */
    private suspend fun ensurePhotoAssets() {
        val photoIds = prioritizedPhotoIds()
        val allPhotoIds = mutable.value.document.elements.mapNotNull { (it.content as? CanvasContent.Photo)?.assetId }.toSet()
        val cached = mutable.value.assets.filterKeys { it !in allPhotoIds || it in photoIds }
        if (cached.size != mutable.value.assets.size) mutable.value = mutable.value.copy(assets = cached)
        for (id in photoIds) {
            if (id !in mutable.value.assets && id !in requestedAssets) loadOrRequestAsset(id, automaticPhoto = true)
        }
    }

    private fun prioritizedPhotoIds(): List<String> {
        val photos = mutable.value.document.elements.filter { it.content is CanvasContent.Photo }
        val viewport = localViewport
        val ordered = if (viewport == null) {
            photos
        } else {
            photos.sortedWith(
                compareBy<CanvasElement> { element ->
                    val bounds = element.bounds
                    !(bounds.x <= viewport.x + viewport.width && bounds.x + bounds.width >= viewport.x && bounds.y <= viewport.y + viewport.height && bounds.y + bounds.height >= viewport.y)
                }.thenBy { element ->
                    val dx = element.bounds.center.x - viewport.center.x
                    val dy = element.bounds.center.y - viewport.center.y
                    dx * dx + dy * dy
                },
            )
        }
        return ordered.map { (it.content as CanvasContent.Photo).assetId }.distinct().take(MAX_CACHED_ASSETS)
    }

    /** FILE cards use this only after explicit download intent; ordinary board rendering skips them. */
    suspend fun requestAsset(id: String) = mutex.withLock {
        require(id in mutable.value.document.assetIds) { "This asset is not part of the admitted canvas." }
        loadOrRequestAsset(id)
    }

    private suspend fun loadOrRequestAsset(id: String, automaticPhoto: Boolean = false) {
        val stored = assets?.get(id)?.getOrNull()
        if (stored != null) {
            if (!automaticPhoto || stored.kind == CanvasAssetKind.PHOTO) cacheAsset(id, stored.bytes.toByteArray())
        } else if (id !in requestedAssets) {
            hostEndpoint?.let {
                if (automaticPhoto && automaticPhotoRequests.size >= MAX_AUTOMATIC_PHOTO_REQUESTS) return
                require(requestedAssets.size < 256) { "Too many requested assets." }
                requestedAssets += id
                if (automaticPhoto) automaticPhotoRequests += id
                try {
                    send(it, CanvasAssetRequest(activityId, id))
                } catch (error: Exception) {
                    requestedAssets.remove(id)
                    automaticPhotoRequests.remove(id)
                    throw error
                }
            }
        }
    }

    private fun cacheAsset(id: String, bytes: ByteArray) {
        require(bytes.size <= 2 * 1024 * 1024) { "The media asset is too large." }
        val cache = mutable.value.assets.toMutableMap().apply { remove(id) }
        while (cache.isNotEmpty() && (cache.size >= MAX_CACHED_ASSETS || cache.values.sumOf { it.size.toLong() } + bytes.size > MAX_CACHED_BYTES)) cache.remove(cache.keys.first())
        cache[id] = bytes.copyOf()
        mutable.value = mutable.value.copy(assets = cache.toMap())
    }

    /** Network caller has already checked profile identity; this independently checks activity admission. */
    suspend fun receive(endpoint: String, packet: CanvasWireMessage) = mutex.withLock {
        require(packet.activityId == activityId && isAllowed(endpoint)) { "Accept an invitation before accessing this canvas." }
        when (packet) {
            is CanvasOperationRequest -> {
                require(host != null) { "Only a canvas host accepts edits." }
                val operation = CanvasDocumentCodec.decodeOperation(packet.operation)
                try {
                    apply(operation, members.getValue(endpoint).id)
                } catch (error: Exception) {
                    if (error is CancellationException) throw error
                    send(endpoint, CanvasErrorResponse(activityId, operation.id, error.message?.take(180) ?: "This edit could not be applied."))
                }
            }

            is CanvasSnapshotRequest -> {
                require(host != null)
                if (packet.gameId == null) {
                    snapshot(endpoint)
                    publishGames(endpoint)
                } else {
                    val game = games.getValue(packet.gameId)
                    sendGameProjection(endpoint, projection(game, members.getValue(endpoint).id))
                    queueGameDocument(endpoint, gameHosts.getValue(game.id).document, game.turnIndex)
                }
            }

            is CanvasGameDeltaResponse -> {
                requireHost(endpoint)
                acceptGameDelta(packet)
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
                    val last = if (packet.gameId == null) previewTimes[actor] else gamePreviewTimes[packet.gameId to actor]
                    if (packet.element != null && last != null && nowMillis() - last < PREVIEW_INTERVAL_MILLIS) return@withLock
                    acceptPreview(actor, packet.element, packet.gameId)
                    val element = if (packet.gameId == null) previewElements[actor] else gamePreviewElements[packet.gameId]?.get(actor)
                    val encoded = element?.let { CanvasInkPreviewCodec.encode(it, packet.gameId ?: activityId) ?: return@withLock }
                    broadcast(CanvasPreviewResponse(activityId, actor, encoded, packet.gameId), except = endpoint)
                } catch (error: IllegalArgumentException) {
                    send(endpoint, CanvasErrorResponse(activityId, "", error.message?.take(180) ?: "This preview was rejected.", refreshRequired = false))
                }
            }

            is CanvasPreviewResponse -> {
                requireHost(endpoint)
                val currentGame = packet.gameId?.let { mutable.value.games[it] }
                // In-flight transient ink can arrive after the host has advanced the round.
                val currentArtist = packet.gameId == null || currentGame?.let { it.phase == DrawGuessPhase.DRAWING && it.artistId == packet.personId } == true
                if (packet.personId != selfId && currentArtist) acceptPreview(packet.personId, packet.element, packet.gameId)
            }

            is CanvasPresenceRequest -> {
                require(host != null)
                val actor = members.getValue(endpoint).id
                val last = mutable.value.presence.firstOrNull { it.personId == actor }?.seenAtMillis
                if (last != null && nowMillis() - last < PRESENCE_INTERVAL_MILLIS) return@withLock
                acceptPresence(actor, packet)
                broadcast(CanvasPresenceResponse(activityId, actor, packet), except = endpoint)
            }

            is CanvasPresenceResponse -> {
                requireHost(endpoint)
                if (packet.personId != selfId) acceptPresence(packet.personId, packet.presence)
            }

            is CanvasAssetRequest -> {
                if (packet.assetId in mutable.value.document.assetIds) {
                    val asset = assets?.get(packet.assetId)?.getOrNull()
                    if (asset != null) {
                        queueAsset(endpoint, asset)
                    } else {
                        require(deferredAssetRequests.size < 256 || endpoint to packet.assetId in deferredAssetRequests) { "Too many pending media requests." }
                        deferredAssetRequests += endpoint to packet.assetId
                    }
                }
            }

            is CanvasBlobResponse -> {
                // Reject guest checkpoints before they can reserve any reassembly memory.
                if (packet.kind != "asset") requireHost(endpoint)
                assembler.accept(endpoint, packet)?.let { completeBlob(endpoint, it) }
            }

            is CanvasGameRequest -> {
                require(host != null)
                try {
                    gameAction(members.getValue(endpoint).id, packet)
                } catch (error: Exception) {
                    if (error is CancellationException) throw error
                    send(endpoint, CanvasErrorResponse(activityId, "", error.message?.take(180) ?: "This game action was rejected.", refreshRequired = false))
                }
            }

            is CanvasGameResponse -> {
                requireHost(endpoint)
                acceptGameProjection(CanvasDocumentCodec.decodeProjection(packet.projection))
            }
        }
    }

    suspend fun game(action: String, id: String = "", value: String = "") = mutex.withLock {
        val request = CanvasGameRequest(activityId, id, action, value)
        if (host != null) {
            try {
                gameAction(selfId, request)
            } catch (error: Exception) {
                if (error is CancellationException) throw error
                mutable.value = mutable.value.copy(error = error.message?.take(180) ?: "This game action was rejected.")
            }
        } else {
            send(requireNotNull(hostEndpoint), request)
        }
    }

    suspend fun disconnected(endpoint: String) = mutex.withLock {
        assembler.forget(endpoint)
        if (host == null && endpoint == hostEndpoint) {
            previewElements.clear()
            previewTimes.clear()
            gamePreviewElements.clear()
            gamePreviewTimes.clear()
            requestedAssets.clear()
            automaticPhotoRequests.clear()
            pendingDeltas.clear()
            mutable.value = mutable.value.copy(ready = false, leases = emptyMap(), previews = emptyList(), gamePreviews = emptyMap(), presence = emptyList())
        }
        val id = members[endpoint]?.id
        deferredAssetRequests.removeAll { it.first == endpoint }
        if (id != null) {
            previewElements.remove(id)
            previewTimes.remove(id)
            gamePreviewElements.values.forEach { it.remove(id) }
            gamePreviewTimes.keys.removeAll { it.second == id }
            mutable.value = mutable.value.copy(previews = previewElements.values.toList(), gamePreviews = gamePreviewElements.mapValues { it.value.values.toList() }, presence = mutable.value.presence.filterNot { it.personId == id })
        }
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
        gameHosts.clear()
        galleries.clear()
        previewElements.clear()
        previewTimes.clear()
        gamePreviewElements.clear()
        gamePreviewTimes.clear()
        lastPreview = null
        lastPresence = null
        lastSentPresence = null
        requestedAssets.clear()
        automaticPhotoRequests.clear()
        deferredAssetRequests.clear()
        localViewport = null
        assetOwners.clear()
        pendingDeltas.clear()
        pendingGameDocuments.clear()
        pendingGameDeltas.clear()
        requestedGameSnapshots.clear()
        sessionEpoch++
        queuedBulkBytes = 0
        while (bulk.tryReceive().isSuccess) Unit
        activityId = ""
        selfId = ""
        mutable.value = if (retainDocument) accepted.copy(ready = false, leases = emptyMap(), canUndo = false, canRedo = false, presence = emptyList(), previews = emptyList(), gamePreviews = emptyMap(), gameCanUndo = emptyMap(), gameCanRedo = emptyMap(), games = accepted.games.mapValues { it.value.copy(secretWord = null) }) else CanvasLiveState()
    }
    fun clearError() {
        mutable.value = mutable.value.copy(error = null)
    }

    private fun reset(id: String, ownerId: String) {
        clearSession()
        activityId = id
        selfId = ownerId
        pendingDeltas.clear()
        assetOwners.clear()
        mutable.value = CanvasLiveState(CanvasDocument(id = id))
    }

    private fun refreshHost() {
        host?.let { authority -> mutable.value = mutable.value.copy(document = authority.document, leases = authority.leases(nowMillis()).associate { it.elementId to it.actorId }, canUndo = authority.canUndo(selfId), canRedo = authority.canRedo(selfId), ready = true, error = null) }
    }

    private suspend fun apply(operation: CanvasOperation, actor: String) {
        val authority = requireNotNull(host)
        val previous = authority.document
        val previousLeases = mutable.value.leases
        val next = authority.apply(operation, actor, nowMillis())
        refreshHost()
        ensurePhotoAssets()
        val ids = members.values.map { it.id } + selfId
        if (next != previous) {
            val previousById = previous.elements.associateBy { it.id }
            val changed = next.elements.filter { it != previousById[it.id] }
            val deleted = previous.elements.map { it.id }.filter { id -> next.elements.none { it.id == id } }
            val encoded = CanvasDocumentCodec.encode(next.copy(elements = changed))
            if (encoded.encodeToByteArray().size > 80 * 1024) {
                members.keys.forEach { snapshot(it) }
            } else {
                broadcast(CanvasDeltaResponse(activityId, operation.id, encoded, deleted, ids.filter(authority::canUndo), ids.filter(authority::canRedo)))
            }
        }
        if (previousLeases != mutable.value.leases) broadcast(CanvasLeaseResponse(activityId, mutable.value.leases))
        ensureTicker()
    }

    private suspend fun acceptDelta(packet: CanvasDeltaResponse) {
        val delta = CanvasDocumentCodec.decode(packet.document)
        require(delta.id == activityId) { "The delta belongs to another huddle." }
        require(packet.deleted.size <= CanvasLimits.MAX_ELEMENTS && packet.deleted.distinct().size == packet.deleted.size && packet.deleted.none { id -> delta.elements.any { it.id == id } }) { "Invalid deleted objects." }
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
        val merged = delta.copy(elements = previous.elements.mapNotNull { old -> if (old.id in packet.deleted) null else changed[old.id] ?: old } + delta.elements.filterNot { it.id in existingIds })
        mutable.value = mutable.value.copy(document = merged, canUndo = selfId in packet.undo, canRedo = selfId in packet.redo, error = null)
        ensurePhotoAssets()
    }

    private suspend fun snapshot(endpoint: String) {
        val doc = requireNotNull(host).document
        val actor = members.getValue(endpoint).id
        val metadata = METADATA_JSON.encodeToString(CanvasSnapshotMetadataResponse(requireNotNull(host).canUndo(actor), requireNotNull(host).canRedo(actor)))
        queue(BulkTransfer(endpoint, activityId, "document", metadata, CanvasDocumentCodec.encode(doc).encodeToByteArray()))
        send(endpoint, CanvasLeaseResponse(activityId, mutable.value.leases))
    }

    private fun queue(transfer: BulkTransfer) {
        check(queuedBulkBytes + transfer.bytes.size <= MAX_QUEUED_BULK_BYTES) { "Canvas transfers are busy. Retry shortly." }
        check(bulk.trySend(transfer.copy(epoch = sessionEpoch)).isSuccess) { "Canvas transfers are busy. Retry shortly." }
        queuedBulkBytes += transfer.bytes.size
    }

    private fun queueAsset(endpoint: String, asset: CanvasAsset) {
        val metadata = buildJsonObject {
            put("id", asset.id)
            put("name", asset.name)
            put("mime", asset.mimeType)
            put("width", asset.width)
            put("height", asset.height)
            put("sha256", asset.sha256)
            put("kind", asset.kind.name)
        }.toString()
        queue(BulkTransfer(endpoint, activityId, "asset", metadata, asset.bytes.toByteArray()))
    }

    private fun serveAssetRequests(asset: CanvasAsset) {
        val waiting = deferredAssetRequests.filter { it.second == asset.id }
        deferredAssetRequests.removeAll(waiting.toSet())
        if (asset.id in mutable.value.document.assetIds) waiting.filter { isAllowed(it.first) }.forEach { queueAsset(it.first, asset) }
    }

    private suspend fun completeBlob(endpoint: String, blob: CanvasBlobAssembler.Completed) {
        when (blob.kind) {
            "document" -> {
                requireHost(endpoint)
                val doc = CanvasDocumentCodec.decode(blob.bytes.decodeToString(throwOnInvalidSequence = true))
                require(doc.id == activityId) { "The document belongs to another huddle." }
                if (doc.revision >= mutable.value.document.revision || !mutable.value.ready) {
                    val metadata = METADATA_JSON.decodeFromString<CanvasSnapshotMetadataResponse>(blob.metadata)
                    mutable.value = mutable.value.copy(document = doc, ready = true, canUndo = metadata.canUndo, canRedo = metadata.canRedo, error = null)
                }
                val queued = pendingDeltas.toList().sortedBy { CanvasDocumentCodec.decode(it.document).revision }
                pendingDeltas.clear()
                queued.forEach { acceptDelta(it) }
                ensurePhotoAssets()
            }

            "asset" -> {
                val metadata = METADATA_JSON.parseToJsonElement(blob.metadata).jsonObject
                val asset = CanvasAsset(metadata.getValue("id").jsonPrimitive.content, metadata.getValue("name").jsonPrimitive.content, metadata.getValue("mime").jsonPrimitive.content, metadata.getValue("width").jsonPrimitive.int, metadata.getValue("height").jsonPrimitive.int, metadata.getValue("sha256").jsonPrimitive.content, blob.bytes.toList(), CanvasAssetKind.valueOf(metadata.getValue("kind").jsonPrimitive.content))
                require(assetOwners.size < 256 || asset.id in assetOwners) { "This huddle has too many media assets." }
                if (host == null) {
                    // A small photo can finish before the element/snapshot that refers to it.
                    // FILEs remain opt-in, regardless of packet ordering.
                    require(asset.kind == CanvasAssetKind.PHOTO || (asset.id in requestedAssets && asset.id !in automaticPhotoRequests && asset.id in mutable.value.document.assetIds)) { "Request this file explicitly before downloading it." }
                }
                val repository = requireNotNull(assets) { "Media storage is unavailable." }
                repository.storeReceived(asset).getOrThrow()
                assetOwners[asset.id] = endpoint
                if ((asset.kind == CanvasAssetKind.PHOTO && asset.id in prioritizedPhotoIds()) || (asset.kind == CanvasAssetKind.FILE && asset.id in requestedAssets)) cacheAsset(asset.id, blob.bytes)
                requestedAssets.remove(asset.id)
                automaticPhotoRequests.remove(asset.id)
                serveAssetRequests(asset)
                ensurePhotoAssets()
            }

            "game_projection" -> {
                requireHost(endpoint)
                acceptGameProjection(CanvasDocumentCodec.decodeProjection(blob.bytes.decodeToString(throwOnInvalidSequence = true)))
            }

            "game_document" -> {
                requireHost(endpoint)
                val doc = CanvasDocumentCodec.decode(blob.bytes.decodeToString(throwOnInvalidSequence = true))
                val metadata = METADATA_JSON.decodeFromString<CanvasGameDocumentMetadataResponse>(blob.metadata)
                require(metadata.gameId == doc.id && metadata.turnIndex in 0..7) { "Invalid round drawing metadata." }
                validateGameDocument(doc)
                val current = mutable.value.games[doc.id]
                if (current != null && metadata.turnIndex < current.turnIndex) return
                if (current == null || metadata.turnIndex > current.turnIndex) {
                    require(pendingGameDocuments.size < 16 || (doc.id to metadata.turnIndex) in pendingGameDocuments) { "Too many pending round drawings." }
                    pendingGameDocuments[doc.id to metadata.turnIndex] = PendingGameDocument(doc, metadata.canUndo, metadata.canRedo)
                } else {
                    val previous = mutable.value.gameDocuments[doc.id]
                    if (previous == null || doc.revision >= previous.revision) mutable.value = mutable.value.copy(gameDocuments = mutable.value.gameDocuments + (doc.id to doc), gameCanUndo = mutable.value.gameCanUndo + (doc.id to metadata.canUndo), gameCanRedo = mutable.value.gameCanRedo + (doc.id to metadata.canRedo))
                    requestedGameSnapshots.remove(doc.id to metadata.turnIndex)
                    drainGameDeltas(doc.id, metadata.turnIndex)
                }
            }
        }
    }

    private fun validatePreviewActor(actor: String, gameId: String?, clearing: Boolean = false) {
        if (gameId == null) return
        val game = if (host != null) games[gameId]?.let { DrawGuessEngine.project(it, actor) } else mutable.value.games[gameId]
        require(game != null && (clearing || (game.phase == DrawGuessPhase.DRAWING && game.artistId == actor))) { "Only the current artist can preview game ink." }
    }

    private fun acceptPreview(actor: String, encoded: String?, gameId: String?) {
        validatePreviewActor(actor, gameId, clearing = encoded == null)
        val elements = if (gameId == null) previewElements else gamePreviewElements.getOrPut(gameId) { mutableMapOf() }
        if (encoded == null) {
            elements.remove(actor)
            if (gameId == null) previewTimes.remove(actor) else gamePreviewTimes.remove(gameId to actor)
        } else {
            require(encoded.encodeToByteArray().size <= 128 * 1024) { "The ink preview is too large." }
            val document = CanvasDocumentCodec.decode(encoded)
            require(document.id == (gameId ?: activityId)) { "The preview belongs to another canvas." }
            val element = document.elements.single()
            require(element.content is CanvasContent.Ink) { "Only ink has a transient drawing preview." }
            elements[actor] = element.copy(authorId = actor)
            if (gameId == null) previewTimes[actor] = nowMillis() else gamePreviewTimes[gameId to actor] = nowMillis()
        }
        mutable.value = mutable.value.copy(previews = previewElements.values.toList(), gamePreviews = gamePreviewElements.mapValues { it.value.values.toList() })
        ensureTicker()
    }

    private fun acceptPresence(actor: String, packet: CanvasPresenceRequest) {
        require(packet.activityId == activityId && (packet.x == null) == (packet.y == null)) { "Invalid canvas presence." }
        val cursor = if (packet.x != null && packet.y != null) CanvasPoint(packet.x, packet.y) else null
        val viewport = CanvasBounds(packet.viewX, packet.viewY, packet.viewWidth, packet.viewHeight)
        val presence = CanvasRemotePresence(actor, cursor, viewport, nowMillis())
        mutable.value = mutable.value.copy(presence = mutable.value.presence.filterNot { it.personId == actor } + presence)
        ensureTicker()
    }

    private suspend fun gameAction(actor: String, packet: CanvasGameRequest) {
        when (packet.action) {
            "create" -> {
                require(actor == selfId && host != null) { "Only the host can create a game." }
                require(games.size < 8) { "This huddle has reached its saved game limit." }
                require(games.values.none { it.phase != DrawGuessPhase.FINISHED }) { "Finish the current game first." }
                val id = uuid4().toString()
                val person = participant(actor)
                val center = packet.value.split(',').mapNotNull { it.toDoubleOrNull() }.takeIf { it.size == 2 } ?: listOf(512.0, 384.0)
                val element = CanvasElement(uuid4().toString(), actor, CanvasBounds(center[0] - 180, center[1] - 120, 360.0, 240.0), CanvasContent.Activity(id))
                apply(CanvasOperation(uuid4().toString(), mutable.value.document.generation, CanvasCommand.Add(element)), actor)
                gameHosts[id] = CanvasHost(selfId, CanvasDocument(id = id), (members.values.map { it.id } + selfId).toSet(), validateDocument = ::validateGameDocument)
                updateGame(DrawGuessEngine.lobby(id, DrawGuessPlayer(person.id, person.name)))
            }

            "join" -> {
                val old = games.getValue(packet.gameId)
                val person = participant(actor)
                updateGame(DrawGuessEngine.join(old, DrawGuessPlayer(person.id, person.name)))
            }

            "start" -> updateGame(DrawGuessEngine.begin(games.getValue(packet.gameId), actor, nowMillis()))

            "guess" -> updateGame(DrawGuessEngine.guess(games.getValue(packet.gameId), actor, packet.value, nowMillis()))

            "advance" -> {
                require(actor == selfId)
                val game = games.getValue(packet.gameId)
                updateGame(DrawGuessEngine.tick(game, maxOf(nowMillis(), game.endsAtMillis)))
            }

            "draw" -> {
                val game = games.getValue(packet.gameId)
                require(game.phase == DrawGuessPhase.DRAWING && game.artistId == actor) { "Only the current artist can draw in this game." }
                val authority = gameHosts.getValue(packet.gameId)
                val op = CanvasDocumentCodec.decodeOperation(packet.value)
                require(op.command !is CanvasCommand.Add || op.command.element.content is CanvasContent.Ink) { "Use the drawing tools for this game." }
                val previous = authority.document
                val next = authority.apply(op, actor, nowMillis())
                mutable.value = mutable.value.copy(gameDocuments = mutable.value.gameDocuments + (packet.gameId to next), gameCanUndo = mutable.value.gameCanUndo + (packet.gameId to authority.canUndo(selfId)), gameCanRedo = mutable.value.gameCanRedo + (packet.gameId to authority.canRedo(selfId)))
                if (next != previous) {
                    val previousById = previous.elements.associateBy { it.id }
                    val changed = next.elements.filter { it != previousById[it.id] }
                    val deleted = previous.elements.map { it.id }.filter { id -> next.elements.none { it.id == id } }
                    val delta = CanvasDocumentCodec.encode(next.copy(elements = changed))
                    if (delta.encodeToByteArray().size > 80 * 1024) {
                        members.keys.forEach { queueGameDocument(it, next, game.turnIndex) }
                    } else {
                        val actors = members.values.map { it.id } + selfId
                        broadcast(CanvasGameDeltaResponse(activityId, packet.gameId, game.turnIndex, delta, deleted, actors.filter(authority::canUndo), actors.filter(authority::canRedo)))
                    }
                }
            }

            "leave" -> Unit

            // Leaving the focused game view does not end the shared room or publish private data.
            else -> error("Unsupported game action.")
        }
    }

    private suspend fun updateGame(next: DrawGuessState) {
        val previous = games[next.id]
        val completedRound = previous?.phase == DrawGuessPhase.DRAWING && (previous.turnIndex != next.turnIndex || next.phase == DrawGuessPhase.FINISHED)
        if (completedRound) {
            val rounds = galleries[next.id].orEmpty()
            if (rounds.none { it.roundIndex == previous.turnIndex }) {
                val document = gameHosts.getValue(next.id).document
                validateGameDocument(document)
                galleries[next.id] = rounds + DrawGuessRoundGallery(previous.turnIndex, previous.artistId, previous.word, document)
            }
        }
        if (previous != null && previous.turnIndex != next.turnIndex) {
            val document = CanvasDocument(id = next.id)
            gameHosts[next.id] = CanvasHost(selfId, document, (members.values.map { it.id } + selfId).toSet(), validateDocument = ::validateGameDocument)
            mutable.value = mutable.value.copy(gameDocuments = mutable.value.gameDocuments + (next.id to document))
            members.keys.forEach { queueGameDocument(it, document, next.turnIndex) }
        }
        games[next.id] = next
        if (previous?.turnIndex != next.turnIndex || next.phase != DrawGuessPhase.DRAWING) clearGamePreviews(next.id)
        ensureTicker()
        acceptGameProjection(projection(next, selfId))
        members.forEach { (endpoint, person) -> sendGameProjection(endpoint, projection(next, person.id)) }
    }

    private fun projection(game: DrawGuessState, actor: String): DrawGuessProjection = DrawGuessEngine.project(game, actor).copy(gallery = galleries[game.id].orEmpty())

    private suspend fun sendGameProjection(endpoint: String, projection: DrawGuessProjection) {
        val encoded = CanvasDocumentCodec.encodeProjection(projection)
        if (encoded.encodeToByteArray().size > 80 * 1024) {
            queue(BulkTransfer(endpoint, activityId, "game_projection", "{}", encoded.encodeToByteArray()))
        } else {
            send(endpoint, CanvasGameResponse(activityId, encoded))
        }
    }

    private suspend fun acceptGameProjection(projection: DrawGuessProjection) {
        require(projection.id in mutable.value.games || mutable.value.games.size < 8) { "Too many shared games." }
        require(projection.secretWord == null || (projection.artistId == selfId && projection.phase == DrawGuessPhase.DRAWING)) { "A guesser must not receive the private word." }
        require(projection.gallery.size <= 8 && projection.gallery.all { it.roundIndex < projection.turnIndex || projection.phase == DrawGuessPhase.FINISHED }) { "Only finished rounds belong in the gallery." }
        projection.gallery.forEach { validateGameDocument(it.document) }
        val previous = mutable.value.games[projection.id]
        if (previous != null && (projection.turnIndex < previous.turnIndex || (previous.phase == DrawGuessPhase.FINISHED && projection.phase != DrawGuessPhase.FINISHED))) return
        if (previous?.turnIndex != projection.turnIndex || projection.phase != DrawGuessPhase.DRAWING) clearGamePreviews(projection.id)
        var documents = if (previous != null && previous.turnIndex != projection.turnIndex) mutable.value.gameDocuments + (projection.id to CanvasDocument(id = projection.id)) else mutable.value.gameDocuments
        val pending = pendingGameDocuments.remove(projection.id to projection.turnIndex)
        pending?.let { documents = documents + (projection.id to it.document) }
        pendingGameDocuments.keys.removeAll { it.first == projection.id && it.second < projection.turnIndex }
        pendingGameDeltas.removeAll { it.gameId == projection.id && it.turnIndex < projection.turnIndex }
        requestedGameSnapshots.removeAll { it.first == projection.id && it.second < projection.turnIndex }
        val stillDrawing = projection.phase == DrawGuessPhase.DRAWING
        val undo = if (pending != null) pending.canUndo else mutable.value.gameCanUndo[projection.id] == true && previous?.turnIndex == projection.turnIndex
        val redo = if (pending != null) pending.canRedo else mutable.value.gameCanRedo[projection.id] == true && previous?.turnIndex == projection.turnIndex
        mutable.value = mutable.value.copy(games = mutable.value.games + (projection.id to projection), gameDocuments = documents, gameCanUndo = mutable.value.gameCanUndo + (projection.id to (stillDrawing && undo)), gameCanRedo = mutable.value.gameCanRedo + (projection.id to (stillDrawing && redo)))
        drainGameDeltas(projection.id, projection.turnIndex)
    }

    private fun clearGamePreviews(id: String) {
        gamePreviewElements.remove(id)
        gamePreviewTimes.keys.removeAll { it.first == id }
        mutable.value = mutable.value.copy(gamePreviews = mutable.value.gamePreviews - id)
    }

    private fun validateGameDocument(document: CanvasDocument) {
        require(document.elements.all { it.content is CanvasContent.Ink }) { "Use ink in the drawing game." }
        require(CanvasDocumentCodec.encode(document).encodeToByteArray().size <= 128 * 1024) { "This round's drawing is full." }
    }

    private suspend fun publishGames(endpoint: String) {
        val actor = members.getValue(endpoint).id
        games.values.forEach { game ->
            sendGameProjection(endpoint, projection(game, actor))
            gameHosts[game.id]?.let { queueGameDocument(endpoint, it.document, game.turnIndex) }
        }
    }

    private fun queueGameDocument(endpoint: String, document: CanvasDocument, turnIndex: Int) {
        val actor = members.getValue(endpoint).id
        val authority = gameHosts.getValue(document.id)
        val canEdit = games[document.id]?.let { it.phase == DrawGuessPhase.DRAWING && it.artistId == actor } == true
        val metadata = METADATA_JSON.encodeToString(CanvasGameDocumentMetadataResponse(document.id, turnIndex, canEdit && authority.canUndo(actor), canEdit && authority.canRedo(actor)))
        queue(BulkTransfer(endpoint, activityId, "game_document", metadata, CanvasDocumentCodec.encode(document).encodeToByteArray()))
    }

    private suspend fun acceptGameDelta(packet: CanvasGameDeltaResponse) {
        require(packet.turnIndex in 0..7 && packet.undo.size <= 8 && packet.redo.size <= 8) { "Invalid game delta metadata." }
        val delta = CanvasDocumentCodec.decode(packet.document)
        require(delta.id == packet.gameId) { "The drawing belongs to another game." }
        validateGameDocument(delta)
        val game = mutable.value.games[packet.gameId]
        if (game != null && packet.turnIndex < game.turnIndex) return
        val previous = mutable.value.gameDocuments[packet.gameId] ?: CanvasDocument(id = packet.gameId)
        if (game == null || packet.turnIndex != game.turnIndex || delta.revision > previous.revision + 1) {
            if (pendingGameDeltas.none { it.gameId == packet.gameId && it.turnIndex == packet.turnIndex && it.document == packet.document }) {
                require(pendingGameDeltas.size < 64) { "Too many pending game drawing updates." }
                pendingGameDeltas += packet
            }
            if (game != null && requestedGameSnapshots.add(packet.gameId to packet.turnIndex)) send(requireNotNull(hostEndpoint), CanvasSnapshotRequest(activityId, packet.gameId))
            return
        }
        if (delta.revision <= previous.revision) return
        require(packet.deleted.size <= CanvasLimits.MAX_ELEMENTS && packet.deleted.distinct().size == packet.deleted.size && packet.deleted.none { id -> delta.elements.any { it.id == id } }) { "Invalid deleted game ink." }
        val changed = delta.elements.associateBy { it.id }
        val existing = previous.elements.map { it.id }.toSet()
        val merged = delta.copy(elements = previous.elements.mapNotNull { old -> if (old.id in packet.deleted) null else changed[old.id] ?: old } + delta.elements.filterNot { it.id in existing })
        validateGameDocument(merged)
        mutable.value = mutable.value.copy(gameDocuments = mutable.value.gameDocuments + (packet.gameId to merged), gameCanUndo = mutable.value.gameCanUndo + (packet.gameId to (selfId in packet.undo)), gameCanRedo = mutable.value.gameCanRedo + (packet.gameId to (selfId in packet.redo)))
    }

    private suspend fun drainGameDeltas(id: String, turn: Int) {
        val queued = pendingGameDeltas.filter { it.gameId == id && it.turnIndex == turn }.sortedBy { CanvasDocumentCodec.decode(it.document).revision }
        pendingGameDeltas.removeAll { it.gameId == id && it.turnIndex == turn }
        queued.forEach { acceptGameDelta(it) }
    }

    private data class PendingGameDocument(val document: CanvasDocument, val canUndo: Boolean, val canRedo: Boolean)

    private fun participant(actor: String): Participant = if (actor == selfId) owner else members.values.first { it.id == actor }
    private fun isAllowed(endpoint: String): Boolean = if (host != null) endpoint in members else endpoint == hostEndpoint
    private fun requireHost(endpoint: String) {
        require(host == null && endpoint == hostEndpoint) { "Only the admitted host can update this canvas." }
    }
    private suspend fun broadcast(packet: CanvasWireMessage, except: String? = null) {
        for (endpoint in members.keys.filter { it != except }) send(endpoint, packet)
    }
    private data class BulkTransfer(val endpoint: String, val activityId: String, val kind: String, val metadata: String, val bytes: ByteArray, val epoch: Long = 0)

    companion object {
        internal const val PREVIEW_INTERVAL_MILLIS = 200L
        private const val PRESENCE_INTERVAL_MILLIS = 500L
        private const val MAX_CACHED_ASSETS = 32
        private const val MAX_AUTOMATIC_PHOTO_REQUESTS = 2
        private const val MAX_CACHED_BYTES = 8L * 1024 * 1024
        private const val MAX_QUEUED_BULK_BYTES = 64L * 1024 * 1024

        @OptIn(ExperimentalSerializationApi::class)
        private val METADATA_JSON = Json {
            ignoreUnknownKeys = false
            exceptionsWithDebugInfo = false
        }
    }
}

@Serializable
private data class CanvasSnapshotMetadataResponse(
    @SerialName("can_undo") val canUndo: Boolean = false,
    @SerialName("can_redo") val canRedo: Boolean = false,
)

@Serializable
private data class CanvasGameDocumentMetadataResponse(
    @SerialName("game_id") val gameId: String,
    @SerialName("turn_index") val turnIndex: Int,
    @SerialName("can_undo") val canUndo: Boolean = false,
    @SerialName("can_redo") val canRedo: Boolean = false,
)
