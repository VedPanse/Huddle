package com.kotlinfoundation.koko.data.repository

import com.benasher44.uuid.uuid4
import com.kotlinfoundation.koko.data.BackgroundExecutor
import com.kotlinfoundation.koko.data.source.local.canvas.CanvasDocumentCodec
import com.kotlinfoundation.koko.data.source.nearby.ActivityAdmissionPendingResponse
import com.kotlinfoundation.koko.data.source.nearby.ActivityAnswerRequest
import com.kotlinfoundation.koko.data.source.nearby.ActivityEndedResponse
import com.kotlinfoundation.koko.data.source.nearby.ActivityHostResponse
import com.kotlinfoundation.koko.data.source.nearby.ActivityInviteRequest
import com.kotlinfoundation.koko.data.source.nearby.ActivityLeaveRequest
import com.kotlinfoundation.koko.data.source.nearby.ActivityPhaseResponse
import com.kotlinfoundation.koko.data.source.nearby.ActivityResumeRequest
import com.kotlinfoundation.koko.data.source.nearby.ActivityStrokeRequest
import com.kotlinfoundation.koko.data.source.nearby.CanvasTextRequest
import com.kotlinfoundation.koko.data.source.nearby.CanvasGameRequest
import com.kotlinfoundation.koko.data.source.nearby.CanvasOperationRequest
import com.kotlinfoundation.koko.data.source.nearby.CanvasPreviewRequest
import com.kotlinfoundation.koko.data.source.nearby.CanvasRoomBridge
import com.kotlinfoundation.koko.data.source.nearby.CanvasWireMessage
import com.kotlinfoundation.koko.data.source.nearby.InvitationCancelledResponse
import com.kotlinfoundation.koko.data.source.nearby.NearbyDiscoveryBlockedException
import com.kotlinfoundation.koko.data.source.nearby.NearbyTransportEvent
import com.kotlinfoundation.koko.data.source.nearby.NearbyCrashRecoveryCodec
import com.kotlinfoundation.koko.data.source.nearby.NearbyHostedActivity
import com.kotlinfoundation.koko.data.source.nearby.NearbyMessage
import com.kotlinfoundation.koko.data.source.nearby.NearbyProtocol
import com.kotlinfoundation.koko.data.source.nearby.NearbyTransport
import com.kotlinfoundation.koko.data.source.nearby.NearbyDiscoveryPhase
import com.kotlinfoundation.koko.data.source.nearby.NearbyCrashRecoveryMessage
import com.kotlinfoundation.koko.data.source.nearby.PublicProfileResponse
import com.kotlinfoundation.koko.data.source.nearby.asResponse
import com.kotlinfoundation.koko.data.source.remote.request.drawing.asRequest
import com.kotlinfoundation.koko.data.source.remote.response.drawing.ParticipantsChangedResponse
import com.kotlinfoundation.koko.data.source.remote.response.drawing.RoomErrorResponse
import com.kotlinfoundation.koko.domain.model.CanvasAsset
import com.kotlinfoundation.koko.domain.model.OrbColor
import com.kotlinfoundation.koko.domain.model.PeerProfile
import com.kotlinfoundation.koko.domain.model.canvas.CanvasBounds
import com.kotlinfoundation.koko.domain.model.canvas.CanvasCommand
import com.kotlinfoundation.koko.domain.model.canvas.CanvasContent
import com.kotlinfoundation.koko.domain.model.canvas.CanvasDocument
import com.kotlinfoundation.koko.domain.model.canvas.CanvasElement
import com.kotlinfoundation.koko.domain.model.canvas.CanvasInkEmission
import com.kotlinfoundation.koko.domain.model.canvas.CanvasInkPhase
import com.kotlinfoundation.koko.domain.model.canvas.CanvasOperation
import com.kotlinfoundation.koko.domain.model.canvas.CanvasPoint
import com.kotlinfoundation.koko.domain.model.drawing.DrawingBoard
import com.kotlinfoundation.koko.domain.model.drawing.DrawingRoomState
import com.kotlinfoundation.koko.domain.model.drawing.DrawingStroke
import com.kotlinfoundation.koko.domain.model.drawing.Participant
import com.kotlinfoundation.koko.domain.model.drawing.RoomConnectionStatus
import com.kotlinfoundation.koko.domain.model.drawing.requireValidDrawingId
import com.kotlinfoundation.koko.domain.model.nearby.NearbyActivityPhase
import com.kotlinfoundation.koko.domain.model.nearby.NearbyCrashRecoveryState
import com.kotlinfoundation.koko.domain.model.nearby.NearbyInvitationStatus
import com.kotlinfoundation.koko.domain.model.nearby.NearbyDiscoveryStatus
import com.kotlinfoundation.koko.domain.model.nearby.NearbyPeopleState
import com.kotlinfoundation.koko.domain.model.nearby.NearbyPerson
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import kotlin.time.TimeSource
import kotlin.time.Duration.Companion.milliseconds

/**
 * Exchanges public nearby profiles independently from explicit, host-authoritative activity admission.
 * One serialized operation stream orders admission snapshots, drawing changes, and peer loss.
 * Stable nearby and DrawingSession entry points share one serialized lifecycle/admission owner; splitting public actions would fragment
 * that authority.
 */
@Suppress("TooManyFunctions")
class NearbyRoomRepository(
    private val transport: NearbyTransport,
    private val profileRepository: PeerProfileRepository,
    dispatcher: CoroutineDispatcher,
    private val backgroundExecutor: BackgroundExecutor,
    historyRepository: HuddleHistoryRepository? = null,
    assets: CanvasAssetRepository? = null,
    recoveryCheckpoints: CanvasRecoveryCheckpointRepository? = null,
    canvasStorage: CanvasStorageRepository? = null,
    transferCheckpoints: CanvasTransferCheckpointRepository? = null,
    canvasLineages: CanvasHuddleLineageRepository? = null,
    canvasClock: () -> Long = { kotlin.time.Clock.System.now().toEpochMilliseconds() },
    recoveryClock: () -> Long = nativeRecoveryClock(),
) : DrawingSession {
    private val scope = CoroutineScope(SupervisorJob() + dispatcher)
    private val operations = Mutex()
    private val mutableState = MutableStateFlow(DrawingRoomState())
    override val state = mutableState.asStateFlow()
    private val mutablePeople = MutableStateFlow(NearbyPeopleState(isSupported = transport.isSupported))
    val peopleState = mutablePeople.asStateFlow()
    private val discoveryErrors = NearbyDiscoveryErrors(mutablePeople)
    private val discoveryClock = recoveryClock
    private val diagnostics = NearbyDiagnostics()
    private val lastCanvasTransferProgress = MutableStateFlow(0L)
    val diagnosticState = diagnostics.state
    private val outbound = NearbyOutboundScheduler(
        scope, transport, ::captureOutbound,
        validate = { guard -> operations.withLock { !closing.value && guard.current() } },
        failure = { endpoint, error -> operations.withLock {
            if (!closing.value && isActivityEndpoint(endpoint)) showError(error)
        } },
        diagnostics = diagnostics,
        nowMillis = discoveryClock,
        frameProgress = ::canvasFrameDelivered,
    )
    private val connectionJobs = mutableMapOf<Long, Job>()
    private val directory = NearbyPeerDirectory(transport, discoveryClock, outbound, ::publicConnectionEffects, ::canvasFrameReceived)
    private val publicJobs = mutableMapOf<String, Job>()
    private val canvasBridge =
        CanvasRoomBridge(
            scope,
            directory::send,
            assets,
            nowMillis = canvasClock,
            checkpoints = transferCheckpoints,
            lineageRepository = canvasLineages,
            sendDelivered = { endpoint, packet -> operations.withLock { directory.enqueue(endpoint, packet) }.await() },
        )
    private val canvasConfiguration = NearbyCanvasConfiguration(directory, canvasBridge)
    val canvasState = canvasBridge.state
    private val invitations =
        NearbyInvitations(scope, operations, ::safeSend, ::publishPeople) { invitation ->
            hosted?.takeIf { it.id == invitation.activityId }?.studio?.mark(invitation.person.profile.id, NearbyInvitationStatus.EXPIRED)
        }
    private val groupStart = NearbyGroupStart(directory, invitations, canvasBridge, assets)
    private val studioMembership = NearbyStudioMembership(directory, invitations, canvasBridge, ::safeSend)
    private val studioOpening =
        NearbyStudioOpening(
            directory,
            groupStart,
            canvasBridge,
            ::publishPeople,
            ::publishHostedState,
            ::disconnectInvalidPeer,
        )
    private var hosted: NearbyHostedActivity? = null
    private var client: NearbyClientActivity? = null
    private var preparingGroup: NearbyHostedActivity? = null
    private val preparingAnswers = linkedMapOf<String, Pair<String, ActivityAnswerRequest>>()
    private val admission =
        NearbyAdmissionWatchdog(
            scope,
            operations,
            { client },
            {
                client = null
                publishPeople()
            },
            mutableState,
            mutablePeople,
        )
    private val closing = MutableStateFlow(false)
    private val history = NearbyHistoryCheckpoint(historyRepository, scope, operations, { closing.value }, ::showError)
    private var acceptedActivityId: String? = null
    private val clientConnection =
        NearbyClientConnection(directory, canvasConfiguration, admission, mutableState, ::publishPeople, ::queueHistoryCheckpoint)
    private val activityPackets = ActivityPackets(this)
    private val handoffTransitions = HandoffTransitions(this)
    private val profileDiscovery = ProfileDiscovery(this)
    private val handoff =
        NearbyHostHandoff(
            scope,
            operations,
            directory,
            canvasBridge,
            NearbyHandoffBinding(
                ::ownProfile,
                { hosted },
                { client },
                { state.value },
                handoffTransitions::promote,
                handoffTransitions::rebind,
                handoffTransitions::finishSource,
                { endpoint, activityId -> activityPackets.guestLeft(endpoint, ActivityLeaveRequest(activityId)) },
                ::publishPeople,
                { message -> showError(IllegalStateException(message)) },
            ),
        )
    private val canvasSubmission =
        NearbyCanvasSubmission(backgroundExecutor, operations, canvasBridge, recoveryClock, ::canvasConfirmationProgress) {
            check(!closing.value) { "This nearby session has closed." }
            requireConnectedCanvas()
            require(handoff.permitsLocalEdits) { "Wait until hosting transfer finishes before editing." }
        }
    private val admittedHostUpdates = AdmittedHostUpdates(this)
    private val legacyActions = ReplicatedLegacyActions(this)
    private val recoveryLifecycle = RecoveryLifecycle(this, canvasStorage, canvasLineages)
    private val recovery = recoveryCheckpoints?.let { recoveryLifecycle.create(it, recoveryClock) }
    val recoveryState = recovery?.state ?: MutableStateFlow(NearbyCrashRecoveryState()).asStateFlow()

    private fun canvasConfirmationProgress(): Long = maxOf(lastCanvasTransferProgress.value, recovery?.active?.lastProposalProgress ?: 0L)

    private suspend fun canvasFrameDelivered(endpoint: String, message: NearbyMessage) {
        if (message is CanvasWireMessage) operations.withLock {
            if (!closing.value && isActivityEndpoint(endpoint) && message.activityId == canvasState.value.document.id) {
                lastCanvasTransferProgress.value = discoveryClock()
            }
        }
    }

    /** Extends only a bounded confirmation wait; a live link is never a vote or edit authorization. */
    private fun canvasFrameReceived(endpoint: String) {
        val admittedHost = client?.let { it.hostEndpoint == endpoint && it.credential.isNotEmpty() } == true
        if (admittedHost) lastCanvasTransferProgress.value = discoveryClock()
    }

    /** The editor preserves unaccepted intentions privately before a new native activity replaces it. */
    fun setBeforeRecoveryReplacement(callback: suspend () -> Unit) {
        recoveryLifecycle.beforeReplacement = callback
    }

    private val messages =
        NearbyMessageRouter(
            directory,
            activityPackets::publicProfile,
            activityPackets::invitation,
            activityPackets::answer,
            activityPackets::cancelInvitation,
            activityPackets::resume,
            activityPackets::hostStroke,
            admittedHostUpdates::hostUpdate,
            admittedHostUpdates::phaseUpdate,
            activityPackets::guestLeft,
            admittedHostUpdates::ended,
            activityPackets::canvasPacket,
            handoff::receive,
            { person, message -> recovery?.receive(person, message) },
            admittedHostUpdates::pending,
        )

    private val events =
        NearbyEventPump(
            directory,
            peopleState,
            ::ownProfile,
            messages::receive,
            ::disconnected,
            profileDiscovery::failed,
            profileDiscovery::ready,
            operations,
            backgroundExecutor,
            closing,
            ::showError,
            ::disconnectInvalidPeer,
            ::isActivityEndpoint,
            profileDiscovery::isRequested,
            ::publicEffects,
            profileDiscovery::changed,
            diagnostics::record,
        )

    init {
        scope.launch {
            recoveryState.collect { state ->
                NearbySessionTrace.log("recovery=${state.stage} voters=${state.availableVoters} required=${state.requiredVoters}")
            }
        }
        scope.launch { events.consume(transport.events) }
        scope.launch { canvasState.collect { operations.withLock { handoff.canvasChanged() } } }
        recovery?.let { canvasBridge.configureCommitPublication(it::replicateAndPublish) }
    }

    /** Offers deliberate foreground hosting transfer only to an already-admitted participant. */
    suspend fun requestHostHandoff(profileId: String): Result<Unit> =
        operation {
            require(invitations.outgoing.isEmpty() && invitations.incoming.isEmpty()) {
                "Finish pending invitations before transferring hosting."
            }
            handoff.request(profileId)
        }

    suspend fun acceptHostHandoff(proposalId: String): Result<Unit> = operation { handoff.accept(proposalId) }

    suspend fun rejectHostHandoff(proposalId: String): Result<Unit> = cancelHostHandoff(proposalId)

    suspend fun cancelHostHandoff(proposalId: String): Result<Unit> = operation { handoff.cancel(proposalId) }

    /** Called only after the runtime drains edits and flushes the checkpoint requested by this phase. */
    suspend fun confirmHostHandoffQuiesced(proposalId: String): Result<Unit> = operation { handoff.quiesced(proposalId) }

    /** The source runtime flushes the final sealed checkpoint before making this irreversible decision. */
    suspend fun commitHostHandoff(proposalId: String): Result<Unit> =
        backgroundExecutor.execute {
            operations.withLock { handoff.freezeCommit(proposalId) }
            recovery?.terminate(NearbyCrashRecoveryTerminalKind.HANDOFF)
            operation { handoff.commit(proposalId) }.getOrThrow()
            Result.success(Unit)
        }

    /** Loads only the saved profile; native radios start only after the UI obtains permission. */
    suspend fun initialize(): Result<Unit> =
        operation {
            profileDiscovery.initialize()
            recoveryLifecycle.salvage()
        }

    /** Saves the public identity and refreshes already-discovered peers without admitting them. */
    suspend fun saveProfile(
        name: String,
        photoBytes: List<Byte>,
        orbColor: OrbColor = OrbColor.EMERALD,
    ): Result<Unit> = operation { profileDiscovery.save(name, photoBytes, orbColor) }

    /** Starts the native nearby adapter after platform consent; unsupported adapters fail explicitly. */
    suspend fun startDiscovery(): Result<Unit> = operation(profileDiscovery::startFailed, awaitDelivery = true) { profileDiscovery.start() }

    /** Stops public discovery while retaining the channels used by the current activity. */
    suspend fun stopDiscovery(): Result<Unit> = operation { profileDiscovery.stop() }

    /** Immediately offers studio admission; canvas access is a later host-controlled transition. */
    suspend fun invite(endpointId: String): Result<Unit> = operation(onFailure = { error ->
        invitations.outgoing.filter { it.endpointId == endpointId }.forEach { pending ->
            invitations.removeOutgoing(pending.id)
            hosted?.takeIf { it.id == pending.activityId }?.studio?.mark(pending.person.profile.id, NearbyInvitationStatus.FAILED)
        }
        showError(error)
        publishPeople()
    }, awaitDelivery = true) { invitePerson(endpointId) }

    /** Resolves the chosen identity again after leaving. Never attach a new invitation to a subsequent room. */
    suspend fun inviteNewHuddle(profileId: String): Result<Unit> =
        operation(awaitDelivery = true) {
            require(hosted == null && client == null) { "The current huddle changed. Choose a person again." }
            val person = directory.people.singleOrNull { it.profile.id == profileId }
                ?: error("This person is no longer nearby.")
            invitePerson(person.endpointId)
        }

    /** Retries one selected identity against its current native endpoint. */
    suspend fun retryInvitation(profileId: String): Result<Unit> =
        operation(onFailure = { error ->
            invitations.outgoing.filter { it.person.profile.id == profileId }.forEach { pending ->
                invitations.removeOutgoing(pending.id)
                hosted?.takeIf { it.id == pending.activityId }?.studio?.mark(profileId, NearbyInvitationStatus.FAILED)
            }
            showError(error)
            publishPeople()
        }, awaitDelivery = true) {
            val host = requireNotNull(hosted) { "There is no waiting room to retry." }
            require(profileId in host.studio.profileIds) { "Choose this person first." }
            val person =
                directory.people.singleOrNull { it.profile.id == profileId }
                    ?: error("This person is no longer nearby.")
            invitePerson(person.endpointId)
        }

    /** Withdraws a pending invite or revokes waiting membership without affecting anyone else's consent. */
    suspend fun removeInvitee(profileId: String): Result<Unit> = recoveryLifecycle.remove(profileId)

    /** Atomically seeds this waiting activity before publishing its one-way canvas transition. */
    suspend fun openHostedCanvas(
        activityId: String,
        profileIds: Set<String>,
        initialDocument: CanvasDocument? = null,
    ): Result<Unit> = operation { openHostedCanvasLocked(activityId, profileIds, initialDocument) }

    /** Compatibility entry point for an already invited studio. */
    suspend fun createHuddle(): Result<Unit> =
        operation {
            val host = requireNotNull(hosted) { "Choose someone nearby before creating a huddle." }
            openHostedCanvasLocked(host.id, host.studio.profileIds, null)
        }

    /** Starts a fresh group from a blank/saved board; earlier activity credentials never carry over. */
    suspend fun startGroupHuddle(
        profileIds: Set<String>,
        initialDocument: CanvasDocument? = null,
    ): Result<Unit> {
        var staged: NearbyHostedActivity? = null
        try {
            return operation(awaitDelivery = true, afterDelivery = {
                val activity = requireNotNull(staged)
                check(preparingGroup === activity && hosted == null && client == null) { "This group preparation changed." }
                hosted = activity
                preparingGroup = null
                publishHostedState()
                recovery?.membershipChanged()
                val answers = preparingAnswers.values.toList()
                preparingAnswers.clear()
                answers.forEach { (endpoint, answer) -> activityPackets.answer(endpoint, answer) }
                mutablePeople.update { it.copy(error = null) }
            }) {
            require(transport.isSupported && peopleState.value.isDiscovering && !peopleState.value.isLoadingProfile) {
                "Start nearby discovery before creating a huddle."
            }
            require(state.value.status == RoomConnectionStatus.IDLE && hosted == null && client == null && preparingGroup == null) {
                "Leave the current huddle before starting another."
            }
            require(invitations.outgoing.isEmpty() && invitations.incoming.isEmpty()) {
                "Finish the pending invitations before starting another huddle."
            }
            history.requireCapacity(null)
            groupStart.start(ownProfile(), profileIds, initialDocument) { activity ->
                staged = activity
                preparingGroup = activity
            }
        }
        } finally {
            withContext(NonCancellable) {
                operations.withLock {
                    staged?.takeIf { preparingGroup === it }?.let { activity ->
                        preparingGroup = null
                        preparingAnswers.clear()
                        groupStart.rollback(activity.id)
                        publishPeople()
                    }
                }
            }
        }
    }

    /** Rich edits use the same admitted native channel as room control messages. */
    suspend fun submitCanvas(
        command: CanvasCommand,
        intentId: String? = null,
    ): Result<Unit> = canvasOperation { submit(command, intentId) }

    /** Native delivery alone is insufficient: this returns the host's canonical acceptance revision. */
    suspend fun submitCanvasConfirmed(command: CanvasCommand): Result<Long> {
        val started = discoveryClock()
        return canvasSubmission.submit(command).onSuccess {
            val elapsed = discoveryClock() - started
            diagnostics.measure(NearbyDiagnosticMetric.CANONICAL_CONFIRMATION, elapsed)
            if (NearbySessionTrace.sample("canonical_confirmed")) NearbySessionTrace.log("stage=canonical_confirmed elapsed_ms=$elapsed")
        }
    }

    /** Drains the current canonical queue outside admission ownership; later remote work does not extend the barrier. */
    suspend fun flushCanvasCommits(): Result<Unit> =
        backgroundExecutor.execute {
            canvasBridge.awaitReplicatedEdits()
            Result.success(Unit)
        }

    suspend fun previewCanvas(
        element: CanvasElement?,
        gameId: String? = null,
    ): Result<Unit> =
        canvasOperation(allowDuringHandoff = element == null, discardWhileUnavailable = true) { preview(element, gameId) }

    suspend fun previewCanvas(emission: CanvasInkEmission): Result<Unit> =
        canvasOperation(allowDuringHandoff = emission.phase != CanvasInkPhase.UPDATE, discardWhileUnavailable = true) { preview(emission) }

    suspend fun presenceCanvas(
        cursor: CanvasPoint?,
        viewport: CanvasBounds,
    ): Result<Unit> = canvasOperation(allowDuringHandoff = true, discardWhileUnavailable = true) { presence(cursor, viewport) }

    suspend fun registerCanvasAsset(asset: CanvasAsset): Result<Unit> = canvasOperation { registerAsset(asset) }

    /** File cards request their bytes only after an explicit download action. */
    suspend fun requestCanvasAsset(id: String): Result<Unit> = canvasOperation(allowDuringHandoff = true) { requestAsset(id) }

    /** Local cleanup remains available while disconnected; obsolete views cannot cancel a new request. */
    suspend fun cancelCanvasAsset(
        id: String,
        expectedActivityId: String? = null,
        expectedGeneration: Long? = null,
    ): Result<Unit> =
        backgroundExecutor.execute {
            operations.withLock {
                val activityId = hosted?.id ?: client?.id
                if (expectedActivityId != null && activityId != expectedActivityId) return@withLock
                if (expectedGeneration != null && canvasBridge.state.value.document.generation != expectedGeneration) return@withLock
                canvasBridge.cancelAsset(id)
            }
            Result.success(Unit)
        }

    suspend fun sendTextMessage(expectedActivityId: String, text: String): Result<Unit> =
        canvasOperation(awaitDelivery = true) { sendTextMessage(expectedActivityId, text) }

    suspend fun canvasGame(
        action: String,
        id: String = "",
        value: String = "",
    ): Result<Unit> = recoveryLifecycle.game(action, id, value)

    private suspend fun canvasOperation(
        allowDuringHandoff: Boolean = false,
        discardWhileUnavailable: Boolean = false,
        awaitDelivery: Boolean = false,
        block: suspend CanvasRoomBridge.() -> Unit,
    ): Result<Unit> =
        operation(awaitDelivery = awaitDelivery) {
            if (discardWhileUnavailable) {
                val activityId = hosted?.id ?: client?.id
                val canvasPhase = (hosted?.studio?.phase ?: client?.phase) == NearbyActivityPhase.CANVAS
                val joinedCanvas = canvasPhase && state.value.status == RoomConnectionStatus.CONNECTED
                val snapshotReady = canvasState.value.ready && canvasState.value.document.id == activityId
                if (!joinedCanvas || !snapshotReady) return@operation
            }
            requireConnectedCanvas()
            require(allowDuringHandoff || handoff.permitsLocalEdits) { "Wait until hosting transfer finishes before editing." }
            canvasBridge.block()
        }

    private fun requireConnectedCanvas(requireReady: Boolean = true) {
        val activityId = hosted?.id ?: client?.id
        require((hosted?.studio?.phase ?: client?.phase) == NearbyActivityPhase.CANVAS) { "Wait for the host to choose a canvas." }
        require(state.value.status == RoomConnectionStatus.CONNECTED) { "Reconnect before editing this huddle." }
        require(!requireReady || (canvasState.value.ready && canvasState.value.document.id == activityId)) {
            "Wait for the shared canvas to finish opening."
        }
    }

    /** Requests admission from the selected host and waits for its activity snapshot. */
    suspend fun acceptInvitation(id: String): Result<Unit> =
        operation {
            require(state.value.status == RoomConnectionStatus.IDLE) { "Leave the current activity first." }
            val invitation = requireNotNull(invitations.findIncoming(id)) { "This invitation is no longer available." }
            history.requireCapacity(invitation.activityId)
            require(directory[invitation.endpointId]?.profile?.id == invitation.person.profile.id) { "This person is no longer nearby." }
            invitations.cancelOutgoing()
            hosted = null
            canvasBridge.discardUnopened()
            client = NearbyClientActivity(invitation.activityId, invitation.person.profile.id, invitation.endpointId)
            admission.watch(requireNotNull(client))
            mutableState.value = DrawingRoomState(status = RoomConnectionStatus.CONNECTING, participantId = ownProfile().id)
            invitations.removeIncoming(id)
            invitations.declineRemainingIncoming()
            publishPeople()
            // Admission/send boundary must clean up or reject any transport failure; cancellation remains rethrown.
            @Suppress("TooGenericExceptionCaught")
            try {
                directory.send(invitation.endpointId, ActivityAnswerRequest(id, accepted = true))
            } catch (error: Exception) {
                client = null
                mutableState.value = DrawingRoomState()
                throw error
            }
        }

    suspend fun declineInvitation(id: String): Result<Unit> =
        operation {
            invitations.removeIncoming(id)?.let { invitations.decline(it) }
            publishPeople()
        }

    /** Resumes only the previously accepted activity, using its credential and bound host identity. */
    suspend fun reconnect(): Result<Unit> =
        operation {
            val activity = requireNotNull(client) { "There is no nearby activity to reconnect to." }
            clientConnection.reconnect(activity, ::ownProfile)
        }

    override suspend fun sendStroke(
        stroke: DrawingStroke,
        boardGeneration: Long,
    ): Result<Unit> =
        if (recovery != null) {
            legacyActions.send(stroke, boardGeneration)
        } else {
            operation {
                requireConnectedCanvas()
                require(handoff.permitsLocalEdits) { "Wait until hosting transfer finishes before drawing." }
                require(stroke.authorId == ownProfile().id) { "You can only send your own strokes." }
                val host = hosted
                if (host != null) {
                    host.updateOwn(stroke, boardGeneration)?.let { broadcast(it) }
                    publishHostedState()
                } else {
                    val activity = requireNotNull(client)
                    directory.send(activity.hostEndpoint, ActivityStrokeRequest(activity.id, boardGeneration, stroke.asRequest()))
                }
            }
        }

    override suspend fun clearBoard(): Result<Unit> =
        if (recovery != null) {
            legacyActions.clear()
        } else {
            operation {
                requireConnectedCanvas()
                require(handoff.permitsLocalEdits) { "Wait until hosting transfer finishes before clearing." }
                require(state.value.isHost && state.value.status == RoomConnectionStatus.CONNECTED) {
                    "Only the connected activity host can clear the canvas."
                }
                val host = requireNotNull(hosted)
                broadcast(host.clear())
                publishHostedState()
            }
        }

    override suspend fun leave(): Result<Unit> = recoveryLifecycle.leave()

    override fun close() {
        if (!closing.compareAndSet(expect = false, update = true)) return
        profileDiscovery.cancelMaintenance()
        outbound.close()
        if (!history.isEnabled) {
            recovery?.close()
            scope.cancel()
            handoff.clear()
            transport.close()
            return
        }
        // The flush owns the final cancellation: cancelling the scope first loses queued writes.
        scope.launch {
            try {
                withContext(NonCancellable) {
                    operations.withLock {
                        queueHistoryCheckpoint()
                        history.flushNow().onFailure(::showError)
                        handoff.clear()
                        recovery?.close()
                    }
                }
            } finally {
                transport.close()
                scope.cancel()
            }
        }
    }

    private suspend fun disconnected(endpointId: String) {
        recovery?.disconnected(endpointId)
        handoff.disconnected(endpointId)
        canvasBridge.disconnected(endpointId)
        if (client?.takeIf { it.credential.isNotEmpty() }?.hostEndpoint == endpointId || endpointId in hosted?.endpoints.orEmpty()) {
            queueHistoryCheckpoint()
            history.flushNow().onFailure(::showError)
        }
        invitations.outgoing.filter { it.endpointId == endpointId }.forEach { invitation ->
            hosted?.takeIf { it.id == invitation.activityId }?.studio?.mark(
                invitation.person.profile.id,
                NearbyInvitationStatus.UNAVAILABLE,
            )
        }
        directory.disconnected(endpointId)
        publicJobs.entries.removeAll { (key, job) ->
            if (key.startsWith("$endpointId:")) { job.cancel(); true } else false
        }
        invitations.forgetEndpoint(endpointId)
        client?.takeIf { it.hostEndpoint == endpointId }?.let {
            clientConnection.disconnected(it) { client = null }
        }
        hosted?.let {
            if (it.remove(endpointId, revoke = false)) {
                publishHostedState()
                broadcast(it.membership)
            }
        }
        publishPeople()
    }

    private suspend fun safeSend(
        endpointId: String,
        message: NearbyMessage,
    ) {
        // Admission/send boundary must clean up or reject any transport failure; cancellation remains rethrown.
        @Suppress("TooGenericExceptionCaught")
        try {
            directory.send(endpointId, message)
        } catch (error: Exception) {
            if (error is CancellationException) throw error
            disconnectInvalidPeer(endpointId)
        }
    }

    /** Queued work carries the exact admission/authority incarnation which authorized it. */
    private fun captureOutbound(endpoint: String, message: NearbyMessage): NearbyOutboundGuard {
        val hostAtCapture = hosted
        val clientAtCapture = client
        val peer = directory[endpoint]?.profile?.id
        val document = canvasState.value.document
        val hostCredential = hostAtCapture?.takeIf { endpoint in it.endpoints }?.snapshot(endpoint)?.resumeCredential
        val clientCredential = clientAtCapture?.credential
        val recoveryAtCapture = (message as? NearbyCrashRecoveryMessage)?.let { recovery?.contexts?.get(it.groupId) }
        return NearbyOutboundGuard {
            when (message) {
                is CanvasWireMessage -> {
                    val authorityCurrent =
                        if (hostAtCapture != null) {
                            hosted === hostAtCapture && endpoint in hostAtCapture.endpoints &&
                                hostAtCapture.snapshot(endpoint).resumeCredential == hostCredential
                        } else {
                            clientAtCapture != null && client === clientAtCapture && clientAtCapture.hostEndpoint == endpoint &&
                                clientAtCapture.credential == clientCredential
                        }
                    authorityCurrent && message.activityId == (hostAtCapture?.id ?: clientAtCapture?.id) &&
                        canvasState.value.document.id == document.id && canvasState.value.document.generation == document.generation &&
                        directory[endpoint]?.profile?.id == peer && canvasBridge.outgoingInkCurrent(message, endpoint)
                }
                is ActivityHostResponse -> hosted === hostAtCapture && hostAtCapture != null &&
                    endpoint in hostAtCapture.endpoints && hostAtCapture.snapshot(endpoint).resumeCredential == hostCredential
                is ActivityStrokeRequest -> clientAtCapture != null && client === clientAtCapture && clientAtCapture.credential == clientCredential
                is ActivityInviteRequest -> invitations.findOutgoing(message.id)?.let {
                    it.activityId == message.activityId && it.endpointId == endpoint
                } == true && (hosted?.id == message.activityId || preparingGroup?.id == message.activityId)
                is NearbyCrashRecoveryMessage -> recoveryAtCapture != null && !recoveryAtCapture.retired &&
                    recovery?.contexts?.get(message.groupId) === recoveryAtCapture
                else -> true
            }
        }
    }

    /** Called under admission ownership; only the terminal native waits run in child jobs. */
    private suspend fun publicEffects(effects: PublicProfileEffects) {
        effects.ready.forEach { update ->
            diagnostics.record(NearbyDiagnosticEvent.IDENTITY_READY)
            update.elapsedMillis?.let { diagnostics.measure(NearbyDiagnosticMetric.PUBLIC_IDENTITY, it) }
            activityPackets.publicProfile(update.endpointId, update.profile)
        }
        effects.changed.forEach { update ->
            val person = NearbyPerson(update.endpointId, update.profile)
            invitations.refresh(person)
            hosted?.updateProfile(update.endpointId, update.profile)
            publishPeople()
        }
        effects.expired.forEach { expired ->
            if (directory.connectionCurrent(expired.endpointId, expired.connectionId)) {
                diagnostics.record(NearbyDiagnosticEvent.PROFILE_EXPIRED)
                disconnectInvalidPeer(expired.endpointId)
            }
        }
        effects.outgoing.sortedBy { it.isThumbnail }.forEach { work ->
            if (!directory.publicWorkCurrent(work)) return@forEach
            val key = "${work.endpointId}:${work.connectionId}:${work.id}"
            if (key in publicJobs) return@forEach
            publicJobs[key] = scope.launch {
                var problem: Throwable? = null
                try {
                    val delivery = operations.withLock {
                        if (!directory.publicWorkCurrent(work) || !directory.connectionCurrent(work.endpointId, work.connectionId)) return@launch
                        directory.enqueue(work.endpointId, work.message)
                    }
                    delivery.await()
                } catch (error: Exception) {
                    problem = error
                }
                operations.withLock {
                    publicJobs.remove(key)
                    if (!closing.value && directory.publicWorkCurrent(work)) publicEffects(directory.completePublicWork(work, problem))
                }
            }
        }
    }

    /** A slow native socket/encryption handshake never owns admission or the incoming event pump. */
    private fun publicConnectionEffects(effects: PublicConnectionEffects) {
        effects.cancel.forEach { work -> connectionJobs.remove(work.id)?.cancel() }
        effects.outgoing.forEach { work ->
            if (!directory.publicCommandCurrent(work) || work.id in connectionJobs) return@forEach
            val job = scope.launch(start = CoroutineStart.LAZY) {
                var problem: Throwable? = null
                try {
                    if (!operations.withLock { directory.publicCommandCurrent(work) && !closing.value }) return@launch
                    withTimeout(work.timeoutMillis.milliseconds) { directory.executePublicCommand(work) }
                } catch (error: Exception) {
                    problem = error
                } finally {
                    withContext(NonCancellable) {
                        operations.withLock {
                            connectionJobs.remove(work.id)
                            if (!closing.value && directory.publicCommandCurrent(work)) directory.completePublicCommand(work, problem)
                        }
                    }
                }
            }
            connectionJobs[work.id] = job
            job.start()
        }
    }

    private suspend fun broadcast(message: ActivityHostResponse) {
        hosted?.endpoints?.toList()?.forEach { endpoint ->
            // A failed send can remove a peer and publish a newer roster during this broadcast.
            val current = if (message.message is ParticipantsChangedResponse) hosted?.membership ?: message else message
            if (endpoint in hosted?.endpoints.orEmpty()) safeSend(endpoint, current)
        }
    }

    private suspend fun publishHostedState() {
        hosted?.let { host ->
            mutableState.value = canvasConfiguration.configureHost(host)
            publishPeople()
            queueHistoryCheckpoint()
        }
    }

    /** Coalesces accepted updates to at most two writes per second while a pen keeps moving. */
    private fun queueHistoryCheckpoint() {
        acceptedActivityId = history.queueAccepted(hosted, client, acceptedActivityId, state.value)
    }

    private fun publishPeople() {
        mutablePeople.update {
            projectNearbyPeople(it, directory, invitations).copy(
                activity = hosted?.presentation ?: client?.presentation,
                hostHandoff = handoff.projection,
            )
        }
    }

    private suspend fun disconnectInvalidPeer(endpointId: String) {
        directory.disconnectPublic(endpointId)
        disconnected(endpointId)
    }

    private fun ownProfile(): PeerProfile = requireNotNull(peopleState.value.profile) { "Save your public profile before looking nearby." }

    private suspend fun invitePerson(endpointId: String) {
        require(preparingGroup == null) { "Finish creating the selected group first." }
        require(handoff.projection == null) { "Finish hosting transfer before inviting more people." }
        require(client == null) { "Only the activity host can invite more people." }
        require(transport.isSupported && peopleState.value.isDiscovering && !peopleState.value.isLoadingProfile) {
            "Start nearby discovery before inviting people."
        }
        val person = requireNotNull(directory[endpointId]) { "This person is no longer nearby." }
        require(person.profile.id != ownProfile().id) { "Choose another person for this huddle." }
        require(endpointId in directory.connectedEndpoints) { "This person is no longer connected." }
        history.requireCapacity(hosted?.id)
        if (hosted == null) {
            canvasBridge.discardUnopened()
            hosted = NearbyHostedActivity(ownProfile())
        }
        val host = requireNotNull(hosted)
        if (host.studio.status(person.profile.id) in setOf(NearbyInvitationStatus.INVITED, NearbyInvitationStatus.JOINED)) return
        host.studio.select(person.profile)
        publishHostedState()
        studioMembership.offer(host, person)
    }

    private suspend fun openHostedCanvasLocked(
        activityId: String,
        profileIds: Set<String>,
        initialDocument: CanvasDocument?,
    ) {
        val host = requireNotNull(hosted?.takeIf { it.id == activityId }) { "This waiting room has ended." }
        studioOpening.open(host, ownProfile(), profileIds, initialDocument)
        recovery?.membershipChanged()
    }

    /** Admitted packet handlers share private lifecycle ownership and enqueue every quorum wait outside its mutex. */
    private class ActivityPackets(
        private val owner: NearbyRoomRepository,
    ) {
        fun cancelInvitation(
            endpointId: String,
            message: InvitationCancelledResponse,
        ) {
            with(owner) {
                requireValidDrawingId(message.id)
                invitations.findIncoming(message.id)?.takeIf { it.endpointId == endpointId }?.let {
                    invitations.removeIncoming(message.id)
                }
                publishPeople()
            }
        }

        suspend fun guestLeft(
            endpointId: String,
            message: ActivityLeaveRequest,
        ) {
            with(owner) {
                val host = hosted?.takeIf { it.id == message.activityId && endpointId in it.endpoints } ?: return
                val recovery = recovery
                if (recovery != null && host.studio.phase == NearbyActivityPhase.CANVAS) {
                    val person = directory[endpointId]?.profile?.id ?: return
                    val credential = host.resumeCredential(person) ?: return
                    recovery.launchRecovery {
                        recovery.change {
                            if (hosted === host && host.resumeCredential(person) == credential) {
                                // The guest can close its native link while the earlier edits are draining.
                                host.withdraw(person)?.let { currentEndpoint ->
                                    handoff.disconnected(currentEndpoint)
                                    canvasBridge.disconnected(currentEndpoint, revoked = true)
                                }
                                publishHostedState()
                                broadcast(host.membership)
                            }
                        }
                    }
                } else {
                    removeGuest(endpointId, message)
                }
            }
        }

        suspend fun removeGuest(
            endpointId: String,
            message: ActivityLeaveRequest,
        ) {
            with(owner) {
                if (endpointId in hosted?.endpoints.orEmpty()) handoff.disconnected(endpointId)
                hosted?.takeIf { it.id == message.activityId }?.let {
                    if (it.remove(endpointId, revoke = true)) {
                        canvasBridge.disconnected(endpointId, revoked = true)
                        publishHostedState()
                        broadcast(it.membership)
                    }
                }
            }
        }

        suspend fun publicProfile(
            endpointId: String,
            profile: PeerProfile,
        ) {
            with(owner) {
                discoveryErrors.peerReady(endpointId)
                hosted?.let {
                    it.updateProfile(endpointId, profile)
                    if (state.value.isHost && endpointId in it.endpoints) {
                        publishHostedState()
                        broadcast(it.membership)
                    }
                }
                publishPeople()
                client?.let { clientConnection.publicProfile(it, endpointId, profile.id) }
                handoff.directoryChanged()
                recovery?.directoryChanged()
            }
        }

        suspend fun invitation(
            person: NearbyPerson,
            request: ActivityInviteRequest,
        ) {
            with(owner) {
                studioMembership.receive(person, request, state.value.status == RoomConnectionStatus.IDLE)
                publishPeople()
            }
        }

        suspend fun answer(
            endpointId: String,
            answer: ActivityAnswerRequest,
        ) {
            with(owner) {
                val pending = invitations.findOutgoing(answer.id)?.takeIf { it.endpointId == endpointId }
                if (pending != null && preparingGroup?.id == pending.activityId) {
                    require(answer.reason == null || answer.reason == "expired") { "Unsupported invitation answer." }
                    if (answer.id !in preparingAnswers) preparingAnswers[answer.id] = endpointId to answer
                    if (answer.accepted) directory.send(endpointId, ActivityAdmissionPendingResponse(pending.activityId))
                    return
                }
                val recovery = recovery
                if (recovery != null && answer.accepted && hosted?.studio?.phase == NearbyActivityPhase.CANVAS) {
                    val invitation = invitations.findOutgoing(answer.id)?.takeIf { it.endpointId == endpointId } ?: return
                    directory.send(endpointId, ActivityAdmissionPendingResponse(invitation.activityId))
                    recovery.launchRecovery {
                        recovery.change(invitation.person.profile.id) { applyAnswer(endpointId, answer) }
                        val proof = recovery.authorizeRead(invitation.person.profile.id)
                        operations.withLock {
                            recovery.requireReadProof(proof)
                            if (endpointId in hosted?.endpoints.orEmpty()) canvasBridge.admitted(endpointId)
                        }
                    }
                } else {
                    applyAnswer(endpointId, answer)
                }
            }
        }

        suspend fun applyAnswer(
            endpointId: String,
            answer: ActivityAnswerRequest,
        ) {
            with(owner) {
                val host = studioMembership.answer(hosted, endpointId, answer)
                if (host != null) {
                    publishHostedState()
                    if (host.studio.phase == NearbyActivityPhase.CANVAS && recovery == null) canvasBridge.admitted(endpointId)
                    broadcast(host.membership)
                } else {
                    publishPeople()
                }
            }
        }

        suspend fun resume(
            person: NearbyPerson,
            request: ActivityResumeRequest,
        ) {
            with(owner) {
                val host = requireNotNull(hosted?.takeIf { it.id == request.activityId }) { "This drawing activity has ended." }
                host.resume(person.endpointId, person.profile, request.resumeCredential)
                directory.send(person.endpointId, host.snapshot(person.endpointId))
                publishHostedState()
                if (host.studio.phase == NearbyActivityPhase.CANVAS) {
                    val recovery = recovery
                    if (recovery?.active == null) {
                        canvasBridge.admitted(person.endpointId)
                        recovery?.membershipChanged()
                    } else {
                        recovery.launchRecovery {
                            val proof = recovery.authorizeRead(person.profile.id)
                            operations.withLock {
                                recovery.requireReadProof(proof)
                                if (person.endpointId in hosted?.endpoints.orEmpty()) canvasBridge.admitted(person.endpointId)
                            }
                        }
                    }
                }
                broadcast(host.membership)
            }
        }

        suspend fun hostStroke(
            endpointId: String,
            request: ActivityStrokeRequest,
        ) {
            with(owner) {
                if (!handoff.permitsRemoteEdits(endpointId)) return
                if (recovery != null) {
                    legacyActions.receive(endpointId, request)
                    return
                }
                val host = hosted?.takeIf { it.id == request.activityId }
                requireNotNull(host) { "Accept an activity invitation before drawing." }
                // Admission/send boundary must clean up or reject any transport failure; cancellation remains rethrown.
                @Suppress("TooGenericExceptionCaught")
                try {
                    host.update(endpointId, request)?.let { broadcast(it) }
                    publishHostedState()
                } catch (error: Exception) {
                    if (error is CancellationException) throw error
                    safeSend(
                        endpointId,
                        ActivityHostResponse(
                            host.id,
                            RoomErrorResponse(error.message?.take(MAX_ERROR_LENGTH) ?: "Drawing update rejected."),
                        ),
                    )
                }
            }
        }

        suspend fun canvasPacket(
            endpointId: String,
            message: CanvasWireMessage,
        ) {
            with(owner) {
                if (message.activityId != (hosted?.id ?: client?.id)) return
                // The initial rich snapshot establishes readiness; receiving it only needs admitted activity scope.
                requireConnectedCanvas(requireReady = false)
                if (!handoff.permitsRemoteEdits(endpointId) && message.isEditingRequest()) return
                val recovery = recovery
                if (recovery?.active != null && message.requiresRecoveryReadBarrier()) {
                    val actor = requireNotNull(directory[endpointId]).profile.id
                    val isHost = hosted != null
                    val admitted = if (isHost) endpointId in requireNotNull(hosted).endpoints else client?.hostEndpoint == endpointId
                    require(admitted) {
                        if (isHost) "Accept an activity invitation first." else "Only the admitted host may request shared assets."
                    }
                    recovery.launchRecovery {
                        val proof = if (isHost) recovery.authorizeRead(actor) else recovery.authorizeProviderRead()
                        operations.withLock {
                            recovery.requireReadProof(proof)
                            if (message.activityId == (hosted?.id ?: client?.id)) canvasBridge.receive(endpointId, message)
                        }
                    }
                } else {
                    canvasBridge.receive(endpointId, message)
                }
            }
        }
    }

    /** Role transitions share the repository's serialized lock and retain its private state ownership. */
    private class HandoffTransitions(
        private val owner: NearbyRoomRepository,
    ) {
        suspend fun promote(promotion: HandoffPromotion) {
            with(owner) {
                val profile = ownProfile()
                val targetId = promotion.activityId
                val members = promotion.members
                val replacement = NearbyHostedActivity.fromHandoff(profile, targetId, members, promotion.credentials)
                queueHistoryCheckpoint()
                history.flushNow().getOrThrow()
                canvasBridge.activateHandoffHost(
                    replacement.id,
                    Participant(profile.id, profile.displayName),
                    members.mapValues { Participant(it.value.id, it.value.displayName) },
                    promotion.document,
                )
                admission.cancel()
                client = null
                hosted = replacement
                recovery?.reset()
                recovery?.membershipChanged()
                acceptedActivityId = null
                mutableState.value = replacement.asRoomState()
                queueHistoryCheckpoint()
                publishPeople()
            }
        }

        suspend fun rebind(rebind: HandoffRebind) {
            with(owner) {
                recovery?.reset()
                installClient(rebind)
            }
        }

        private suspend fun installClient(rebind: HandoffRebind) {
            with(owner) {
                queueHistoryCheckpoint()
                history.flushNow().getOrThrow()
                canvasBridge.end()
                hosted = null
                val targetId = rebind.activityId
                val successorId = rebind.hostProfileId
                val replacement = NearbyClientActivity.fromHandoff(targetId, successorId, rebind.endpoint, rebind.credential)
                client = replacement
                acceptedActivityId = null
                val participantId = ownProfile().id
                mutableState.value = DrawingRoomState(status = RoomConnectionStatus.CONNECTING, participantId = participantId)
                // Establish the target epoch before the granted recovery readiness is resumed.
                canvasBridge.configureClient(
                    targetId,
                    participantId,
                    rebind.endpoint,
                    CanvasDocument(targetId),
                    hostProfileId = successorId,
                )
                admission.watch(replacement)
                publishPeople()
                directory.send(rebind.endpoint, ActivityResumeRequest(targetId, rebind.credential))
            }
        }

        suspend fun rebindRecovery(rebind: NearbyCrashRecoveryRebind) {
            with(owner) {
                handoff.clear()
                installClient(HandoffRebind(rebind.activityId, rebind.hostProfileId, rebind.endpoint, rebind.credential))
            }
        }

        suspend fun finishSource() {
            with(owner) {
                recovery?.reset()
                queueHistoryCheckpoint()
                history.flushNow().getOrThrow()
                canvasBridge.end()
                hosted = null
                client = null
                acceptedActivityId = null
                admission.cancel()
                mutableState.value = DrawingRoomState()
            }
        }
    }

    /** Legacy callers enter the same canonical queue; no raw legacy mutation can bypass the durable majority. */
    private class ReplicatedLegacyActions(
        private val owner: NearbyRoomRepository,
    ) {
        suspend fun send(
            stroke: DrawingStroke,
            generation: Long,
        ): Result<Unit> =
            with(owner) {
                backgroundExecutor.execute {
                    val command =
                        operations.withLock {
                            requireConnectedCanvas()
                            require(stroke.authorId == ownProfile().id)
                            command(stroke, generation)
                        }
                    canvasSubmission.submit(command).getOrThrow()
                    Result.success(Unit)
                }
            }

        suspend fun clear(): Result<Unit> =
            with(owner) {
                backgroundExecutor.execute {
                    operations.withLock { require(state.value.isHost) { "Only the host may clear this huddle." } }
                    canvasSubmission.submit(CanvasCommand.Clear).getOrThrow()
                    Result.success(Unit)
                }
            }

        suspend fun receive(
            endpoint: String,
            request: ActivityStrokeRequest,
        ) = with(owner) {
            val host = requireNotNull(hosted?.takeIf { it.id == request.activityId })
            require(endpoint in host.endpoints) { "Accept an activity invitation before drawing." }
            val actor = requireNotNull(directory[endpoint]).profile.id
            val intent = command(request.stroke.asDomain(actor), request.generation)
            val operation = CanvasOperation(uuid4().toString(), request.generation, intent)
            canvasBridge.receive(endpoint, CanvasOperationRequest(request.activityId, CanvasDocumentCodec.encodeOperation(operation)))
        }

        private fun command(
            stroke: DrawingStroke,
            generation: Long,
        ): CanvasCommand =
            with(owner) {
                val document = canvasState.value.document
                require(generation == document.generation) { "The canvas was cleared; start a new stroke." }
                val previous = document.elements.singleOrNull { it.id == stroke.id }
                val element = CanvasDocument.fromLegacy(DrawingBoard(strokes = listOf(stroke)), document.id).elements.single()
                if (previous == null) {
                    CanvasCommand.Add(element.copy(version = 0))
                } else {
                    require(previous.authorId == stroke.authorId && previous.content is CanvasContent.Ink)
                    val old = previous.content
                    val next = element.content as CanvasContent.Ink
                    require(old.colorArgb == next.colorArgb && old.width == next.width && next.points.take(old.points.size) == old.points) {
                        "A legacy stroke may only extend its accepted prefix."
                    }
                    CanvasCommand.Update(previous.id, previous.version, element.copy(version = previous.version, zIndex = previous.zIndex))
                }
            }
    }

    /** Recovery callbacks retain this repository's private admission owner and never await a vote under its mutex. */
    private class RecoveryLifecycle(
        private val owner: NearbyRoomRepository,
        private val storage: CanvasStorageRepository?,
        private val lineages: CanvasHuddleLineageRepository?,
    ) {
        var beforeReplacement: suspend () -> Unit = {}
        private var retainedCheckpoints: CanvasRecoveryCheckpointRepository? = null

        fun create(
            checkpoints: CanvasRecoveryCheckpointRepository,
            clock: () -> Long,
        ): NearbyCrashRecovery =
            with(owner) {
                retainedCheckpoints = checkpoints
                val durableStorage = requireNotNull(storage) { "Recovery requires durable canvas archives." }
                val archive = NearbyRecoveryArchive(durableStorage, lineages, ::ownProfile)
                NearbyCrashRecovery(
                    scope,
                    operations,
                    directory,
                    checkpoints,
                    NearbyCrashRecoveryBinding(
                        ::ownProfile,
                        { hosted },
                        { client },
                        { state.value },
                        { canvasState.value.document },
                        archive::ancestry,
                        canvasBridge::pauseRecoveryAndDrain,
                        canvasBridge::setRecoveryReady,
                        canvasBridge::resumeRecovery,
                        archive::seal,
                        ::activate,
                        handoffTransitions::rebindRecovery,
                        { beforeReplacement() },
                        ::ended,
                        ::showError,
                        canvasBridge::refineSubmittedInk,
                    ),
                    clock,
                )
            }

        suspend fun salvage() =
            with(owner) {
                val profile = peopleState.value.profile ?: return@with
                val checkpoints = retainedCheckpoints ?: return@with
                val archive = NearbyRecoveryArchive(requireNotNull(storage), lineages, ::ownProfile)
                // Each iteration holds only one full row. No stored endpoint or credential can recreate a voting context.
                var offset = 0
                while (true) {
                    val row = checkpoints.retained(profile.id, offset).getOrThrow() ?: break
                    val configuration = NearbyCrashRecoveryCodec.configuration(row.configurationJson)
                    val value = NearbyCrashRecoveryCodec.value(row.committedValueJson)
                    checkpoints.fence(row.id).getOrThrow()
                    archive.salvage(value, configuration.members)
                    offset++
                }
            }

        suspend fun remove(profileId: String): Result<Unit> =
            with(owner) {
                backgroundExecutor.execute {
                    val host =
                        operations.withLock {
                            require(handoff.projection == null) { "Finish hosting transfer before changing the group." }
                            requireNotNull(hosted) { "There is no huddle to change." }
                        }
                    val recovery = recovery
                    if (recovery != null && host.studio.phase == NearbyActivityPhase.CANVAS) {
                        operations.withLock {
                            require(profileId != ownProfile().id && host.admittedProfiles.any { it.id == profileId }) {
                                "Choose another admitted person to remove."
                            }
                        }
                        recovery.change {
                            require(hosted === host && handoff.projection == null)
                            host.withdraw(profileId)?.let { canvasBridge.disconnected(it, revoked = true) }
                            publishHostedState()
                            broadcast(host.membership)
                        }
                    } else {
                        operation {
                            require(handoff.projection == null) { "Finish hosting transfer before changing the group." }
                            val host = requireNotNull(hosted) { "There is no waiting room." }
                            studioMembership.withdraw(host, profileId)
                            if (host.studio.profileIds.isEmpty()) {
                                canvasBridge.end()
                                hosted = null
                                mutableState.value = DrawingRoomState()
                            } else {
                                publishHostedState()
                                broadcast(host.membership)
                            }
                        }.getOrThrow()
                    }
                    Result.success(Unit)
                }
            }

        suspend fun leave(): Result<Unit> =
            with(owner) {
                backgroundExecutor.execute {
                    val recovery = recovery
                    val end =
                        if (recovery == null) {
                            true
                        } else {
                            backgroundExecutor
                                .execute { Result.success(recovery.prepareDeparture()) }
                                .onFailure { operations.withLock { showError(it) } }
                                .getOrDefault(false)
                        }
                    recovery?.leaveLocally()
                    operation {
                        queueHistoryCheckpoint()
                        history.flushNow().getOrThrow()
                        handoff.beforeLeave()
                        if (end) hosted?.let { host -> host.endpoints.forEach { safeSend(it, ActivityEndedResponse(host.id)) } }
                        if (recovery == null) client?.let { safeSend(it.hostEndpoint, ActivityLeaveRequest(it.id)) }
                        invitations.cancelOutgoing()
                        history.flushNow().getOrThrow()
                        canvasBridge.revokeFilePersistence()
                        canvasBridge.end()
                        recovery?.reset()
                        hosted = null
                        client = null
                        acceptedActivityId = null
                        admission.cancel()
                        mutableState.value = DrawingRoomState()
                        mutablePeople.update { it.copy(error = null) }
                    }.getOrThrow()
                    Result.success(Unit)
                }
            }

        suspend fun game(
            action: String,
            id: String,
            value: String,
        ): Result<Unit> =
            with(owner) {
                backgroundExecutor.execute {
                    val recovery = recovery
                    val isHost = operations.withLock { hosted != null }
                    val proof = if (recovery?.active != null && isHost) recovery.authorizeRead(ownProfile().id) else null
                    if (proof != null) operations.withLock { requireNotNull(recovery).requireReadProof(proof) }
                    canvasOperation { game(action, id, value) }.getOrThrow()
                    Result.success(Unit)
                }
            }

        private suspend fun ended(activityId: String) =
            with(owner) {
                if (activityId != (hosted?.id ?: client?.id)) return@with
                queueHistoryCheckpoint()
                history.flushNow().getOrThrow()
                canvasBridge.revokeFilePersistence()
                canvasBridge.end()
                handoff.clear()
                recovery?.reset()
                hosted = null
                client = null
                acceptedActivityId = null
                admission.cancel()
                mutableState.value = DrawingRoomState()
                publishPeople()
            }

        private suspend fun activate(activation: NearbyCrashRecoveryActivation) =
            with(owner) {
                val profile = ownProfile()
                val document = activation.document
                val replacement =
                    NearbyHostedActivity.fromRecovery(
                        profile,
                        document.id,
                        activation.members,
                        activation.credentials,
                        activation.dormantProfiles,
                    )
                queueHistoryCheckpoint()
                history.flushNow().getOrThrow()
                canvasBridge.activateRecoveredHost(
                    replacement.id,
                    Participant(profile.id, profile.displayName),
                    activation.members.mapValues { Participant(it.value.id, it.value.displayName) },
                    document,
                    activation.sourceDocument,
                    activation.ancestors,
                )
                handoff.clear()
                admission.cancel()
                client = null
                hosted = replacement
                acceptedActivityId = null
                mutableState.value = replacement.asRoomState()
                queueHistoryCheckpoint()
                publishPeople()
            }
    }

    /** Retains foreground intent; native readiness is generation-tagged and all startup IO is asynchronous. */
    private class ProfileDiscovery(private val owner: NearbyRoomRepository) {
        private var maintenance: Job? = null
        private var startup: Job? = null
        private var requested = false
        private var generation = 0L
        private var failures = 0
        private var retryAt: Long? = null
        private var startingAt: Long? = null

        fun isRequested(): Boolean = requested

        fun changed(event: NearbyTransportEvent.DiscoveryStateChanged) = with(owner) {
            if (!requested || event.generation != generation) return@with
            val status = when (event.phase) {
                NearbyDiscoveryPhase.WAITING_PERMISSION -> NearbyDiscoveryStatus.WAITING_PERMISSION
                NearbyDiscoveryPhase.WAITING_RADIO -> NearbyDiscoveryStatus.WAITING_RADIO
                NearbyDiscoveryPhase.STARTING -> NearbyDiscoveryStatus.STARTING
                NearbyDiscoveryPhase.READY -> NearbyDiscoveryStatus.READY
                NearbyDiscoveryPhase.FAILED -> NearbyDiscoveryStatus.FAILED
                NearbyDiscoveryPhase.STOPPED -> NearbyDiscoveryStatus.STOPPED
            }
            if (mutablePeople.value.discoveryStatus != status) diagnostics.phase(status, generation)
            mutablePeople.update { it.copy(discoveryStatus = status, discoveryGeneration = generation) }
            startingAt = if (event.phase == NearbyDiscoveryPhase.STARTING) discoveryClock() else null
            when (event.phase) {
                NearbyDiscoveryPhase.READY -> ready()
                NearbyDiscoveryPhase.FAILED, NearbyDiscoveryPhase.STOPPED -> failed(
                    NearbyTransportEvent.Failure(event.message ?: "Huddle is restarting its nearby search.", discoveryStopped = true,
                        discoveryRetryable = event.retryable),
                )
                NearbyDiscoveryPhase.WAITING_PERMISSION, NearbyDiscoveryPhase.WAITING_RADIO -> {
                    retryAt = null
                    mutablePeople.update { it.copy(isDiscovering = false, isRestartingDiscovery = true) }
                    event.message?.let { discoveryErrors.record(NearbyTransportEvent.Failure(it)) }
                }
                NearbyDiscoveryPhase.STARTING -> mutablePeople.update { it.copy(isDiscovering = false, isRestartingDiscovery = true) }
            }
        }

        fun failed(event: NearbyTransportEvent.Failure) = with(owner) {
            if (!requested && event.discoveryStopped) return@with
            discoveryErrors.record(event)
            if (event.discoveryStopped) {
                startingAt = null
                mutablePeople.update { it.copy(isDiscovering = false, canRestartDiscovery = transport.canRestartDiscovery,
                    discoveryStatus = NearbyDiscoveryStatus.FAILED) }
                if (event.discoveryRetryable && transport.canRestartDiscovery) scheduleRetry() else {
                    retryAt = null
                    mutablePeople.update { it.copy(isRestartingDiscovery = false) }
                }
            }
        }

        fun startFailed(error: Throwable) = with(owner) {
            discoveryErrors.record(NearbyTransportEvent.Failure(error.message ?: "Huddle could not start searching."))
        }

        fun ready() = with(owner) {
            if (!requested) return@with
            retryAt = null
            startingAt = null
            failures = 0
            mutablePeople.update { it.copy(isDiscovering = true, isRestartingDiscovery = false,
                discoveryStatus = NearbyDiscoveryStatus.READY, discoveryGeneration = generation) }
            discoveryErrors.discoveryReady()
        }

        private fun scheduleRetry() = with(owner) {
            if (!requested || retryAt != null) return@with
            val delay = (DISCOVERY_MAINTENANCE_MILLIS * (1L shl failures.coerceAtMost(5))).coerceAtMost(30_000L)
            failures += 1
            retryAt = discoveryClock() + delay
            mutablePeople.update { it.copy(isRestartingDiscovery = true, discoveryStatus = NearbyDiscoveryStatus.RETRYING) }
            maintain()
        }

        private suspend fun attemptStart() = with(owner) {
            retryAt = null
            generation++
            val attempt = generation
            val announcement = NearbyProtocol.announcement(ownProfile().id)
            mutablePeople.update { it.copy(isDiscovering = false, isRestartingDiscovery = true,
                discoveryStatus = NearbyDiscoveryStatus.STARTING, discoveryGeneration = attempt) }
            startingAt = discoveryClock()
            diagnostics.record(NearbyDiagnosticEvent.DISCOVERY_RESTART)
            startup?.cancel()
            val dispatched = CompletableDeferred<Unit>()
            currentCoroutineContext()[NearbyDeliveryBatch]?.retain(dispatched)
            startup = scope.launch {
                try {
                    transport.startDiscovery(announcement, attempt)
                    if (!transport.awaitsDiscoveryReady) operations.withLock {
                        if (requested && generation == attempt) ready()
                    }
                    dispatched.complete(Unit)
                } catch (error: Exception) {
                    if (error is CancellationException) {
                        dispatched.completeExceptionally(StaleNearbyDelivery())
                        throw error
                    }
                    operations.withLock {
                        if (requested && generation == attempt) failed(NearbyTransportEvent.Failure(
                            error.message ?: "Huddle could not restart searching.", discoveryStopped = true,
                            discoveryRetryable = error !is NearbyDiscoveryBlockedException,
                        ))
                    }
                    dispatched.completeExceptionally(error)
                }
            }
        }

        fun cancelMaintenance() {
            maintenance?.cancel()
            maintenance = null
            startup?.cancel()
            startup = null
        }

        private fun maintain() {
            if (maintenance?.isActive == true) return
            maintenance = owner.scope.launch {
                while (true) {
                    delay(DISCOVERY_MAINTENANCE_MILLIS.milliseconds)
                    with(owner) {
                        operations.withLock {
                            if (closing.value || !requested) return@launch
                            if (startingAt?.let { discoveryClock() - it >= DISCOVERY_START_DEADLINE_MILLIS } == true) {
                                failed(NearbyTransportEvent.Failure("Huddle is restarting its nearby search.", discoveryStopped = true))
                            }
                            if (retryAt?.let { discoveryClock() >= it } == true) attemptStart()
                            val profile = peopleState.value.profile ?: return@launch
                            publicEffects(directory.maintainPublicProfiles(profile))
                            if (peopleState.value.isDiscovering) {
                                directory.retryDiscovery(profile) { /* Public probes retry independently of activity errors. */ }
                            }
                            publishPeople()
                        }
                    }
                }
            }
        }

        suspend fun initialize() = with(owner) {
            mutablePeople.update { it.copy(isLoadingProfile = true) }
            try {
                mutablePeople.update { it.copy(profile = profileRepository.load().getOrThrow(), error = null) }
            } finally {
                mutablePeople.update { it.copy(isLoadingProfile = false) }
            }
        }

        suspend fun save(name: String, photoBytes: List<Byte>, orbColor: OrbColor) = with(owner) {
            val previousId = peopleState.value.profile?.id
            val profile = profileRepository.save(name, photoBytes, orbColor).getOrThrow()
            mutablePeople.update { it.copy(profile = profile, isLoadingProfile = false, error = null) }
            hosted?.updateOwner(profile)
            if (state.value.isHost) publishHostedState()
            if (requested && previousId != profile.id) attemptStart()
            publicEffects(directory.updatePublicProfile(profile))
            hosted?.takeIf { state.value.isHost }?.let { broadcast(it.membership) }
        }

        suspend fun start() = with(owner) {
            require(transport.isSupported) { "Nearby connections are unavailable on this device." }
            val profile = ownProfile()
            requested = true
            failures = 0
            maintain()
            // A healthy scanner owns live BLE sockets; refreshing it would discard peers rather than improve discovery.
            if (!peopleState.value.isDiscovering) attemptStart()
            directory.retryVisible(profile) { /* A failed public-profile probe is retried automatically. */ }
        }

        suspend fun stop() = with(owner) {
            require(handoff.projection == null) { "Finish hosting transfer before stopping nearby discovery." }
            requested = false
            generation++
            retryAt = null
            startingAt = null
            failures = 0
            mutablePeople.update { it.copy(isDiscovering = false, isRestartingDiscovery = false,
                discoveryStatus = NearbyDiscoveryStatus.STOPPED, discoveryGeneration = generation) }
            cancelMaintenance()
            val activityPeers = hosted?.endpoints.orEmpty() + listOfNotNull(client?.hostEndpoint)
            directory.stopDiscovery(activityPeers, ::disconnected)
        }
    }

    /** Handles only the currently admitted host's updates; the repository lock orders every callback. */
    private class AdmittedHostUpdates(
        private val owner: NearbyRoomRepository,
    ) {
        fun pending(
            person: NearbyPerson,
            message: ActivityAdmissionPendingResponse,
        ) = with(owner) {
            val activity = client?.takeIf { it.id == message.activityId } ?: return@with
            activity.requireHost(person, message.activityId)
            if (activity.recoveryPending()) admission.watch(activity, configuringRecovery = true)
        }

        suspend fun hostUpdate(
            person: NearbyPerson,
            update: ActivityHostResponse,
        ) {
            with(owner) {
                val activity = client?.takeIf { it.id == update.activityId } ?: return@with
                clientConnection.hostUpdate(activity, person, update, ::ownProfile)
            }
        }

        suspend fun phaseUpdate(
            person: NearbyPerson,
            update: ActivityPhaseResponse,
        ) {
            with(owner) {
                val activity = client?.takeIf { it.id == update.activityId } ?: return@with
                clientConnection.phaseUpdate(activity, person, update, ::ownProfile)
            }
        }

        suspend fun ended(
            person: NearbyPerson,
            message: ActivityEndedResponse,
        ) {
            with(owner) {
                invitations.incoming
                    .filter { it.activityId == message.activityId && it.endpointId == person.endpointId }
                    .forEach { invitations.removeIncoming(it.id) }
                if (client?.id == message.activityId && client?.hostProfileId == person.profile.id) {
                    requireNotNull(client).requireHost(person, message.activityId)
                    if (recovery?.active != null && recovery.endedActivityId != message.activityId) return@with
                    queueHistoryCheckpoint()
                    history.flushNow().onFailure(::showError)
                    canvasBridge.revokeFilePersistence()
                    canvasBridge.end()
                    handoff.clear()
                    recovery?.reset()
                    client = null
                    acceptedActivityId = null
                    admission.cancel()
                    mutableState.value = DrawingRoomState()
                }
                publishPeople()
            }
        }
    }

    private suspend fun operation(
        onFailure: (Throwable) -> Unit = ::showError,
        awaitDelivery: Boolean = false,
        afterDelivery: suspend () -> Unit = {},
        block: suspend () -> Unit,
    ): Result<Unit> =
        backgroundExecutor
            .execute {
                val deliveries = NearbyDeliveryBatch()
                var completed = false
                try {
                    suspend fun mutate() {
                        operations.withLock {
                            check(!closing.value) { "This nearby session has closed." }
                            try { block() } finally { publishPeople() }
                        }
                    }
                    if (awaitDelivery) withContext(deliveries) { mutate() } else mutate()
                    if (awaitDelivery) deliveries.delivered()
                    operations.withLock {
                        check(!closing.value) { "This nearby session has closed." }
                        afterDelivery()
                        publishPeople()
                    }
                    completed = true
                } finally {
                    if (!completed) deliveries.cancel()
                }
                Result.success(Unit)
            }.onFailure { error -> operations.withLock { onFailure(error) } }

    private fun isActivityEndpoint(endpoint: String): Boolean =
        endpoint in hosted?.endpoints.orEmpty() || endpoint == client?.hostEndpoint ||
            invitations.incoming.any { it.endpointId == endpoint } || invitations.outgoing.any { it.endpointId == endpoint }

    private fun showError(error: Throwable) {
        discoveryErrors.supersede()
        val message = error.message?.take(MAX_ERROR_LENGTH) ?: "Nearby could not complete this action."
        mutablePeople.update { it.copy(error = message) }
        if (client != null && state.value.status == RoomConnectionStatus.CONNECTING) {
            mutableState.update { it.copy(status = RoomConnectionStatus.DISCONNECTED, error = message) }
        }
    }
}

private const val MAX_ERROR_LENGTH = 200
private const val DISCOVERY_MAINTENANCE_MILLIS = 1_000L

private fun CanvasWireMessage.isEditingRequest(): Boolean =
    when (this) {
        is CanvasOperationRequest -> submittedInk?.origin != false
        is CanvasGameRequest, is CanvasTextRequest -> true
        is CanvasPreviewRequest -> element != null
        else -> false
    }

private fun nativeRecoveryClock(): () -> Long {
    val started = TimeSource.Monotonic.markNow()
    return { started.elapsedNow().inWholeMilliseconds }
}

private const val DISCOVERY_START_DEADLINE_MILLIS = 10_000L
