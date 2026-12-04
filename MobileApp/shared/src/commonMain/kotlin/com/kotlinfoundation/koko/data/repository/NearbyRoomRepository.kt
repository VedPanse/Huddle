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
import com.kotlinfoundation.koko.data.source.nearby.CanvasGameRequest
import com.kotlinfoundation.koko.data.source.nearby.CanvasOperationRequest
import com.kotlinfoundation.koko.data.source.nearby.CanvasPreviewRequest
import com.kotlinfoundation.koko.data.source.nearby.CanvasRoomBridge
import com.kotlinfoundation.koko.data.source.nearby.CanvasTextRequest
import com.kotlinfoundation.koko.data.source.nearby.CanvasWireMessage
import com.kotlinfoundation.koko.data.source.nearby.InvitationCancelledResponse
import com.kotlinfoundation.koko.data.source.nearby.NearbyCrashRecoveryCodec
import com.kotlinfoundation.koko.data.source.nearby.NearbyCrashRecoveryMessage
import com.kotlinfoundation.koko.data.source.nearby.NearbyHostedActivity
import com.kotlinfoundation.koko.data.source.nearby.NearbyMessage
import com.kotlinfoundation.koko.data.source.nearby.NearbyTransport
import com.kotlinfoundation.koko.data.source.nearby.NearbyTransportEvent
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
import com.kotlinfoundation.koko.domain.model.nearby.NearbyPeopleState
import com.kotlinfoundation.koko.domain.model.nearby.NearbyPerson
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.TimeSource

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
    canvasClock: () -> Long = {
        kotlin.time.Clock.System
            .now()
            .toEpochMilliseconds()
    },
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
    private val canvasProgress: NearbyCanvasProgress =
        NearbyCanvasProgress(
            operations,
            discoveryClock,
            { closing.value },
            ::isActivityEndpoint,
            { canvasState.value.document.id },
            { client },
            { recovery?.active?.lastProposalProgress ?: 0L },
        )
    val diagnosticState = diagnostics.state
    private val outboundAuthority: NearbyOutboundAuthority =
        NearbyOutboundAuthority(
            { hosted },
            { client },
            { groupPreparation.activity },
            { recovery },
            { canvasState.value.document },
            { endpoint -> directory[endpoint]?.profile?.id },
            { invitations },
            { message, endpoint -> canvasBridge.outgoingInkCurrent(message, endpoint) },
        )
    private val outbound: NearbyOutboundScheduler =
        NearbyOutboundScheduler(
            scope,
            transport,
            outboundAuthority::capture,
            validate = { guard -> operations.withLock { !closing.value && guard.current() } },
            failure = { endpoint, error ->
                operations.withLock {
                    if (!closing.value && isActivityEndpoint(endpoint)) showError(error)
                }
            },
            diagnostics = diagnostics,
            nowMillis = discoveryClock,
            frameProgress = canvasProgress::frameDelivered,
        )
    private val publicDelivery: NearbyPublicDelivery =
        NearbyPublicDelivery(
            scope,
            operations,
            { directory },
            { closing.value },
            diagnostics,
            { update -> activityPackets.publicProfile(update.endpointId, update.profile) },
            { update ->
                invitations.refresh(NearbyPerson(update.endpointId, update.profile))
                hosted?.updateProfile(update.endpointId, update.profile)
                publishPeople()
            },
            ::disconnectInvalidPeer,
        )
    private val directory: NearbyPeerDirectory =
        NearbyPeerDirectory(transport, discoveryClock, outbound, publicDelivery::commands, canvasProgress::frameReceived)
    private val canvasBridge: CanvasRoomBridge =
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
    private val operationRunner = NearbyOperationRunner(backgroundExecutor, operations, { closing.value }, ::publishPeople, ::showError)
    private val history = NearbyHistoryCheckpoint(historyRepository, scope, operations, { closing.value }, ::showError)
    private var acceptedActivityId: String? = null
    private val clientConnection =
        NearbyClientConnection(directory, canvasConfiguration, admission, mutableState, ::publishPeople, ::queueHistoryCheckpoint)
    private val studioInviter: NearbyStudioInviter =
        NearbyStudioInviter(
            directory,
            studioMembership,
            canvasBridge,
            history,
            ::ownProfile,
            { groupPreparation.activity != null },
            { handoff.projection != null },
            { client != null },
            { transport.isSupported && peopleState.value.isDiscovering && !peopleState.value.isLoadingProfile },
            { hosted },
            { hosted = it },
            ::publishHostedState,
        )
    private val activityPackets = ActivityPackets(this)
    private val groupPreparation =
        NearbyGroupPreparation(
            operations,
            operationRunner,
            groupStart,
            ::ownProfile,
            ::publishPeople,
            hasDiscovery = { transport.isSupported && peopleState.value.isDiscovering && !peopleState.value.isLoadingProfile },
            isIdle = { state.value.status == RoomConnectionStatus.IDLE && hosted == null && client == null },
            hasPendingInvites = { invitations.outbox.pending.isNotEmpty() || invitations.inbox.pending.isNotEmpty() },
            requireHistoryCapacity = { history.requireCapacity(null) },
            promote = { activity ->
                check(hosted == null && client == null) { "This group preparation changed." }
                hosted = activity
            },
            publishHosted = {
                publishHostedState()
                recovery?.membershipChanged()
            },
            receiveAnswer = { endpoint, answer -> activityPackets.answer(endpoint, answer) },
            clearError = { mutablePeople.update { it.copy(error = null) } },
        )
    private val handoffTransitions = HandoffTransitions(this)
    private val profileDiscovery =
        NearbyProfileDiscovery(
            scope,
            operations,
            transport,
            mutablePeople,
            discoveryErrors,
            discoveryClock,
            diagnostics,
            directory,
            closing,
            publicDelivery::apply,
            ::publishPeople,
            beforeStop = {
                require(handoff.projection == null) { "Finish hosting transfer before stopping nearby discovery." }
                hosted?.endpoints.orEmpty() + listOfNotNull(client?.hostEndpoint)
            },
            disconnected = ::disconnected,
        )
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
        NearbyCanvasSubmission(backgroundExecutor, operations, canvasBridge, recoveryClock, canvasProgress::confirmationProgress) {
            check(!closing.value) { "This nearby session has closed." }
            canvasRequests.requireConnectedCanvas()
            require(handoff.permitsLocalEdits) { "Wait until hosting transfer finishes before editing." }
        }
    private val admittedHostUpdates = AdmittedHostUpdates(this)
    private val canvasRequests =
        NearbyCanvasRequests(
            backgroundExecutor,
            operations,
            operationRunner,
            canvasBridge,
            { hosted?.id ?: client?.id },
            { (hosted?.studio?.phase ?: client?.phase) == NearbyActivityPhase.CANVAS },
            { state.value.status == RoomConnectionStatus.CONNECTED },
            { handoff.permitsLocalEdits },
        )
    private val legacyActions =
        NearbyLegacyCanvasActions(
            backgroundExecutor,
            operations,
            { canvasRequests.requireConnectedCanvas() },
            ::ownProfile,
            { state.value.isHost },
            { hosted },
            { canvasState.value.document },
            directory,
            canvasBridge,
            canvasSubmission,
        )
    private val recoveryLifecycle = RecoveryLifecycle(this, canvasStorage, canvasLineages)
    private val recovery = recoveryCheckpoints?.let { recoveryLifecycle.create(it, recoveryClock) }
    val recoveryState = recovery?.state ?: MutableStateFlow(NearbyCrashRecoveryState()).asStateFlow()

    /** The editor preserves unaccepted intentions privately before a new native activity replaces it. */
    fun setBeforeRecoveryReplacement(callback: suspend () -> Unit) {
        recoveryLifecycle.beforeReplacement = callback
    }

    private val connectionLifecycle: NearbyConnectionLifecycle =
        NearbyConnectionLifecycle(
            closing,
            profileDiscovery,
            outbound,
            history,
            { recovery },
            scope,
            handoff,
            transport,
            operations,
            ::queueHistoryCheckpoint,
            ::showError,
            canvasBridge,
            { client },
            { hosted },
            invitations,
            directory,
            publicDelivery,
            clientConnection,
            { client = null },
            ::publishHostedState,
            ::broadcast,
            ::publishPeople,
        )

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
            publicDelivery::apply,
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
        operationRunner.operation {
            require(invitations.outbox.pending.isEmpty() && invitations.inbox.pending.isEmpty()) {
                "Finish pending invitations before transferring hosting."
            }
            handoff.request(profileId)
        }

    suspend fun acceptHostHandoff(proposalId: String): Result<Unit> = operationRunner.operation { handoff.accept(proposalId) }

    suspend fun rejectHostHandoff(proposalId: String): Result<Unit> = cancelHostHandoff(proposalId)

    suspend fun cancelHostHandoff(proposalId: String): Result<Unit> = operationRunner.operation { handoff.cancel(proposalId) }

    /** Called only after the runtime drains edits and flushes the checkpoint requested by this phase. */
    suspend fun confirmHostHandoffQuiesced(proposalId: String): Result<Unit> = operationRunner.operation { handoff.quiesced(proposalId) }

    /** The source runtime flushes the final sealed checkpoint before making this irreversible decision. */
    suspend fun commitHostHandoff(proposalId: String): Result<Unit> =
        backgroundExecutor.execute {
            operations.withLock { handoff.freezeCommit(proposalId) }
            recovery?.terminate(NearbyCrashRecoveryTerminalKind.HANDOFF)
            operationRunner.operation { handoff.commit(proposalId) }.getOrThrow()
            Result.success(Unit)
        }

    /** Loads only the saved profile; native radios start only after the UI obtains permission. */
    suspend fun initialize(): Result<Unit> =
        operationRunner.operation {
            loadSavedNearbyProfile(mutablePeople, profileRepository)
            recoveryLifecycle.salvage()
        }

    /** Saves the public identity and refreshes already-discovered peers without admitting them. */
    suspend fun saveProfile(
        name: String,
        photoBytes: List<Byte>,
        orbColor: OrbColor = OrbColor.EMERALD,
    ): Result<Unit> =
        operationRunner.operation {
            val previousId = peopleState.value.profile?.id
            val profile = profileRepository.save(name, photoBytes, orbColor).getOrThrow()
            mutablePeople.update { it.copy(profile = profile, isLoadingProfile = false, error = null) }
            hosted?.updateOwner(profile)
            if (state.value.isHost) publishHostedState()
            if (previousId != profile.id) profileDiscovery.profileIdentityChanged()
            publicDelivery.apply(directory.updatePublicProfile(profile))
            hosted?.takeIf { state.value.isHost }?.let { broadcast(it.membership) }
        }

    /** Starts the native nearby adapter after platform consent; unsupported adapters fail explicitly. */
    suspend fun startDiscovery(): Result<Unit> =
        operationRunner.operation(
            { error -> discoveryErrors.record(NearbyTransportEvent.Failure(error.message ?: "Huddle could not start searching.")) },
            awaitDelivery = true,
        ) { profileDiscovery.start() }

    /** Stops public discovery while retaining the channels used by the current activity. */
    suspend fun stopDiscovery(): Result<Unit> = operationRunner.operation { profileDiscovery.stop() }

    /** Immediately offers studio admission; canvas access is a later host-controlled transition. */
    suspend fun invite(endpointId: String): Result<Unit> =
        operationRunner.operation(onFailure = { error ->
            invitations.outbox.pending.filter { it.endpointId == endpointId }.forEach { pending ->
                invitations.outbox.remove(pending.id)
                hosted?.takeIf { it.id == pending.activityId }?.studio?.mark(pending.person.profile.id, NearbyInvitationStatus.FAILED)
            }
            showError(error)
            publishPeople()
        }, awaitDelivery = true) { studioInviter.invite(endpointId) }

    /** Resolves the chosen identity again after leaving. Never attach a new invitation to a subsequent room. */
    suspend fun inviteNewHuddle(profileId: String): Result<Unit> =
        operationRunner.operation(awaitDelivery = true) {
            require(hosted == null && client == null) { "The current huddle changed. Choose a person again." }
            val person =
                directory.people.singleOrNull { it.profile.id == profileId }
                    ?: error("This person is no longer nearby.")
            studioInviter.invite(person.endpointId)
        }

    /** Retries one selected identity against its current native endpoint. */
    suspend fun retryInvitation(profileId: String): Result<Unit> =
        operationRunner.operation(onFailure = { error ->
            invitations.outbox.pending.filter { it.person.profile.id == profileId }.forEach { pending ->
                invitations.outbox.remove(pending.id)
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
            studioInviter.invite(person.endpointId)
        }

    /** Withdraws a pending invite or revokes waiting membership without affecting anyone else's consent. */
    suspend fun removeInvitee(profileId: String): Result<Unit> = recoveryLifecycle.remove(profileId)

    /** Atomically seeds this waiting activity before publishing its one-way canvas transition. */
    suspend fun openHostedCanvas(
        activityId: String,
        profileIds: Set<String>,
        initialDocument: CanvasDocument? = null,
    ): Result<Unit> = operationRunner.operation { openHostedCanvasLocked(activityId, profileIds, initialDocument) }

    /** Compatibility entry point for an already invited studio. */
    suspend fun createHuddle(): Result<Unit> =
        operationRunner.operation {
            val host = requireNotNull(hosted) { "Choose someone nearby before creating a huddle." }
            openHostedCanvasLocked(host.id, host.studio.profileIds, null)
        }

    /** Starts a fresh group from a blank/saved board with fresh activity credentials. */
    suspend fun startGroupHuddle(
        profileIds: Set<String>,
        initialDocument: CanvasDocument? = null,
    ): Result<Unit> = groupPreparation.start(profileIds, initialDocument)

    /** Rich edits use the same admitted native channel as room control messages. */
    suspend fun submitCanvas(
        command: CanvasCommand,
        intentId: String? = null,
    ): Result<Unit> = canvasRequests.submit(command, intentId)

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
    suspend fun flushCanvasCommits(): Result<Unit> = canvasRequests.flushCanvasCommits()

    suspend fun previewCanvas(
        element: CanvasElement?,
        gameId: String? = null,
    ): Result<Unit> = canvasRequests.preview(element, gameId)

    suspend fun previewCanvas(emission: CanvasInkEmission): Result<Unit> = canvasRequests.preview(emission)

    suspend fun presenceCanvas(
        cursor: CanvasPoint?,
        viewport: CanvasBounds,
    ): Result<Unit> = canvasRequests.presence(cursor, viewport)

    suspend fun registerCanvasAsset(asset: CanvasAsset): Result<Unit> = canvasRequests.registerAsset(asset)

    /** File cards request their bytes only after an explicit download action. */
    suspend fun requestCanvasAsset(id: String): Result<Unit> = canvasRequests.requestAsset(id)

    /** Local cleanup remains available while disconnected; obsolete views cannot cancel a new request. */
    suspend fun cancelCanvasAsset(
        id: String,
        expectedActivityId: String? = null,
        expectedGeneration: Long? = null,
    ): Result<Unit> = canvasRequests.cancelCanvasAsset(id, expectedActivityId, expectedGeneration)

    suspend fun sendTextMessage(
        expectedActivityId: String,
        text: String,
    ): Result<Unit> = canvasRequests.sendText(expectedActivityId, text)

    suspend fun canvasGame(
        action: String,
        id: String = "",
        value: String = "",
    ): Result<Unit> = recoveryLifecycle.game(action, id, value)

    /** Requests admission from the selected host and waits for its activity snapshot. */
    suspend fun acceptInvitation(id: String): Result<Unit> =
        operationRunner.operation {
            require(state.value.status == RoomConnectionStatus.IDLE) { "Leave the current activity first." }
            val invitation = requireNotNull(invitations.inbox[id]) { "This invitation is no longer available." }
            history.requireCapacity(invitation.activityId)
            require(directory[invitation.endpointId]?.profile?.id == invitation.person.profile.id) { "This person is no longer nearby." }
            invitations.outbox.cancelAll()
            hosted = null
            canvasBridge.discardUnopened()
            client = NearbyClientActivity(invitation.activityId, invitation.person.profile.id, invitation.endpointId)
            admission.watch(requireNotNull(client))
            mutableState.value = DrawingRoomState(status = RoomConnectionStatus.CONNECTING, participantId = ownProfile().id)
            invitations.inbox.remove(id)
            invitations.inbox.declineRemaining()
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
        operationRunner.operation {
            invitations.inbox.remove(id)?.let { invitations.inbox.decline(it) }
            publishPeople()
        }

    /** Resumes only the previously accepted activity, using its credential and bound host identity. */
    suspend fun reconnect(): Result<Unit> =
        operationRunner.operation {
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
            operationRunner.operation {
                canvasRequests.requireConnectedCanvas()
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
            operationRunner.operation {
                canvasRequests.requireConnectedCanvas()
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

    override fun close(): Unit = connectionLifecycle.close()

    private suspend fun disconnected(endpointId: String): Unit = connectionLifecycle.disconnected(endpointId)

    private suspend fun safeSend(
        endpointId: String,
        message: NearbyMessage,
    ) = connectionLifecycle.safeSend(endpointId, message)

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
                invitations.inbox[message.id]?.takeIf { it.endpointId == endpointId }?.let {
                    invitations.inbox.remove(message.id)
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
                    val person = directory[endpointId]?.profile?.id
                    val credential = person?.let(host::resumeCredential)
                    if (person == null || credential == null) return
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
                val pending = invitations.outbox[answer.id]?.takeIf { it.endpointId == endpointId }
                if (pending != null && groupPreparation.activity?.id == pending.activityId) {
                    require(answer.reason == null || answer.reason == "expired") { "Unsupported invitation answer." }
                    groupPreparation.deferAnswer(endpointId, answer)
                    if (answer.accepted) directory.send(endpointId, ActivityAdmissionPendingResponse(pending.activityId))
                    return
                }
                val recovery = recovery
                if (recovery != null && answer.accepted && hosted?.studio?.phase == NearbyActivityPhase.CANVAS) {
                    val invitation = invitations.outbox[answer.id]?.takeIf { it.endpointId == endpointId } ?: return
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
                canvasRequests.requireConnectedCanvas(requireReady = false)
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
                mutableState.value = replacement.roomState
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
                        operationRunner
                            .operation {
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
                    operationRunner
                        .operation {
                            queueHistoryCheckpoint()
                            history.flushNow().getOrThrow()
                            handoff.beforeLeave()
                            if (end) hosted?.let { host -> host.endpoints.forEach { safeSend(it, ActivityEndedResponse(host.id)) } }
                            if (recovery == null) client?.let { safeSend(it.hostEndpoint, ActivityLeaveRequest(it.id)) }
                            invitations.outbox.cancelAll()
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
                    canvasRequests.canvasOperation { game(action, id, value) }.getOrThrow()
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
                mutableState.value = replacement.roomState
                queueHistoryCheckpoint()
                publishPeople()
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
                invitations.inbox.pending
                    .filter { it.activityId == message.activityId && it.endpointId == person.endpointId }
                    .forEach { invitations.inbox.remove(it.id) }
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

    private fun isActivityEndpoint(endpoint: String): Boolean =
        endpoint in hosted?.endpoints.orEmpty() || endpoint == client?.hostEndpoint ||
            invitations.inbox.pending.any { it.endpointId == endpoint } || invitations.outbox.pending.any { it.endpointId == endpoint }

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
