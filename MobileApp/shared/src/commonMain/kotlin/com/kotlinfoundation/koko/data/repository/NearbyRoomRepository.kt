package com.kotlinfoundation.koko.data.repository

import com.benasher44.uuid.uuid4
import com.kotlinfoundation.koko.data.BackgroundExecutor
import com.kotlinfoundation.koko.data.source.nearby.ActivityAnswerRequest
import com.kotlinfoundation.koko.data.source.nearby.ActivityEndedResponse
import com.kotlinfoundation.koko.data.source.nearby.ActivityHostResponse
import com.kotlinfoundation.koko.data.source.nearby.ActivityInviteRequest
import com.kotlinfoundation.koko.data.source.nearby.ActivityLeaveRequest
import com.kotlinfoundation.koko.data.source.nearby.ActivityResumeRequest
import com.kotlinfoundation.koko.data.source.nearby.ActivityStrokeRequest
import com.kotlinfoundation.koko.data.source.nearby.CanvasRoomBridge
import com.kotlinfoundation.koko.data.source.nearby.CanvasWireMessage
import com.kotlinfoundation.koko.data.source.nearby.InvitationCancelledResponse
import com.kotlinfoundation.koko.data.source.nearby.NearbyHostedActivity
import com.kotlinfoundation.koko.data.source.nearby.NearbyMessage
import com.kotlinfoundation.koko.data.source.nearby.NearbyProtocol
import com.kotlinfoundation.koko.data.source.nearby.NearbyTransport
import com.kotlinfoundation.koko.data.source.nearby.NearbyTransportEvent
import com.kotlinfoundation.koko.data.source.nearby.PublicProfileResponse
import com.kotlinfoundation.koko.data.source.nearby.asResponse
import com.kotlinfoundation.koko.data.source.remote.request.drawing.asRequest
import com.kotlinfoundation.koko.data.source.remote.response.drawing.ParticipantsChangedResponse
import com.kotlinfoundation.koko.data.source.remote.response.drawing.RoomErrorResponse
import com.kotlinfoundation.koko.data.source.remote.response.drawing.RoomSnapshotResponse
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
import com.kotlinfoundation.koko.domain.model.nearby.NearbyInvitation
import com.kotlinfoundation.koko.domain.model.nearby.NearbyLimits
import com.kotlinfoundation.koko.domain.model.nearby.NearbyPeopleState
import com.kotlinfoundation.koko.domain.model.nearby.NearbyPerson
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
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

/**
 * Exchanges public nearby profiles independently from explicit, host-authoritative activity admission.
 * One serialized operation stream orders admission snapshots, drawing changes, and peer loss.
 */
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
    val canvasState = canvasBridge.state
    private val invitations = NearbyInvitations(scope, operations, ::safeSend, ::publishPeople)
    private var hosted: NearbyHostedActivity? = null
    private var client: NearbyClientActivity? = null
    private var admissionTimer: Job? = null
    private val closing = MutableStateFlow(false)
    private val history = NearbyHistoryCheckpoint(historyRepository, scope, operations, { closing.value }, ::showError)
    private var acceptedActivityId: String? = null

    init {
        scope.launch {
            transport.events.collect { event ->
                if (closing.value) return@collect
                backgroundExecutor
                    .execute {
                        operations.withLock { handle(event) }
                        Result.success(Unit)
                    }.onFailure { error ->
                        val endpoint =
                            when (event) {
                                is NearbyTransportEvent.BytesReceived -> event.endpointId
                                is NearbyTransportEvent.Connected -> event.endpointId
                                is NearbyTransportEvent.ConnectionRequested -> event.endpointId
                                else -> null
                            }
                        operations.withLock {
                            showError(error)
                            if (endpoint != null) disconnectInvalidPeer(endpoint)
                        }
                    }
            }
        }
    }

    /** Loads only the saved profile; native radios start only after the UI obtains permission. */
    suspend fun initialize(): Result<Unit> =
        operation {
            mutablePeople.update { it.copy(isLoadingProfile = true) }
            try {
                mutablePeople.update { it.copy(profile = profileRepository.load().getOrThrow(), error = null) }
            } finally {
                mutablePeople.update { it.copy(isLoadingProfile = false) }
            }
        }

    /** Saves the public identity and refreshes already-discovered peers without admitting them. */
    suspend fun saveProfile(
        name: String,
        photoBytes: List<Byte>,
        orbColor: OrbColor = OrbColor.EMERALD,
    ): Result<Unit> =
        operation {
            val profile = profileRepository.save(name, photoBytes, orbColor).getOrThrow()
            mutablePeople.update { it.copy(profile = profile, isLoadingProfile = false, error = null) }
            hosted?.updateOwner(profile)
            if (state.value.isHost) publishHostedState()
            if (peopleState.value.isDiscovering) transport.start(NearbyProtocol.announcement(profile.id))
            directory.connectedEndpoints.forEach { safeSend(it, PublicProfileResponse(profile.asResponse())) }
            hosted?.takeIf { state.value.isHost }?.let { broadcast(it.members()) }
        }

    /** Starts the native nearby adapter after platform consent; unsupported adapters fail explicitly. */
    suspend fun startDiscovery(): Result<Unit> =
        operation {
            require(transport.isSupported) { "Nearby connections are unavailable on this device." }
            val profile = ownProfile()
            if (!peopleState.value.isDiscovering || peopleState.value.error != null) {
                mutablePeople.update { it.copy(error = null) }
                transport.start(NearbyProtocol.announcement(profile.id))
                mutablePeople.update { it.copy(isDiscovering = true, error = null) }
            }
        }

    /** Stops public discovery while retaining the channels used by the current activity. */
    suspend fun stopDiscovery(): Result<Unit> =
        operation {
            mutablePeople.update { it.copy(isDiscovering = false) }
            val activityPeers = hosted?.endpoints.orEmpty() + listOfNotNull(client?.hostEndpoint)
            directory.stopDiscovery(activityPeers, ::disconnected)
        }

    /** Offers a bounded, expiring invitation; document access still requires the recipient's answer. */
    suspend fun invite(endpointId: String): Result<Unit> =
        operation {
            require(client == null) { "Only the activity host can invite more people." }
            history.requireCapacity(hosted?.id)
            val person = requireNotNull(directory[endpointId]) { "This person is no longer nearby." }
            require(invitations.outgoing.none { it.endpointId == endpointId }) { "An invitation is already waiting for this person." }
            val activity = hosted ?: NearbyHostedActivity(ownProfile()).also { hosted = it }
            require(endpointId !in activity.endpoints) { "This person is already in the activity." }
            require(activity.endpoints.size + invitations.outgoing.size < NearbyLimits.MAX_PARTICIPANTS - 1) {
                "This room already has eight people or pending invitations."
            }
            val id = uuid4().toString()
            val pending = NearbyInvitations.Pending(id, endpointId, activity.id, person)
            invitations.offer(pending)
            try {
                directory.send(endpointId, ActivityInviteRequest(id, activity.id))
                invitations.sent(id)
            } catch (error: Exception) {
                invitations.removeOutgoing(id)
                throw error
            } finally {
                publishPeople()
            }
        }

    /** Opens the invited host's canvas without admitting anyone who has not accepted. */
    suspend fun createHuddle(): Result<Unit> =
        operation {
            if (state.value.status == RoomConnectionStatus.CONNECTED) return@operation
            require(client == null) { "Reconnect to the current activity before drawing." }
            val activity = requireNotNull(hosted) { "Choose someone nearby before creating a huddle." }
            require(invitations.outgoing.any { it.activityId == activity.id }) { "Choose someone nearby before creating a huddle." }
            history.requireCapacity(activity.id)
            publishHostedState()
        }

    /** Rich edits use the same admitted native channel as room control messages. */
    suspend fun submitCanvas(command: CanvasCommand): Result<Unit> =
        operation {
            requireConnectedCanvas()
            canvasBridge.submit(command)
        }

    suspend fun restoreCanvas(document: CanvasDocument): Result<Unit> =
        operation {
            requireConnectedCanvas()
            canvasBridge.restore(document)
        }

    suspend fun previewCanvas(
        element: CanvasElement?,
        gameId: String? = null,
    ): Result<Unit> =
        operation {
            requireConnectedCanvas()
            canvasBridge.preview(element, gameId)
        }

    suspend fun presenceCanvas(
        cursor: CanvasPoint?,
        viewport: CanvasBounds,
    ): Result<Unit> =
        operation {
            requireConnectedCanvas()
            canvasBridge.presence(cursor, viewport)
        }

    suspend fun registerCanvasAsset(asset: CanvasAsset): Result<Unit> =
        operation {
            requireConnectedCanvas()
            canvasBridge.registerAsset(asset)
        }

    suspend fun ensureCanvasAssets(): Result<Unit> = operation { canvasBridge.ensureAssets() }

    /** File cards request their bytes only after an explicit download action. */
    suspend fun requestCanvasAsset(id: String): Result<Unit> =
        operation {
            requireConnectedCanvas()
            canvasBridge.requestAsset(id)
        }

    suspend fun canvasGame(
        action: String,
        id: String = "",
        value: String = "",
    ): Result<Unit> =
        operation {
            requireConnectedCanvas()
            canvasBridge.game(action, id, value)
        }

    private fun requireConnectedCanvas() {
        require(state.value.status == RoomConnectionStatus.CONNECTED) { "Reconnect before editing this huddle." }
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
            client = NearbyClientActivity(invitation.activityId, invitation.person.profile.id, invitation.endpointId)
            watchAdmission(requireNotNull(client))
            mutableState.value = DrawingRoomState(status = RoomConnectionStatus.CONNECTING, participantId = ownProfile().id)
            invitations.removeIncoming(id)
            invitations.declineRemainingIncoming()
            publishPeople()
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
            require(state.value.status == RoomConnectionStatus.DISCONNECTED) { "This activity is not disconnected." }
            require(activity.credential.isNotEmpty()) { "Ask this person for a new activity invitation." }
            val person = directory.people.firstOrNull { it.profile.id == activity.hostProfileId }
            activity.awaitSnapshot()
            if (person != null) {
                activity.hostEndpoint = person.endpointId
                mutableState.update { it.copy(status = RoomConnectionStatus.CONNECTING, error = null) }
                directory.send(person.endpointId, ActivityResumeRequest(activity.id, activity.credential))
            } else {
                val endpoint =
                    directory.announcedEndpoint(activity.hostProfileId)
                        ?: error("Bring the host nearby and refresh before reconnecting.")
                activity.hostEndpoint = endpoint
                mutableState.update { it.copy(status = RoomConnectionStatus.CONNECTING, error = null) }
                directory.connect(endpoint, ownProfile())
            }
            watchAdmission(activity)
        }

    override suspend fun sendStroke(
        stroke: DrawingStroke,
        boardGeneration: Long,
    ): Result<Unit> =
        operation {
            require(state.value.status == RoomConnectionStatus.CONNECTED) { "Reconnect before drawing." }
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
            hosted?.let { host -> host.endpoints.forEach { safeSend(it, ActivityEndedResponse(host.id)) } }
            client?.let { safeSend(it.hostEndpoint, ActivityLeaveRequest(it.id)) }
            invitations.cancelOutgoing()
            history.flushNow().getOrThrow()
            canvasBridge.end()
            hosted = null
            client = null
            acceptedActivityId = null
            admissionTimer?.cancel()
            admissionTimer = null
            mutableState.value = DrawingRoomState()
            mutablePeople.update { it.copy(error = null) }
        }

    override fun close() {
        if (!closing.compareAndSet(expect = false, update = true)) return
        if (!history.isEnabled) {
            scope.cancel()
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
                    }
                }
            } finally {
                transport.close()
                scope.cancel()
            }
        }
    }

    private suspend fun handle(event: NearbyTransportEvent) {
        when (event) {
            is NearbyTransportEvent.Found -> {
                if (peopleState.value.isDiscovering) {
                    directory.found(event.endpointId, event.endpointInfo, ownProfile())
                }
            }

            is NearbyTransportEvent.Lost -> {
                directory.lost(event.endpointId)
            }

            is NearbyTransportEvent.ConnectionRequested -> {
                directory.requested(
                    event.endpointId,
                    event.endpointInfo,
                    peopleState.value.isDiscovering,
                    peopleState.value.profile,
                )
            }

            is NearbyTransportEvent.Connected -> {
                directory.connected(event.endpointId)
                directory.send(event.endpointId, PublicProfileResponse(ownProfile().asResponse()))
            }

            is NearbyTransportEvent.Disconnected -> {
                disconnected(event.endpointId)
            }

            is NearbyTransportEvent.BytesReceived -> {
                directory.decodeFrame(event.endpointId, event.bytes)?.let { message(event.endpointId, it) }
            }

            // Native connection rejection does not mean the advertiser/discoverer stopped.
            is NearbyTransportEvent.Failure -> {
                mutablePeople.update { it.copy(error = event.message.take(200)) }
            }
        }
    }

    private suspend fun message(
        endpointId: String,
        message: NearbyMessage,
    ) {
        if (message is PublicProfileResponse) {
            publicProfile(endpointId, message.profile.asDomain())
            return
        }
        val person = requireNotNull(directory[endpointId]) { "A public profile must be exchanged first." }
        when (message) {
            is ActivityInviteRequest -> {
                invitation(person, message)
            }

            is ActivityAnswerRequest -> {
                answer(endpointId, message)
            }

            is InvitationCancelledResponse -> {
                requireValidDrawingId(message.id)
                invitations.findIncoming(message.id)?.takeIf { it.endpointId == endpointId }?.let {
                    invitations.removeIncoming(message.id)
                }
                publishPeople()
            }

            is ActivityResumeRequest -> {
                resume(person, message)
            }

            is ActivityStrokeRequest -> {
                hostStroke(endpointId, message)
            }

            is ActivityHostResponse -> {
                hostUpdate(person, message)
            }

            is ActivityLeaveRequest -> {
                hosted?.takeIf { it.id == message.activityId }?.let {
                    if (it.remove(endpointId, revoke = true)) {
                        canvasBridge.disconnected(endpointId)
                        publishHostedState()
                        broadcast(it.members())
                    }
                }
            }

            is ActivityEndedResponse -> {
                if (client?.id == message.activityId && client?.hostProfileId == person.profile.id) {
                    queueHistoryCheckpoint()
                    history.flushNow().onFailure(::showError)
                    canvasBridge.end()
                    client = null
                    acceptedActivityId = null
                    admissionTimer?.cancel()
                    admissionTimer = null
                    mutableState.value = DrawingRoomState(error = "The host ended this activity.")
                }
            }

            is PublicProfileResponse -> {}

            is CanvasWireMessage -> {
                canvasBridge.receive(endpointId, message)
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
                broadcast(it.members())
            }
        }
        publishPeople()
        client?.takeIf { it.awaitingSnapshot && it.credential.isNotEmpty() && it.hostProfileId == profile.id }?.let {
            it.hostEndpoint = endpointId
            directory.send(endpointId, ActivityResumeRequest(it.id, it.credential))
        }
    }

    private suspend fun invitation(
        person: NearbyPerson,
        request: ActivityInviteRequest,
    ) {
        requireValidDrawingId(request.id)
        requireValidDrawingId(request.activityId)
        if (invitations.findIncoming(request.id) != null) return
        if (state.value.status != RoomConnectionStatus.IDLE || invitations.incoming.size >= NearbyLimits.MAX_PARTICIPANTS) {
            safeSend(person.endpointId, ActivityAnswerRequest(request.id, accepted = false))
            return
        }
        invitations.receive(NearbyInvitations.Pending(request.id, person.endpointId, request.activityId, person))
        publishPeople()
    }

    private suspend fun answer(
        endpointId: String,
        answer: ActivityAnswerRequest,
    ) {
        requireValidDrawingId(answer.id)
        val invitation = invitations.findOutgoing(answer.id)?.takeIf { it.endpointId == endpointId } ?: return
        invitations.removeOutgoing(answer.id)
        publishPeople()
        if (!answer.accepted) return
        val host = requireNotNull(hosted?.takeIf { it.id == invitation.activityId })
        host.admit(endpointId, requireNotNull(directory[endpointId]).profile)
        publishHostedState()
        directory.send(endpointId, host.snapshot(endpointId))
        canvasBridge.admitted(endpointId)
        broadcast(host.members())
    }

    private suspend fun resume(
        person: NearbyPerson,
        request: ActivityResumeRequest,
    ) {
        val host = requireNotNull(hosted?.takeIf { it.id == request.activityId }) { "This drawing activity has ended." }
        host.resume(person.endpointId, person.profile, request.resumeCredential)
        publishHostedState()
        directory.send(person.endpointId, host.snapshot(person.endpointId))
        canvasBridge.admitted(person.endpointId)
        broadcast(host.members())
    }

    private suspend fun hostStroke(
        endpointId: String,
        request: ActivityStrokeRequest,
    ) {
        val host = requireNotNull(hosted?.takeIf { it.id == request.activityId }) { "Accept an activity invitation before drawing." }
        try {
            host.update(endpointId, request)?.let { broadcast(it) }
            publishHostedState()
        } catch (error: Exception) {
            if (error is CancellationException) throw error
            safeSend(endpointId, ActivityHostResponse(host.id, RoomErrorResponse(error.message?.take(200) ?: "Drawing update rejected.")))
        }
    }

    private suspend fun hostUpdate(
        person: NearbyPerson,
        update: ActivityHostResponse,
    ) {
        val activity = requireNotNull(client) { "An activity invitation has not been accepted." }
        activity.requireHost(person, update.activityId)
        val message = update.message
        if (message is RoomSnapshotResponse) {
            val room = activity.acceptSnapshot(update, message, ownProfile().id)
            admissionTimer?.cancel()
            admissionTimer = null
            canvasBridge.configureClient(
                activity.id,
                ownProfile().id,
                person.endpointId,
                CanvasDocument.fromLegacy(room.board, activity.id),
            )
            mutableState.value = room
            canvasBridge.requestSnapshot()
        } else {
            mutableState.update { activity.applyChange(message, it, ownProfile().id) }
        }
        if (message !is RoomErrorResponse) queueHistoryCheckpoint()
    }

    private suspend fun disconnected(endpointId: String) {
        canvasBridge.disconnected(endpointId)
        if (client?.takeIf { it.credential.isNotEmpty() }?.hostEndpoint == endpointId || endpointId in hosted?.endpoints.orEmpty()) {
            queueHistoryCheckpoint()
            history.flushNow().onFailure(::showError)
        }
        directory.disconnected(endpointId)
        invitations.forgetEndpoint(endpointId)
        client?.takeIf { it.hostEndpoint == endpointId }?.let {
            admissionTimer?.cancel()
            admissionTimer = null
            if (it.credential.isEmpty()) {
                client = null
                mutableState.value = DrawingRoomState(error = "The host disconnected before this activity was joined.")
            } else {
                mutableState.update { room ->
                    room.copy(
                        status = RoomConnectionStatus.DISCONNECTED,
                        error = "The host connection was lost. Bring the host nearby and reconnect.",
                    )
                }
            }
        }
        hosted?.let {
            if (it.remove(endpointId, revoke = false)) {
                publishHostedState()
                broadcast(it.members())
            }
        }
        publishPeople()
    }

    private suspend fun safeSend(
        endpointId: String,
        message: NearbyMessage,
    ) {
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
            val current = if (message.message is ParticipantsChangedResponse) hosted?.members() ?: message else message
            if (endpoint in hosted?.endpoints.orEmpty()) safeSend(endpoint, current)
        }
    }

    private suspend fun publishHostedState() {
        hosted?.let {
            val room = it.asRoomState()
            canvasBridge.configureHost(
                it.id,
                room.participants.first(),
                it.endpoints.associateWith { endpoint ->
                    val profile = requireNotNull(directory[endpoint]).profile
                    Participant(profile.id, profile.displayName)
                },
                CanvasDocument.fromLegacy(room.board, it.id),
            )
            mutableState.value = room
            queueHistoryCheckpoint()
        }
    }

    /** Coalesces accepted updates to at most two writes per second while a pen keeps moving. */
    private fun queueHistoryCheckpoint() {
        if (!history.isEnabled) return
        val room = state.value
        val activityId =
            when {
                hosted?.hasGuests == true -> hosted?.id
                hosted?.id != null && acceptedActivityId == hosted?.id -> hosted?.id
                client?.credential?.isNotEmpty() == true -> client?.id
                else -> null
            } ?: return
        if (room.participants.none { it.id == room.participantId }) return
        acceptedActivityId = activityId
        history.queue(activityId, room)
    }

    private fun watchAdmission(activity: NearbyClientActivity) {
        admissionTimer?.cancel()
        admissionTimer =
            scope.launch {
                delay(20_000)
                operations.withLock {
                    if (client === activity && activity.awaitingSnapshot) {
                        if (activity.credential.isEmpty()) {
                            client = null
                            mutableState.value = DrawingRoomState(error = "The host did not finish admission. Ask for another invitation.")
                        } else {
                            mutableState.update {
                                it.copy(
                                    status = RoomConnectionStatus.DISCONNECTED,
                                    error = "The host did not finish admission. Reconnect to try again.",
                                )
                            }
                        }
                        mutablePeople.update { it.copy(error = "The host did not finish admission. Ask for another invitation.") }
                    }
                }
            }
    }

    private fun publishPeople() {
        mutablePeople.update {
            it.copy(
                people =
                    directory.people.sortedWith(
                        compareBy<NearbyPerson> { person -> person.profile.displayName.lowercase() }
                            .thenBy { person -> person.profile.id },
                    ),
                invitation = invitations.incoming.firstOrNull()?.let { invitation -> NearbyInvitation(invitation.id, invitation.person) },
                outgoingInvitations = invitations.outgoing.map { invitation -> invitation.endpointId }.toSet(),
            )
        }
    }

    private suspend fun disconnectInvalidPeer(endpointId: String) {
        try {
            transport.disconnect(endpointId)
        } catch (error: Exception) {
            if (error is CancellationException) throw error
        }
        disconnected(endpointId)
    }

    private fun ownProfile(): PeerProfile = requireNotNull(peopleState.value.profile) { "Save your public profile before looking nearby." }

    private suspend fun operation(block: suspend () -> Unit): Result<Unit> =
        backgroundExecutor
            .execute {
                operations.withLock {
                    check(!closing.value) { "This nearby session has closed." }
                    block()
                }
                Result.success(Unit)
            }.onFailure { error -> operations.withLock { showError(error) } }

    private fun showError(error: Throwable) {
        val message = error.message?.take(200) ?: "Nearby could not complete this action."
        mutablePeople.update { it.copy(error = message) }
        if (client != null && state.value.status == RoomConnectionStatus.CONNECTING) {
            mutableState.update { it.copy(status = RoomConnectionStatus.DISCONNECTED, error = message) }
        }
    }
}
