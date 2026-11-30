package com.kotlinfoundation.koko.data.repository

import com.kotlinfoundation.koko.data.BackgroundExecutor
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
import com.kotlinfoundation.koko.data.source.nearby.CanvasWireMessage
import com.kotlinfoundation.koko.data.source.nearby.InvitationCancelledResponse
import com.kotlinfoundation.koko.data.source.nearby.NearbyHostedActivity
import com.kotlinfoundation.koko.data.source.nearby.NearbyMessage
import com.kotlinfoundation.koko.data.source.nearby.NearbyProtocol
import com.kotlinfoundation.koko.data.source.nearby.NearbyTransport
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
import com.kotlinfoundation.koko.domain.model.canvas.CanvasDocument
import com.kotlinfoundation.koko.domain.model.canvas.CanvasElement
import com.kotlinfoundation.koko.domain.model.canvas.CanvasPoint
import com.kotlinfoundation.koko.domain.model.drawing.DrawingRoomState
import com.kotlinfoundation.koko.domain.model.drawing.DrawingStroke
import com.kotlinfoundation.koko.domain.model.drawing.Participant
import com.kotlinfoundation.koko.domain.model.drawing.RoomConnectionStatus
import com.kotlinfoundation.koko.domain.model.drawing.requireValidDrawingId
import com.kotlinfoundation.koko.domain.model.nearby.NearbyActivityPhase
import com.kotlinfoundation.koko.domain.model.nearby.NearbyInvitationStatus
import com.kotlinfoundation.koko.domain.model.nearby.NearbyPeopleState
import com.kotlinfoundation.koko.domain.model.nearby.NearbyPerson
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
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
) : DrawingSession {
    private val scope = CoroutineScope(SupervisorJob() + dispatcher)
    private val operations = Mutex()
    private val mutableState = MutableStateFlow(DrawingRoomState())
    override val state = mutableState.asStateFlow()
    private val mutablePeople = MutableStateFlow(NearbyPeopleState(isSupported = transport.isSupported))
    val peopleState = mutablePeople.asStateFlow()
    private val directory = NearbyPeerDirectory(transport)
    private val canvasBridge = CanvasRoomBridge(scope, directory::send, assets)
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
    private val history = NearbyHistoryCheckpoint(historyRepository, scope, operations, { closing.value }, ::showError)
    private var acceptedActivityId: String? = null
    private val clientConnection =
        NearbyClientConnection(directory, canvasConfiguration, admission, mutableState, ::publishPeople, ::queueHistoryCheckpoint)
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
                { endpoint, activityId -> guestLeft(endpoint, ActivityLeaveRequest(activityId)) },
                ::publishPeople,
                { message -> showError(IllegalStateException(message)) },
            ),
        )
    private val canvasSubmission =
        NearbyCanvasSubmission(backgroundExecutor, operations, canvasBridge) {
            check(!closing.value) { "This nearby session has closed." }
            requireConnectedCanvas()
            require(handoff.permitsLocalEdits) { "Wait until hosting transfer finishes before editing." }
        }
    private val admittedHostUpdates = AdmittedHostUpdates(this)

    private val messages =
        NearbyMessageRouter(
            directory,
            ::publicProfile,
            ::invitation,
            ::answer,
            ::cancelInvitation,
            ::resume,
            ::hostStroke,
            admittedHostUpdates::hostUpdate,
            admittedHostUpdates::phaseUpdate,
            ::guestLeft,
            admittedHostUpdates::ended,
            ::canvasPacket,
            handoff::receive,
        )

    private val events =
        NearbyEventPump(
            directory,
            peopleState,
            ::ownProfile,
            messages::receive,
            ::disconnected,
            { message -> mutablePeople.update { it.copy(error = message.take(MAX_ERROR_LENGTH)) } },
            operations,
            backgroundExecutor,
            closing,
            ::showError,
            ::disconnectInvalidPeer,
        )

    init {
        scope.launch { events.consume(transport.events) }
        scope.launch { canvasState.collect { operations.withLock { handoff.canvasChanged() } } }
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
    suspend fun commitHostHandoff(proposalId: String): Result<Unit> = operation { handoff.commit(proposalId) }

    /** Loads only the saved profile; native radios start only after the UI obtains permission. */
    suspend fun initialize(): Result<Unit> = operation { profileDiscovery.initialize() }

    /** Saves the public identity and refreshes already-discovered peers without admitting them. */
    suspend fun saveProfile(
        name: String,
        photoBytes: List<Byte>,
        orbColor: OrbColor = OrbColor.EMERALD,
    ): Result<Unit> = operation { profileDiscovery.save(name, photoBytes, orbColor) }

    /** Starts the native nearby adapter after platform consent; unsupported adapters fail explicitly. */
    suspend fun startDiscovery(): Result<Unit> = operation { profileDiscovery.start() }

    /** Stops public discovery while retaining the channels used by the current activity. */
    suspend fun stopDiscovery(): Result<Unit> = operation { profileDiscovery.stop() }

    /** Immediately offers studio admission; canvas access is a later host-controlled transition. */
    suspend fun invite(endpointId: String): Result<Unit> = operation { invitePerson(endpointId) }

    /** Retries one selected identity against its current native endpoint. */
    suspend fun retryInvitation(profileId: String): Result<Unit> =
        operation {
            val host = requireNotNull(hosted) { "There is no studio to retry." }
            require(profileId in host.studio.profileIds) { "Choose this person first." }
            val person =
                directory.people.singleOrNull { it.profile.id == profileId }
                    ?: error("This person is no longer nearby.")
            invitePerson(person.endpointId)
        }

    /** Withdraws a pending invite or revokes waiting membership without affecting anyone else's consent. */
    suspend fun removeInvitee(profileId: String): Result<Unit> =
        operation {
            require(handoff.projection == null) { "Finish hosting transfer before changing the group." }
            val host = requireNotNull(hosted) { "There is no waiting studio." }
            studioMembership.withdraw(host, profileId)
            if (host.studio.profileIds.isEmpty()) {
                canvasBridge.end()
                hosted = null
                mutableState.value = DrawingRoomState()
            } else {
                publishHostedState()
                broadcast(host.membership)
            }
        }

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
    ): Result<Unit> =
        operation {
            require(transport.isSupported && peopleState.value.isDiscovering && !peopleState.value.isLoadingProfile) {
                "Start nearby discovery before creating a huddle."
            }
            require(state.value.status == RoomConnectionStatus.IDLE && hosted == null && client == null) {
                "Leave the current huddle before starting another."
            }
            require(invitations.outgoing.isEmpty() && invitations.incoming.isEmpty()) {
                "Finish the pending invitations before starting another huddle."
            }
            history.requireCapacity(null)
            var published = false
            try {
                groupStart.start(ownProfile(), profileIds, initialDocument) { activity ->
                    hosted = activity
                    publishHostedState()
                    published = true
                }
                mutablePeople.update { it.copy(error = null) }
            } finally {
                if (!published) hosted = null
                publishPeople()
            }
        }

    /** Rich edits use the same admitted native channel as room control messages. */
    suspend fun submitCanvas(command: CanvasCommand): Result<Unit> = canvasOperation { submit(command) }

    /** Native delivery alone is insufficient: this returns the host's canonical acceptance revision. */
    suspend fun submitCanvasConfirmed(command: CanvasCommand): Result<Long> = canvasSubmission.submit(command)

    suspend fun previewCanvas(
        element: CanvasElement?,
        gameId: String? = null,
    ): Result<Unit> = canvasOperation(allowDuringHandoff = element == null) { preview(element, gameId) }

    suspend fun presenceCanvas(
        cursor: CanvasPoint?,
        viewport: CanvasBounds,
    ): Result<Unit> = canvasOperation(allowDuringHandoff = true) { presence(cursor, viewport) }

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

    suspend fun canvasGame(
        action: String,
        id: String = "",
        value: String = "",
    ): Result<Unit> = canvasOperation { game(action, id, value) }

    private suspend fun canvasOperation(
        allowDuringHandoff: Boolean = false,
        block: suspend CanvasRoomBridge.() -> Unit,
    ): Result<Unit> =
        operation {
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

    override suspend fun clearBoard(): Result<Unit> =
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

    override suspend fun leave(): Result<Unit> =
        operation {
            queueHistoryCheckpoint()
            history.flushNow().getOrThrow()
            handoff.beforeLeave()
            hosted?.let { host -> host.endpoints.forEach { safeSend(it, ActivityEndedResponse(host.id)) } }
            client?.let { safeSend(it.hostEndpoint, ActivityLeaveRequest(it.id)) }
            invitations.cancelOutgoing()
            history.flushNow().getOrThrow()
            canvasBridge.end()
            hosted = null
            client = null
            acceptedActivityId = null
            admission.cancel()
            mutableState.value = DrawingRoomState()
            mutablePeople.update { it.copy(error = null) }
        }

    override fun close() {
        if (!closing.compareAndSet(expect = false, update = true)) return
        if (!history.isEnabled) {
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
                    }
                }
            } finally {
                transport.close()
                scope.cancel()
            }
        }
    }

    private suspend fun cancelInvitation(
        endpointId: String,
        message: InvitationCancelledResponse,
    ) {
        requireValidDrawingId(message.id)
        invitations.findIncoming(message.id)?.takeIf { it.endpointId == endpointId }?.let {
            invitations.removeIncoming(message.id)
        }
        publishPeople()
    }

    private suspend fun guestLeft(
        endpointId: String,
        message: ActivityLeaveRequest,
    ) {
        if (endpointId in hosted?.endpoints.orEmpty()) handoff.disconnected(endpointId)
        hosted?.takeIf { it.id == message.activityId }?.let {
            if (it.remove(endpointId, revoke = true)) {
                canvasBridge.disconnected(endpointId, revoked = true)
                publishHostedState()
                broadcast(it.membership)
            }
        }
    }

    private suspend fun publicProfile(
        endpointId: String,
        profile: PeerProfile,
    ) {
        directory.publicProfile(endpointId, profile, ownProfile().id)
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
    }

    private suspend fun invitation(
        person: NearbyPerson,
        request: ActivityInviteRequest,
    ) {
        studioMembership.receive(person, request, state.value.status == RoomConnectionStatus.IDLE)
        publishPeople()
    }

    private suspend fun answer(
        endpointId: String,
        answer: ActivityAnswerRequest,
    ) {
        val host = studioMembership.answer(hosted, endpointId, answer)
        if (host != null) {
            publishHostedState()
            if (host.studio.phase == NearbyActivityPhase.CANVAS) canvasBridge.admitted(endpointId)
            broadcast(host.membership)
        } else {
            publishPeople()
        }
    }

    private suspend fun resume(
        person: NearbyPerson,
        request: ActivityResumeRequest,
    ) {
        val host = requireNotNull(hosted?.takeIf { it.id == request.activityId }) { "This drawing activity has ended." }
        host.resume(person.endpointId, person.profile, request.resumeCredential)
        directory.send(person.endpointId, host.snapshot(person.endpointId))
        publishHostedState()
        if (host.studio.phase == NearbyActivityPhase.CANVAS) canvasBridge.admitted(person.endpointId)
        broadcast(host.membership)
    }

    private suspend fun hostStroke(
        endpointId: String,
        request: ActivityStrokeRequest,
    ) {
        if (!handoff.permitsRemoteEdits(endpointId)) return
        val host = requireNotNull(hosted?.takeIf { it.id == request.activityId }) { "Accept an activity invitation before drawing." }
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

    private suspend fun disconnected(endpointId: String) {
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
        // Admission/send boundary must clean up or reject any transport failure; cancellation remains rethrown.
        @Suppress("TooGenericExceptionCaught")
        try {
            transport.disconnect(endpointId)
        } catch (error: Exception) {
            if (error is CancellationException) throw error
        }
        disconnected(endpointId)
    }

    private fun ownProfile(): PeerProfile = requireNotNull(peopleState.value.profile) { "Save your public profile before looking nearby." }

    private suspend fun invitePerson(endpointId: String) {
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
        val host = requireNotNull(hosted?.takeIf { it.id == activityId }) { "This waiting studio has ended." }
        studioOpening.open(host, ownProfile(), profileIds, initialDocument)
    }

    private suspend fun canvasPacket(
        endpointId: String,
        message: CanvasWireMessage,
    ) {
        if (message.activityId != (hosted?.id ?: client?.id)) return
        // The initial rich snapshot establishes readiness; receiving it only needs admitted activity scope.
        requireConnectedCanvas(requireReady = false)
        if (!handoff.permitsRemoteEdits(endpointId) && message.isEditingRequest()) return
        canvasBridge.receive(endpointId, message)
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
                acceptedActivityId = null
                mutableState.value = replacement.asRoomState()
                queueHistoryCheckpoint()
                publishPeople()
            }
        }

        suspend fun rebind(rebind: HandoffRebind) {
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
                admission.watch(replacement)
                publishPeople()
                directory.send(rebind.endpoint, ActivityResumeRequest(targetId, rebind.credential))
            }
        }

        suspend fun finishSource() {
            with(owner) {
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

    /** Profile publication and radio lifecycle run under the same serialized owner as admission. */
    private class ProfileDiscovery(
        private val owner: NearbyRoomRepository,
    ) {
        suspend fun initialize() {
            with(owner) {
                mutablePeople.update { it.copy(isLoadingProfile = true) }
                try {
                    mutablePeople.update { it.copy(profile = profileRepository.load().getOrThrow(), error = null) }
                } finally {
                    mutablePeople.update { it.copy(isLoadingProfile = false) }
                }
            }
        }

        suspend fun save(
            name: String,
            photoBytes: List<Byte>,
            orbColor: OrbColor,
        ) {
            with(owner) {
                val profile = profileRepository.save(name, photoBytes, orbColor).getOrThrow()
                mutablePeople.update { it.copy(profile = profile, isLoadingProfile = false, error = null) }
                hosted?.updateOwner(profile)
                if (state.value.isHost) publishHostedState()
                if (peopleState.value.isDiscovering) transport.start(NearbyProtocol.announcement(profile.id))
                directory.connectedEndpoints.forEach { safeSend(it, PublicProfileResponse(profile.asResponse())) }
                hosted?.takeIf { state.value.isHost }?.let { broadcast(it.membership) }
            }
        }

        suspend fun start() {
            with(owner) {
                require(transport.isSupported) { "Nearby connections are unavailable on this device." }
                val profile = ownProfile()
                if (!peopleState.value.isDiscovering || peopleState.value.error != null) {
                    mutablePeople.update { it.copy(error = null) }
                    transport.start(NearbyProtocol.announcement(profile.id))
                    mutablePeople.update { it.copy(isDiscovering = true, error = null) }
                }
            }
        }

        suspend fun stop() {
            with(owner) {
                require(handoff.projection == null) { "Finish hosting transfer before stopping nearby discovery." }
                mutablePeople.update { it.copy(isDiscovering = false) }
                val activityPeers = hosted?.endpoints.orEmpty() + listOfNotNull(client?.hostEndpoint)
                directory.stopDiscovery(activityPeers, ::disconnected)
            }
        }
    }

    /** Handles only the currently admitted host's updates; the repository lock orders every callback. */
    private class AdmittedHostUpdates(
        private val owner: NearbyRoomRepository,
    ) {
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
                    queueHistoryCheckpoint()
                    history.flushNow().onFailure(::showError)
                    canvasBridge.end()
                    handoff.clear()
                    client = null
                    acceptedActivityId = null
                    admission.cancel()
                    mutableState.value = DrawingRoomState(error = "The host ended this activity.")
                }
                publishPeople()
            }
        }
    }

    private suspend fun operation(block: suspend () -> Unit): Result<Unit> =
        backgroundExecutor
            .execute {
                operations.withLock {
                    check(!closing.value) { "This nearby session has closed." }
                    try {
                        block()
                    } finally {
                        publishPeople()
                    }
                }
                Result.success(Unit)
            }.onFailure { error -> operations.withLock { showError(error) } }

    private fun showError(error: Throwable) {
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
        is CanvasOperationRequest, is CanvasGameRequest -> true
        is CanvasPreviewRequest -> element != null
        else -> false
    }
