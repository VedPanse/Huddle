package com.kotlinfoundation.koko.data.source.nearby

import com.benasher44.uuid.uuid4
import com.kotlinfoundation.koko.data.repository.CanvasAssetRepository
import com.kotlinfoundation.koko.data.repository.CanvasHuddleLineageRepository
import com.kotlinfoundation.koko.data.repository.CanvasTransferCheckpointRepository
import com.kotlinfoundation.koko.data.source.local.canvas.CanvasDocumentCodec
import com.kotlinfoundation.koko.domain.canvas.CanvasHost
import com.kotlinfoundation.koko.domain.model.CanvasAsset
import com.kotlinfoundation.koko.domain.model.CanvasHuddleAncestor
import com.kotlinfoundation.koko.domain.model.CanvasHuddleLineage
import com.kotlinfoundation.koko.domain.model.canvas.CanvasBounds
import com.kotlinfoundation.koko.domain.model.canvas.CanvasCommand
import com.kotlinfoundation.koko.domain.model.canvas.CanvasConnectFour
import com.kotlinfoundation.koko.domain.model.canvas.CanvasContent
import com.kotlinfoundation.koko.domain.model.canvas.CanvasDocument
import com.kotlinfoundation.koko.domain.model.canvas.CanvasElement
import com.kotlinfoundation.koko.domain.model.canvas.CanvasInkEmission
import com.kotlinfoundation.koko.domain.model.canvas.CanvasInkPhase
import com.kotlinfoundation.koko.domain.model.canvas.CanvasOperation
import com.kotlinfoundation.koko.domain.model.canvas.CanvasOperationReceipt
import com.kotlinfoundation.koko.domain.model.canvas.CanvasPoint
import com.kotlinfoundation.koko.domain.model.canvas.CanvasReplicatedEdit
import com.kotlinfoundation.koko.domain.model.drawing.Participant
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlin.time.Clock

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
    checkpoints: CanvasTransferCheckpointRepository? = null,
    lineageRepository: CanvasHuddleLineageRepository? = null,
    private val sendDelivered: suspend (String, CanvasWireMessage) -> Unit = send,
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
    private var clientConnectionId = 0L
    private var host: CanvasHost? = null
    private var members: Map<String, Participant> = emptyMap()
    private val assembler = CanvasBlobAssembler(nowMillis)
    private val receipts = CanvasOperationReceipts()
    private val feedback = CanvasOperationFeedback(mutable)
    private var sessionEpoch = 0L
    private var documentReady = true
    private var recoveryFrozen = false
    private val inkSession = CanvasInkSession()
    private val textMessages = CanvasTextMessages(mutable, ::context, inkSession, send)
    private data class RelayInk(val endpoint: String, val packet: CanvasPreviewResponse)
    private val relays = linkedMapOf<Pair<String, String?>, CanvasInkCadence<RelayInk>>()
    private var legacyGesture: CanvasInkEmission? = null
    private var legacyOrdinal = 0L
    private val transients = CanvasRoomTransients(mutable, ::context, nowMillis, ::validatePreviewActor, ::ensureTicker)
    private val submittedInk = CanvasSubmittedInkRelay(::context, { host }, inkSession, transients, send)
    private val media = CanvasRoomMedia(mutable, ::context, assets, send, ::queue, nowMillis, ::ensureTicker, checkpoints)
    private val lineage = CanvasLineageSync(lineageRepository, ::context, ::acceptSnapshot)
    private val games: CanvasRoomGames =
        CanvasRoomGames(
            state = mutable,
            context = ::context,
            nowMillis = nowMillis,
            send = send,
            queue = ::queue,
            applyCanvas = { operation, actor, completed ->
                if (commits.enabled) {
                    commits.enqueue(operation, actor, afterCommit = completed)
                } else {
                    apply(operation, actor)
                    completed()
                }
            },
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
            deferOperation = { endpoint, operation, actor, acknowledgement ->
                if (commits.enabled) {
                    enqueueEdit(operation, actor, endpoint, acknowledgement)
                    true
                } else {
                    false
                }
            },
            rejectOperation = feedback::reject,
            validateInkScope = { endpoint, actor, ink -> inkSession.valid(context(), endpoint, actor, ink) },
            relayInk = ::relayInk,
            receiveSubmittedInk = { endpoint, packet, scope ->
                if (!scope.origin || mutable.value.ready) submittedInk.receive(endpoint, packet, scope)
            },
            confirmInkSupport = { endpoint, stream, messaging ->
                inkSession.confirmSupport(endpoint, stream, messaging)
                textMessages.refreshAvailability()
            },
            messages = textMessages,
            withdrawInk = submittedInk::withdraw,
        ) { acknowledgement -> receipts.complete(acknowledgement) }

    private val commits: CanvasReplicatedCommits =
        CanvasReplicatedCommits(
            scope = scope,
            mutex = mutex,
            read = {
                CanvasReplicationContext(
                    context(),
                    sessionEpoch,
                    host,
                    mutable.value.document,
                    mutable.value.leases,
                    mutable.value.ready,
                    recoveryFrozen,
                )
            },
            publishHost = { authority ->
                host = authority
                refreshHost()
            },
            publishAccepted = ::publishAccepted,
            send = send,
            cancelCreation = games::cancelCreation,
            reportError = { message -> mutable.update { it.copy(error = message) } },
            ensureTicker = ::ensureTicker,
            nowMillis = nowMillis,
            rejectLocal = feedback::reject,
            withdrawInk = submittedInk::withdraw,
        )

    private val bulk =
        CanvasRoomBulkSender(
            scope = scope,
            mutex = mutex,
            epoch = { sessionEpoch },
            allowed = { transfer ->
                isAllowed(transfer.endpoint) && activityId == transfer.activityId && sessionEpoch == transfer.epoch &&
                    media.files.canSend(transfer)
            },
            send = sendDelivered,
            reportError = { message -> mutable.update { it.copy(error = message) } },
        )

    private val documents: CanvasRoomDocuments =
        CanvasRoomDocuments(
            mutable = mutable,
            read = { CanvasDocumentContext(context(), host, documentReady, lineage.ready && !recoveryFrozen && !commits.paused) },
            setDocumentReady = { documentReady = it },
            receipts = receipts,
            feedback = feedback,
            lineage = lineage,
            games = games,
            media = media,
            requireHost = ::requireHost,
            queue = ::queue,
            send = send,
            broadcast = { packet -> broadcast(packet) },
            inkMetadata = inkSession::metadata,
            acceptInk = { metadata ->
                if (inkSession.accept(metadata)) {
                    transients.clearInk()
                    mutable.value = mutable.value.copy(messages = emptyList(), messagingAvailable = false)
                }
            },
        )

    private val maintenance: CanvasRoomMaintenance =
        CanvasRoomMaintenance(
            scope = scope,
            mutex = mutex,
            read = { CanvasMaintenanceContext(context(), host, lineage.ready && !recoveryFrozen && !commits.paused) },
            markDocumentReady = { documentReady = true },
            state = mutable,
            transients = transients,
            media = media,
            games = games,
            broadcast = { packet -> broadcast(packet) },
            nowMillis = nowMillis,
        )

    /** Installs the durable write lane before native discovery starts. Protocol acknowledgements never hold either session lock. */
    internal fun configureCommitReplication(
        replicate: suspend (CanvasReplicatedEdit) -> Unit,
    ) = configureCommitPublication { edit, publish ->
            replicate(edit)
            publish()
        }

    /** Native recovery owns replication and canonical publication as one serialized authority transition. */
    internal fun configureCommitPublication(
        publication: suspend (CanvasReplicatedEdit, suspend () -> CanvasOperationReceipt) -> CanvasOperationReceipt,
    ) {
        commits.configure(publication)
        recoveryFrozen = true
        mutable.value = mutable.value.copy(ready = false)
    }

    /** Recovery can pause intentions without preventing newer authoritative checkpoints from being received. */
    internal suspend fun setRecoveryReady(
        ready: Boolean,
        message: String? = null,
    ) = mutex.withLock {
        val wasReady = mutable.value.ready
        recoveryFrozen = !ready
        mutable.value = mutable.value.copy(ready = documentReady && lineage.ready && ready && !commits.paused, recoveryMessage = message)
        if (!wasReady && mutable.value.ready) media.files.synchronize(freshSnapshot = true)
    }

    /** Call outside the admission lock: queued values must finish their quorum rounds before membership changes. */
    internal suspend fun pauseRecoveryAndDrain() {
        mutex.withLock {
            commits.paused = true
            mutable.value = mutable.value.copy(ready = false)
        }
        commits.queue.drain()
    }

    internal suspend fun resumeRecovery() =
        mutex.withLock {
            val wasReady = mutable.value.ready
            commits.paused = false
            recoveryFrozen = false
            mutable.value = mutable.value.copy(ready = documentReady && lineage.ready, recoveryMessage = null)
            if (!wasReady && mutable.value.ready) media.files.synchronize(freshSnapshot = true)
        }

    /** Archive provenance is loaded from durable accepted work before this target can be published. */
    internal suspend fun finalizeHostedLineage(source: CanvasDocument?) =
        mutex.withLock {
            val document = requireNotNull(host).document
            val prepared = lineage.prepare(source, activityId, selfId, selfId)
            lineage.installHost(document, prepared)
            refreshHost()
        }

    private fun context(): CanvasRoomContext =
        CanvasRoomContext(
            activityId,
            selfId,
            owner,
            members,
            hostEndpoint,
            host != null,
            hostProfileId,
            mutable.value.document.generation,
            lineage.ancestorDocumentIds,
        )

    private fun ensureTicker() {
        maintenance.ensure()
    }

    /** Starts/reconfigures a host session using only peers admitted by the invitation layer. */
    suspend fun configureHost(
        id: String,
        owner: Participant,
        admitted: Map<String, Participant>,
        initial: CanvasDocument,
        connectionIds: Map<String, Long> = emptyMap(),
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
        inkSession.host(admitted, connectionIds).forEach {
            submittedInk.withdrawActor(it)
            transients.disconnected(it, hostDisconnected = false)
        }
        mutable.value = mutable.value.copy(wasShared = mutable.value.wasShared || admitted.isNotEmpty())
        textMessages.refreshAvailability()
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
        connectionId: Long = 0L,
    ) = mutex.withLock {
        if (activityId != id || host != null) {
            reset(id, ownId)
            documentReady = false
            mutable.value = CanvasLiveState(initial.copy(id = id), ready = false, wasShared = true)
        }
        val changedHost = hostEndpoint != endpoint || this.hostProfileId != hostProfileId || clientConnectionId != connectionId
        if (changedHost) {
            inkSession.clear()
            transients.clearInk()
            feedback.clear()
            lineage.reset()
            documentReady = false
            mutable.value = mutable.value.copy(ready = false, messages = emptyList(), messagingAvailable = false)
        }
        hostEndpoint = endpoint
        this.hostProfileId = hostProfileId
        clientConnectionId = connectionId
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

    /** A learnt checkpoint can supply exact ink while the ordinary canvas delta is still in flight. */
    internal suspend fun refineSubmittedInk(document: CanvasDocument) = mutex.withLock {
        if (hostEndpoint != null) transients.refineSubmittedInk(document)
    }

    suspend fun requestSnapshot() = mutex.withLock { hostEndpoint?.let { send(it, CanvasSnapshotRequest(activityId)) } }

    suspend fun submit(
        command: CanvasCommand,
        intentId: String? = null,
    ) = mutex.withLock { feedback.submit(command, intentId, context(), ::apply, submittedInk::sendOperation) }

    /** Returns a confirmation handle; its receipt must be awaited outside both session mutexes. */
    internal suspend fun beginConfirmed(command: CanvasCommand): CanvasPendingOperation =
        mutex.withLock {
            check(activityId.isNotEmpty() && mutable.value.ready) { "Refresh the canvas before editing." }
            val operation = CanvasOperation(uuid4().toString(), mutable.value.document.generation, command)
            if (host != null) {
                if (commits.enabled) return@withLock enqueueEdit(operation, selfId)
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
                    submittedInk.sendOperation(requireNotNull(hostEndpoint), operation, true)
                    CanvasPendingOperation(operation.id, receipt)
                } catch (error: Exception) {
                    receipts.forget(operation.id)
                    throw error
                }
            }
        }

    internal suspend fun forgetConfirmed(operationId: String) =
        mutex.withLock {
            receipts.forget(operationId)
            commits.queue.forgetReceipt(operationId)
        }

    /** Waits only for intentions already queued; future peer traffic cannot indefinitely delay this caller's flush. */
    internal suspend fun awaitReplicatedEdits() {
        if (commits.enabled) commits.queue.awaitCurrent()
    }

    suspend fun restore(document: CanvasDocument) =
        mutex.withLock {
            val authority = requireNotNull(host) { "Only the host can open a document in this huddle." }
            require(authority.document.elements.isEmpty()) { "Start a new huddle before opening a saved copy." }
            val restored = document.withFreshWidgetGames()
            restoredLobbyIds(restored)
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
        val previous = legacyGesture
        if (element == null && previous == null) return@withLock
        val fresh = element != null && previous?.gestureId != element.id
        if (fresh) legacyOrdinal++
        val document = if (gameId == null) mutable.value.document else mutable.value.gameDocuments[gameId] ?: return@withLock
        val emission = CanvasInkEmission(
            document.id, document.generation,
            element?.id ?: requireNotNull(previous).gestureId, if (fresh) legacyOrdinal else requireNotNull(previous).gestureOrdinal,
            if (fresh) 1 else requireNotNull(previous).sequence + 1,
            if (element == null) CanvasInkPhase.CANCELLED else CanvasInkPhase.UPDATE, element, gameId,
            gameId?.let { mutable.value.games[it]?.turnNumber },
        )
        legacyGesture = emission.takeIf { element != null }
        emitInk(emission)
    }

    /** The runtime's leading/trailing cadence owns sampling; terminal fences bypass its replaceable update slot. */
    suspend fun preview(emission: CanvasInkEmission) = mutex.withLock { emitInk(emission) }

    private suspend fun emitInk(emission: CanvasInkEmission) {
        if (activityId.isEmpty()) return
        val document = if (emission.gameId == null) mutable.value.document else mutable.value.gameDocuments[emission.gameId] ?: return
        if (emission.documentId != document.id || emission.generation != document.generation ||
            emission.gameId?.let { mutable.value.games[it]?.turnNumber != emission.turnIndex } == true) return
        validatePreviewActor(selfId, emission.gameId, clearing = emission.phase != CanvasInkPhase.UPDATE)
        val ink = inkSession.envelope(emission) ?: return
        require(emission.element == null || emission.element.content is CanvasContent.Ink) { "Only ink has a transient preview." }
        val encoded = emission.element?.let { CanvasInkPreviewCodec.encode(it, emission.documentId) }
        val sample = CanvasPreviewResponse(activityId, selfId, encoded, emission.gameId, ink)
        val response = if ((emission.element == null || encoded != null) && NearbyProtocol.encode(sample).size <= CanvasInkPreviewCodec.MAX_BYTES) {
            sample
        } else {
            val finish = ink.finishSequence ?: return
            sample.copy(element = null, ink = ink.copy(phase = "finished", sequence = finish, finishSequence = null))
        }
        if (response.element != null) transients.noteLocalInk()
        if (host != null) broadcast(response)
        else hostEndpoint?.let { send(it, CanvasPreviewRequest(activityId, response.element, emission.gameId, response.ink)) }
    }

    private fun relayInk(except: String, packet: CanvasPreviewResponse) {
        val key = packet.personId to packet.gameId
        val ink = packet.ink ?: return
        if (key !in relays && relays.size >= MAX_INK_RELAYS) relays.remove(relays.keys.first())?.close()
        val cadence = relays.getOrPut(key) {
            CanvasInkCadence(
                scope,
                nowMillis,
                sameGesture = { a, b -> a.endpoint == b.endpoint && requireNotNull(a.packet.ink).sameGesture(requireNotNull(b.packet.ink)) },
                seal = { sample, finish ->
                    (finish.packet.withFinishedOutline(sample.packet) as? CanvasPreviewResponse)?.let { finish.copy(packet = it) }
                },
            ) { (source, latest) -> mutex.withLock { if (outgoingInkCurrent(latest)) broadcast(latest, source) } }
        }
        val value = RelayInk(except, packet)
        if (ink.phase == "update") cadence.update(value) else cadence.finish(value, cancelled = ink.phase == "cancelled")
    }

    internal fun outgoingInkCurrent(packet: CanvasWireMessage, endpoint: String? = null): Boolean {
        val submitted = (packet as? CanvasOperationRequest)?.submittedInk
        if (submitted != null) {
            val document = mutable.value.document
            val stream = if (submitted.origin && endpoint != null && endpoint == hostEndpoint) {
                inkSession.clientSubmissionStream()
            } else {
                endpoint?.let(inkSession::submissionStream)
            }
            return submitted.streamId == stream && document.id == submitted.documentId && document.generation == submitted.generation
        }
        if (!inkSession.outgoingCurrent(packet, selfId)) return false
        val (ink, game) = when (packet) {
            is CanvasPreviewRequest -> packet.ink to packet.gameId
            is CanvasPreviewResponse -> packet.ink to packet.gameId
            else -> return true
        }
        val scope = ink?.scope ?: return false
        val state = mutable.value
        val document = if (game == null) state.document else state.gameDocuments[game] ?: return false
        return scope.documentId == document.id && scope.generation == document.generation &&
            (game == null || scope.turnIndex == state.games[game]?.turnNumber)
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

    /** Explicit departure/revocation retires durable consent; ordinary shutdown only clears memory. */
    internal suspend fun revokeFilePersistence() = mutex.withLock { media.files.revokePersistence() }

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
            restoredLobbyIds(document)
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
        val prepared = lineage.prepare(document, id, person.id, person.id)
        val initial = document.copy(id = id).withFreshWidgetGames()
        installReplacementHost(id, person, admitted, initial, prepared)
    }

    private suspend fun installReplacementHost(
        id: String,
        person: Participant,
        admitted: Map<String, Participant>,
        initial: CanvasDocument,
        prepared: CanvasHuddleLineage?,
    ) {
        val missingFiles = media.missingStoredFiles(initial)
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
        mutable.value = mutable.value.copy(wasShared = true)
        lineage.installHost(initial, prepared)
        media.restored(missingFiles)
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
        inkSession.host(admitted, emptyMap())
    }

    /** Crash recovery retains canonical cards even when their original owner held the only attachment bytes. */
    internal suspend fun activateRecoveredHost(
        id: String,
        person: Participant,
        admitted: Map<String, Participant>,
        document: CanvasDocument,
        sourceDocument: CanvasDocument,
        ancestors: List<CanvasHuddleAncestor>,
    ) = mutex.withLock {
        require(document.id == id && sourceDocument.id != id) { "Recovery must install its exact new authority checkpoint." }
        val prepared = lineage.prepare(sourceDocument, id, person.id, person.id)
        require(prepared == null || prepared.ancestors == ancestors) {
            "The committed recovery ancestry does not match its source archive."
        }
        installReplacementHost(id, person, admitted, document, prepared)
    }

    /** Profile identity is already checked by the caller; this independently enforces activity admission. */
    suspend fun receive(
        endpoint: String,
        packet: CanvasWireMessage,
    ) = mutex.withLock {
        require(packet.activityId == activityId && isAllowed(endpoint)) { "Accept an invitation before accessing this canvas." }
        val previousGames = mutable.value.gameDocuments
        packet.dispatchCanvasFrames { receiver.receive(endpoint, it) }
        transients.synchronizeGames(previousGames)
    }

    suspend fun sendTextMessage(expectedActivityId: String, text: String) =
        mutex.withLock { textMessages.submit(expectedActivityId, text) }

    suspend fun game(
        action: String,
        id: String = "",
        value: String = "",
    ) = mutex.withLock {
        check(mutable.value.ready) { "Wait for the huddle's recovery quorum before playing." }
        val request = CanvasGameRequest(activityId, id, action, value)
        if (host != null) {
            // Canonical relay boundary maps any rejected operation/transfer to existing error state; cancellation is rethrown.
            @Suppress("TooGenericExceptionCaught")
            try {
                val previousGames = mutable.value.gameDocuments
                games.action(selfId, request)
                transients.synchronizeGames(previousGames)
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
        members[endpoint]?.id?.let { actor ->
            submittedInk.withdrawActor(actor)
            relays.keys.filter { it.first == actor }.forEach { relays.remove(it)?.close() }
        }
        if (hostDisconnected) {
            inkSession.clear()
            receipts.clear()
            mutable.value = mutable.value.copy(messages = emptyList(), messagingAvailable = false)
        } else if (host != null) {
            inkSession.forget(endpoint)
            textMessages.refreshAvailability()
        }
        transients.disconnected(members[endpoint]?.id, hostDisconnected)
        if (hostDisconnected) documents.clear()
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
        feedback.clear()
        val accepted = mutable.value
        commits.queue.invalidate()
        lineage.reset()
        commits.paused = false
        documentReady = false
        recoveryFrozen = commits.enabled
        maintenance.clear()
        host = null
        hostEndpoint = null
        hostProfileId = null
        members = emptyMap()
        assembler.clear()
        receipts.clear()
        games.clear()
        media.clear()
        transients.clear()
        inkSession.clear()
        relays.values.forEach { it.close() }
        relays.clear()
        legacyGesture = null
        legacyOrdinal = 0
        documents.clear()
        sessionEpoch++
        bulk.clear()
        activityId = ""
        selfId = ""
        mutable.value =
            if (retainDocument) {
                accepted.copy(
                    ready = false,
                    leases = emptyMap(),
                    messages = emptyList(),
                    messagingAvailable = false,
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
        documents.clear()
        documentReady = false
        mutable.value = CanvasLiveState(CanvasDocument(id = id), ready = false)
    }

    private fun refreshHost() {
        maintenance.refreshHost()
    }

    private suspend fun apply(
        operation: CanvasOperation,
        actor: String,
    ) {
        if (commits.enabled) {
            enqueueEdit(operation, actor)
            return
        }
        val authority = requireNotNull(host)
        val previous = authority.document
        val previousLeases = mutable.value.leases
        val next = authority.applyValidated(operation, actor, nowMillis()) { feedback.reject(operation.id, it) }
        refreshHost()
        feedback.accepted(operation.id)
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

    /** Ownership precedes display. The queued request is independently revalidated against its eventual canonical base. */
    private suspend fun enqueueEdit(
        operation: CanvasOperation,
        actor: String,
        endpoint: String? = null,
        acknowledgement: Boolean = false,
    ): CanvasPendingOperation {
        val pending = commits.enqueue(operation, actor, endpoint, acknowledgement)
        submittedInk.submitted(operation, actor)
        return pending
    }

    private suspend fun publishAccepted(
        operation: CanvasOperation,
        previous: CanvasDocument,
        next: CanvasDocument,
        previousLeases: Map<String, String>,
    ) {
        if (operation.command !is CanvasCommand.Add) transients.recordRemovals(previous, next)
        transients.synchronizeCanonical()
        documents.publishAccepted(operation, previous, next, previousLeases)
    }

    private suspend fun acceptDelta(packet: CanvasDeltaResponse) {
        val previous = mutable.value.document
        documents.acceptDelta(packet)
        if (packet.deleted.isNotEmpty()) transients.recordRemovals(previous, mutable.value.document)
        transients.synchronizeCanonical()
    }

    private suspend fun snapshot(endpoint: String) = documents.snapshot(endpoint)

    private fun queue(transfer: CanvasRoomTransfer) {
        bulk.enqueue(transfer)
    }

    private suspend fun completeBlob(
        endpoint: String,
        blob: CanvasBlobAssembler.Completed,
    ) = documents.completeBlob(endpoint, blob)

    private suspend fun acceptSnapshot(
        doc: CanvasDocument,
        metadata: CanvasSnapshotMetadataResponse,
    ) {
        val previous = mutable.value.document
        documents.acceptSnapshot(doc, metadata)
        transients.recordRemovals(previous, mutable.value.document)
        transients.synchronizeCanonical()
        textMessages.refreshAvailability()
        val stream = inkSession.clientSubmissionStream()
        if (stream != null && stream == metadata.inkConnection) {
            submittedInk.confirmSupport(requireNotNull(hostEndpoint), stream)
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
        private const val MAX_INK_RELAYS = 16
    }
}

private const val MAX_REJECTION_LENGTH = 180

/** Resets only in-document game lobbies, preserving monotonic counters and all ordinary canonical objects. */
internal fun CanvasDocument.withFreshWidgetGames(): CanvasDocument {
    val fresh = CanvasConnectFour()
    val restored =
        elements.map { element ->
            val widget = (element.content as? CanvasContent.Widget)?.widget
            if (widget is CanvasConnectFour && widget != fresh) {
                require(element.version < Long.MAX_VALUE) { "This game's version limit prevents restarting it." }
                element.copy(content = CanvasContent.Widget(fresh), version = element.version + 1)
            } else {
                element
            }
        }
    if (restored == elements) return this
    require(revision < Long.MAX_VALUE) { "This canvas has reached its revision limit." }
    return copy(revision = revision + 1, elements = restored)
}
