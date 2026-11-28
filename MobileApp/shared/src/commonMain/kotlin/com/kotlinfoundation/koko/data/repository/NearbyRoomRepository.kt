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
import com.kotlinfoundation.koko.data.source.nearby.NearbyFramer
import com.kotlinfoundation.koko.data.source.nearby.NearbyHostedActivity
import com.kotlinfoundation.koko.data.source.nearby.NearbyMessage
import com.kotlinfoundation.koko.data.source.nearby.NearbyProtocol
import com.kotlinfoundation.koko.data.source.nearby.NearbyTransport
import com.kotlinfoundation.koko.data.source.nearby.NearbyTransportEvent
import com.kotlinfoundation.koko.data.source.nearby.PublicProfileResponse
import com.kotlinfoundation.koko.data.source.nearby.asResponse
import com.kotlinfoundation.koko.data.source.remote.request.drawing.asRequest
import com.kotlinfoundation.koko.data.source.remote.response.drawing.BoardClearedResponse
import com.kotlinfoundation.koko.data.source.remote.response.drawing.ParticipantsChangedResponse
import com.kotlinfoundation.koko.data.source.remote.response.drawing.RoomErrorResponse
import com.kotlinfoundation.koko.data.source.remote.response.drawing.RoomSnapshotResponse
import com.kotlinfoundation.koko.data.source.remote.response.drawing.StrokeUpdatedResponse
import com.kotlinfoundation.koko.domain.model.CanvasAsset
import com.kotlinfoundation.koko.domain.model.OrbColor
import com.kotlinfoundation.koko.domain.model.PeerProfile
import com.kotlinfoundation.koko.domain.model.canvas.CanvasBounds
import com.kotlinfoundation.koko.domain.model.canvas.CanvasCommand
import com.kotlinfoundation.koko.domain.model.canvas.CanvasDocument
import com.kotlinfoundation.koko.domain.model.canvas.CanvasElement
import com.kotlinfoundation.koko.domain.model.canvas.CanvasPoint
import com.kotlinfoundation.koko.domain.model.drawing.DrawingBoard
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
import kotlinx.coroutines.withTimeoutOrNull

/**
 * Exchanges public nearby profiles independently from explicit, host-authoritative activity admission.
 * One serialized operation stream orders admission snapshots, drawing changes, and peer loss.
 */
class NearbyRoomRepository(
    private val transport: NearbyTransport,
    private val profileRepository: PeerProfileRepository,
    dispatcher: CoroutineDispatcher,
    private val backgroundExecutor: BackgroundExecutor,
    private val historyRepository: HuddleHistoryRepository? = null,
    assets: CanvasAssetRepository? = null,
) : DrawingSession {
    private val scope = CoroutineScope(SupervisorJob() + dispatcher)
    private val operations = Mutex()
    private val mutableState = MutableStateFlow(DrawingRoomState())
    override val state = mutableState.asStateFlow()
    private val mutablePeople = MutableStateFlow(NearbyPeopleState(isSupported = transport.isSupported))
    val peopleState = mutablePeople.asStateFlow()
    private val canvasBridge = CanvasRoomBridge(scope, { endpoint, message -> send(endpoint, message) }, assets)
    val canvasState = canvasBridge.state
    private val framer = NearbyFramer()
    private val announcements = mutableMapOf<String, String>()
    private val visible = mutableSetOf<String>()
    private val connecting = mutableSetOf<String>()
    private val connected = mutableSetOf<String>()
    private val peers = linkedMapOf<String, NearbyPerson>()
    private val incoming = linkedMapOf<String, PendingInvitation>()
    private val outgoing = linkedMapOf<String, PendingInvitation>()
    private val invitationTimers = mutableMapOf<String, Job>()
    private var hosted: NearbyHostedActivity? = null
    private var client: ClientActivity? = null
    private var admissionTimer: Job? = null
    private val closing = MutableStateFlow(false)
    private val pendingArchives = linkedMapOf<String, PendingArchive>()
    private var historyCheckpointJob: Job? = null
    private var acceptedActivityId: String? = null

    init {
        scope.launch {
            transport.events.collect { event ->
                if (closing.value) return@collect
                backgroundExecutor.execute {
                    operations.withLock { handle(event) }
                    Result.success(Unit)
                }.onFailure { error ->
                    val endpoint = when (event) {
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
    suspend fun initialize(): Result<Unit> = operation {
        mutablePeople.update { it.copy(isLoadingProfile = true) }
        try {
            mutablePeople.update { it.copy(profile = profileRepository.load().getOrThrow(), error = null) }
        } finally {
            mutablePeople.update { it.copy(isLoadingProfile = false) }
        }
    }

    suspend fun saveProfile(name: String, photoBytes: List<Byte>, orbColor: OrbColor = OrbColor.EMERALD): Result<Unit> = operation {
        val profile = profileRepository.save(name, photoBytes, orbColor).getOrThrow()
        mutablePeople.update { it.copy(profile = profile, isLoadingProfile = false, error = null) }
        hosted?.updateOwner(profile)
        if (state.value.isHost) publishHostedState()
        if (peopleState.value.isDiscovering) transport.start(NearbyProtocol.announcement(profile.id))
        connected.toList().forEach { safeSend(it, PublicProfileResponse(profile.asResponse())) }
        hosted?.takeIf { state.value.isHost }?.let { broadcast(it.members()) }
    }

    suspend fun startDiscovery(): Result<Unit> = operation {
        require(transport.isSupported) { "Nearby connections are unavailable on this device." }
        val profile = ownProfile()
        if (!peopleState.value.isDiscovering || peopleState.value.error != null) {
            mutablePeople.update { it.copy(error = null) }
            transport.start(NearbyProtocol.announcement(profile.id))
            mutablePeople.update { it.copy(isDiscovering = true, error = null) }
        }
    }

    suspend fun stopDiscovery(): Result<Unit> = operation {
        mutablePeople.update { it.copy(isDiscovering = false) }
        transport.stopDiscovery()
        visible.clear()
        val activityPeers = hosted?.endpoints.orEmpty() + listOfNotNull(client?.hostEndpoint)
        (connected + connecting).toList().filterNot { it in activityPeers }.forEach {
            transport.disconnect(it)
            disconnected(it)
        }
        announcements.keys.retainAll(activityPeers)
    }

    suspend fun invite(endpointId: String): Result<Unit> = operation {
        require(client == null) { "Only the activity host can invite more people." }
        requireHistoryCapacity(hosted?.id)
        val person = requireNotNull(peers[endpointId]) { "This person is no longer nearby." }
        require(outgoing.values.none { it.endpointId == endpointId }) { "An invitation is already waiting for this person." }
        val activity = hosted ?: NearbyHostedActivity(ownProfile()).also { hosted = it }
        require(endpointId !in activity.endpoints) { "This person is already in the activity." }
        require(activity.endpoints.size + outgoing.size < NearbyLimits.MAX_PARTICIPANTS - 1) { "This room already has eight people or pending invitations." }
        val id = uuid4().toString()
        val pending = PendingInvitation(id, endpointId, activity.id, person)
        outgoing[id] = pending
        try {
            send(endpointId, ActivityInviteRequest(id, activity.id))
            expireInvitation(id, outgoing = true)
        } catch (error: Exception) {
            outgoing.remove(id)
            throw error
        } finally {
            publishPeople()
        }
    }

    /** Opens the invited host's canvas without admitting anyone who has not accepted. */
    suspend fun createHuddle(): Result<Unit> = operation {
        if (state.value.status == RoomConnectionStatus.CONNECTED) return@operation
        require(client == null) { "Reconnect to the current activity before drawing." }
        val activity = requireNotNull(hosted) { "Choose someone nearby before creating a huddle." }
        require(outgoing.values.any { it.activityId == activity.id }) { "Choose someone nearby before creating a huddle." }
        requireHistoryCapacity(activity.id)
        publishHostedState()
    }

    /** Rich edits use the same admitted native channel as room control messages. */
    suspend fun submitCanvas(command: CanvasCommand): Result<Unit> = operation {
        requireConnectedCanvas()
        canvasBridge.submit(command)
    }

    suspend fun restoreCanvas(document: CanvasDocument): Result<Unit> = operation {
        requireConnectedCanvas()
        canvasBridge.restore(document)
    }

    suspend fun previewCanvas(element: CanvasElement?, gameId: String? = null): Result<Unit> = operation {
        requireConnectedCanvas()
        canvasBridge.preview(element, gameId)
    }

    suspend fun presenceCanvas(cursor: CanvasPoint?, viewport: CanvasBounds): Result<Unit> = operation {
        requireConnectedCanvas()
        canvasBridge.presence(cursor, viewport)
    }

    suspend fun registerCanvasAsset(asset: CanvasAsset): Result<Unit> = operation {
        requireConnectedCanvas()
        canvasBridge.registerAsset(asset)
    }

    suspend fun ensureCanvasAssets(): Result<Unit> = operation { canvasBridge.ensureAssets() }

    /** File cards request their bytes only after an explicit download action. */
    suspend fun requestCanvasAsset(id: String): Result<Unit> = operation {
        requireConnectedCanvas()
        canvasBridge.requestAsset(id)
    }

    suspend fun canvasGame(action: String, id: String = "", value: String = ""): Result<Unit> = operation {
        requireConnectedCanvas()
        canvasBridge.game(action, id, value)
    }

    private fun requireConnectedCanvas() {
        require(state.value.status == RoomConnectionStatus.CONNECTED) { "Reconnect before editing this huddle." }
    }

    suspend fun acceptInvitation(id: String): Result<Unit> = operation {
        require(state.value.status == RoomConnectionStatus.IDLE) { "Leave the current activity first." }
        val invitation = requireNotNull(incoming[id]) { "This invitation is no longer available." }
        requireHistoryCapacity(invitation.activityId)
        require(peers[invitation.endpointId]?.profile?.id == invitation.person.profile.id) { "This person is no longer nearby." }
        cancelOutgoing()
        hosted = null
        client = ClientActivity(invitation.activityId, invitation.person.profile.id, invitation.endpointId)
        watchAdmission(requireNotNull(client))
        mutableState.value = DrawingRoomState(status = RoomConnectionStatus.CONNECTING, participantId = ownProfile().id)
        incoming.remove(id)
        cancelInvitationTimer(id, outgoing = false)
        incoming.values.toList().forEach { decline(it) }
        incoming.clear()
        publishPeople()
        try {
            send(invitation.endpointId, ActivityAnswerRequest(id, accepted = true))
        } catch (error: Exception) {
            client = null
            mutableState.value = DrawingRoomState()
            throw error
        }
    }

    suspend fun declineInvitation(id: String): Result<Unit> = operation {
        incoming.remove(id)?.let { decline(it) }
        cancelInvitationTimer(id, outgoing = false)
        publishPeople()
    }

    suspend fun reconnect(): Result<Unit> = operation {
        val activity = requireNotNull(client) { "There is no nearby activity to reconnect to." }
        require(state.value.status == RoomConnectionStatus.DISCONNECTED) { "This activity is not disconnected." }
        require(activity.credential.isNotEmpty()) { "Ask this person for a new activity invitation." }
        val person = peers.values.firstOrNull { it.profile.id == activity.hostProfileId }
        activity.awaitingSnapshot = true
        if (person != null) {
            activity.hostEndpoint = person.endpointId
            mutableState.update { it.copy(status = RoomConnectionStatus.CONNECTING, error = null) }
            send(person.endpointId, ActivityResumeRequest(activity.id, activity.credential))
        } else {
            val endpoint = announcements.entries.firstOrNull { it.value == activity.hostProfileId }?.key
                ?: error("Bring the host nearby and refresh before reconnecting.")
            activity.hostEndpoint = endpoint
            mutableState.update { it.copy(status = RoomConnectionStatus.CONNECTING, error = null) }
            connecting += endpoint
            transport.connect(endpoint, NearbyProtocol.announcement(ownProfile().id))
        }
        watchAdmission(activity)
    }

    override suspend fun sendStroke(stroke: DrawingStroke, boardGeneration: Long): Result<Unit> = operation {
        require(state.value.status == RoomConnectionStatus.CONNECTED) { "Reconnect before drawing." }
        require(stroke.authorId == ownProfile().id) { "You can only send your own strokes." }
        val host = hosted
        if (host != null) {
            host.updateOwn(stroke, boardGeneration)?.let { broadcast(it) }
            publishHostedState()
        } else {
            val activity = requireNotNull(client)
            send(activity.hostEndpoint, ActivityStrokeRequest(activity.id, boardGeneration, stroke.asRequest()))
        }
    }

    override suspend fun clearBoard(): Result<Unit> = operation {
        require(state.value.isHost && state.value.status == RoomConnectionStatus.CONNECTED) { "Only the connected activity host can clear the canvas." }
        val host = requireNotNull(hosted)
        broadcast(host.clear())
        publishHostedState()
    }

    override suspend fun leave(): Result<Unit> = operation {
        queueHistoryCheckpoint()
        flushHistoryNow().getOrThrow()
        hosted?.let { host -> host.endpoints.forEach { safeSend(it, ActivityEndedResponse(host.id)) } }
        client?.let { safeSend(it.hostEndpoint, ActivityLeaveRequest(it.id)) }
        cancelOutgoing()
        flushHistoryNow().getOrThrow()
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
        if (historyRepository == null) {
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
                        flushHistoryNow().onFailure(::showError)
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
            is NearbyTransportEvent.Found -> found(event.endpointId, event.endpointInfo)

            is NearbyTransportEvent.Lost -> {
                visible.remove(event.endpointId)
                if (event.endpointId !in connected) {
                    announcements.remove(event.endpointId)
                    if (connecting.remove(event.endpointId)) transport.disconnect(event.endpointId)
                }
            }

            is NearbyTransportEvent.ConnectionRequested -> requested(event.endpointId, event.endpointInfo)

            is NearbyTransportEvent.Connected -> {
                require(event.endpointId in announcements) { "A nearby connection has no supported announcement." }
                require(connected.size < NearbyLimits.MAX_PEOPLE || event.endpointId in connected) { "Too many nearby connections." }
                connecting.remove(event.endpointId)
                connected += event.endpointId
                send(event.endpointId, PublicProfileResponse(ownProfile().asResponse()))
            }

            is NearbyTransportEvent.Disconnected -> disconnected(event.endpointId)

            is NearbyTransportEvent.BytesReceived -> {
                require(event.endpointId in connected) { "The nearby channel is not connected." }
                framer.accept(event.endpointId, event.bytes)?.let { message(event.endpointId, NearbyProtocol.decode(it)) }
            }

            // Native connection rejection does not mean the advertiser/discoverer stopped.
            is NearbyTransportEvent.Failure -> mutablePeople.update { it.copy(error = event.message.take(200)) }
        }
    }

    private suspend fun found(endpointId: String, info: ByteArray) {
        if (!peopleState.value.isDiscovering) return
        val profileId = NearbyProtocol.announcedProfileId(info)
        if (profileId == ownProfile().id) return
        require(endpointId.length in 1..128 && endpointId.none { it < ' ' }) { "Invalid nearby endpoint." }
        if (endpointId !in announcements && announcements.size >= NearbyLimits.MAX_PEOPLE) return
        announcements[endpointId] = profileId
        visible += endpointId
        if (endpointId !in connected && endpointId !in connecting && ownProfile().id < profileId) {
            connecting += endpointId
            try {
                transport.connect(endpointId, NearbyProtocol.announcement(ownProfile().id))
            } catch (error: Exception) {
                connecting.remove(endpointId)
                throw error
            }
        }
    }

    private suspend fun requested(endpointId: String, info: ByteArray) {
        val profile = peopleState.value.profile
        val announced = runCatching { NearbyProtocol.announcedProfileId(info) }.getOrNull()
        if ((!peopleState.value.isDiscovering && endpointId !in connected) || profile == null || announced == null || announced == profile.id || endpointId.length !in 1..128 || endpointId.any { it < ' ' } ||
            (announcements.size >= NearbyLimits.MAX_PEOPLE && endpointId !in announcements)
        ) {
            transport.reject(endpointId)
            return
        }
        announcements[endpointId] = announced
        transport.approve(endpointId)
    }

    private suspend fun message(endpointId: String, message: NearbyMessage) {
        if (message is PublicProfileResponse) {
            publicProfile(endpointId, message.profile.asDomain())
            return
        }
        val person = requireNotNull(peers[endpointId]) { "A public profile must be exchanged first." }
        when (message) {
            is ActivityInviteRequest -> invitation(person, message)

            is ActivityAnswerRequest -> answer(endpointId, message)

            is InvitationCancelledResponse -> {
                requireValidDrawingId(message.id)
                incoming[message.id]?.takeIf { it.endpointId == endpointId }?.let {
                    incoming.remove(message.id)
                    cancelInvitationTimer(message.id, outgoing = false)
                }
                publishPeople()
            }

            is ActivityResumeRequest -> resume(person, message)

            is ActivityStrokeRequest -> hostStroke(endpointId, message)

            is ActivityHostResponse -> hostUpdate(person, message)

            is ActivityLeaveRequest -> hosted?.takeIf { it.id == message.activityId }?.let {
                if (it.remove(endpointId, revoke = true)) {
                    canvasBridge.disconnected(endpointId)
                    publishHostedState()
                    broadcast(it.members())
                }
            }

            is ActivityEndedResponse -> if (client?.id == message.activityId && client?.hostProfileId == person.profile.id) {
                queueHistoryCheckpoint()
                flushHistoryNow().onFailure(::showError)
                canvasBridge.end()
                client = null
                acceptedActivityId = null
                admissionTimer?.cancel()
                admissionTimer = null
                mutableState.value = DrawingRoomState(error = "The host ended this activity.")
            }

            is PublicProfileResponse -> Unit

            is CanvasWireMessage -> canvasBridge.receive(endpointId, message)
        }
    }

    private suspend fun publicProfile(endpointId: String, profile: PeerProfile) {
        require(announcements[endpointId] == profile.id && profile.id != ownProfile().id) { "The nearby profile does not match its announcement." }
        require(peers.none { it.key != endpointId && it.value.profile.id == profile.id }) { "This person already has a nearby connection." }
        peers[endpointId] = NearbyPerson(endpointId, profile)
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
            send(endpointId, ActivityResumeRequest(it.id, it.credential))
        }
    }

    private suspend fun invitation(person: NearbyPerson, request: ActivityInviteRequest) {
        requireValidDrawingId(request.id)
        requireValidDrawingId(request.activityId)
        if (request.id in incoming) return
        if (state.value.status != RoomConnectionStatus.IDLE || incoming.size >= NearbyLimits.MAX_PARTICIPANTS) {
            safeSend(person.endpointId, ActivityAnswerRequest(request.id, accepted = false))
            return
        }
        incoming[request.id] = PendingInvitation(request.id, person.endpointId, request.activityId, person)
        expireInvitation(request.id, outgoing = false)
        publishPeople()
    }

    private suspend fun answer(endpointId: String, answer: ActivityAnswerRequest) {
        requireValidDrawingId(answer.id)
        val invitation = outgoing[answer.id]?.takeIf { it.endpointId == endpointId } ?: return
        outgoing.remove(answer.id)
        cancelInvitationTimer(answer.id, outgoing = true)
        publishPeople()
        if (!answer.accepted) return
        val host = requireNotNull(hosted?.takeIf { it.id == invitation.activityId })
        host.admit(endpointId, requireNotNull(peers[endpointId]).profile)
        publishHostedState()
        send(endpointId, host.snapshot(endpointId))
        canvasBridge.admitted(endpointId)
        broadcast(host.members())
    }

    private suspend fun resume(person: NearbyPerson, request: ActivityResumeRequest) {
        val host = requireNotNull(hosted?.takeIf { it.id == request.activityId }) { "This drawing activity has ended." }
        host.resume(person.endpointId, person.profile, request.resumeCredential)
        publishHostedState()
        send(person.endpointId, host.snapshot(person.endpointId))
        canvasBridge.admitted(person.endpointId)
        broadcast(host.members())
    }

    private suspend fun hostStroke(endpointId: String, request: ActivityStrokeRequest) {
        val host = requireNotNull(hosted?.takeIf { it.id == request.activityId }) { "Accept an activity invitation before drawing." }
        try {
            host.update(endpointId, request)?.let { broadcast(it) }
            publishHostedState()
        } catch (error: Exception) {
            if (error is CancellationException) throw error
            safeSend(endpointId, ActivityHostResponse(host.id, RoomErrorResponse(error.message?.take(200) ?: "Drawing update rejected.")))
        }
    }

    private suspend fun hostUpdate(person: NearbyPerson, update: ActivityHostResponse) {
        val activity = requireNotNull(client) { "An activity invitation has not been accepted." }
        require(update.activityId == activity.id && person.profile.id == activity.hostProfileId && person.endpointId == activity.hostEndpoint) {
            "Only the admitted host can update this drawing activity."
        }
        when (val message = update.message) {
            is RoomSnapshotResponse -> {
                require(activity.awaitingSnapshot && message.roomId == activity.id) { "An activity snapshot was not requested." }
                require(update.resumeCredential.length == 32 && update.resumeCredential.all { it in '0'..'9' || it in 'a'..'f' }) { "Invalid activity resume credential." }
                val participants = validateMembers(message.participants.map { it.asDomain() }, activity.hostProfileId)
                val board = message.board.asDomain()
                activity.credential = update.resumeCredential
                activity.awaitingSnapshot = false
                admissionTimer?.cancel()
                admissionTimer = null
                canvasBridge.configureClient(activity.id, ownProfile().id, person.endpointId, CanvasDocument.fromLegacy(board, activity.id))
                mutableState.value = DrawingRoomState(status = RoomConnectionStatus.CONNECTED, board = board, participants = participants, participantId = ownProfile().id)
                canvasBridge.requestSnapshot()
            }

            is StrokeUpdatedResponse -> mutableState.update {
                require(it.status == RoomConnectionStatus.CONNECTED) { "Refresh the activity snapshot first." }
                it.copy(board = it.board.applyRemoteStroke(message.revision, message.stroke.asDomain(), message.generation), error = null)
            }

            is BoardClearedResponse -> mutableState.update { it.copy(board = it.board.applyRemoteClear(message.revision, message.generation), error = null) }

            is ParticipantsChangedResponse -> mutableState.update { it.copy(participants = validateMembers(message.participants.map { member -> member.asDomain() }, activity.hostProfileId)) }

            is RoomErrorResponse -> mutableState.update { it.copy(error = message.message.take(200)) }
        }
        if (update.message !is RoomErrorResponse) queueHistoryCheckpoint()
    }

    private fun validateMembers(members: List<Participant>, hostId: String): List<Participant> {
        require(members.size in 2..NearbyLimits.MAX_PARTICIPANTS && members.map { it.id }.distinct().size == members.size) { "Invalid activity participants." }
        require(members.any { it.id == ownProfile().id } && members.any { it.id == hostId }) { "This activity has not admitted this person." }
        return members
    }

    private suspend fun disconnected(endpointId: String) {
        canvasBridge.disconnected(endpointId)
        if (client?.takeIf { it.credential.isNotEmpty() }?.hostEndpoint == endpointId || endpointId in hosted?.endpoints.orEmpty()) {
            queueHistoryCheckpoint()
            flushHistoryNow().onFailure(::showError)
        }
        connected.remove(endpointId)
        connecting.remove(endpointId)
        peers.remove(endpointId)
        framer.forget(endpointId)
        if (endpointId !in visible) announcements.remove(endpointId)
        incoming.values.filter { it.endpointId == endpointId }.forEach {
            incoming.remove(it.id)
            cancelInvitationTimer(it.id, outgoing = false)
        }
        outgoing.values.filter { it.endpointId == endpointId }.forEach {
            outgoing.remove(it.id)
            cancelInvitationTimer(it.id, outgoing = true)
        }
        client?.takeIf { it.hostEndpoint == endpointId }?.let {
            admissionTimer?.cancel()
            admissionTimer = null
            if (it.credential.isEmpty()) {
                client = null
                mutableState.value = DrawingRoomState(error = "The host disconnected before this activity was joined.")
            } else {
                mutableState.update { room -> room.copy(status = RoomConnectionStatus.DISCONNECTED, error = "The host connection was lost. Bring the host nearby and reconnect.") }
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

    private suspend fun send(endpointId: String, message: NearbyMessage) {
        require(endpointId in connected) { "This person is no longer connected." }
        val frames = framer.split(NearbyProtocol.encode(message))
        val delivered = withTimeoutOrNull(15_000) {
            frames.forEach { transport.send(endpointId, it) }
            true
        } ?: false
        check(delivered) { "The nearby connection stopped responding. Reconnect to refresh the activity." }
    }

    private suspend fun safeSend(endpointId: String, message: NearbyMessage) {
        try {
            send(endpointId, message)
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

    private suspend fun decline(invitation: PendingInvitation) {
        cancelInvitationTimer(invitation.id, outgoing = false)
        safeSend(invitation.endpointId, ActivityAnswerRequest(invitation.id, accepted = false))
    }

    private suspend fun cancelOutgoing() {
        outgoing.values.toList().forEach {
            safeSend(it.endpointId, InvitationCancelledResponse(it.id))
            cancelInvitationTimer(it.id, outgoing = true)
        }
        outgoing.clear()
        publishPeople()
    }

    private fun expireInvitation(id: String, outgoing: Boolean) {
        val key = invitationTimerKey(id, outgoing)
        cancelInvitationTimer(id, outgoing)
        invitationTimers[key] = scope.launch {
            delay(60_000)
            operations.withLock {
                val invitation = if (outgoing) this@NearbyRoomRepository.outgoing.remove(id) else incoming.remove(id)
                invitationTimers.remove(key)
                if (invitation != null) {
                    if (outgoing) safeSend(invitation.endpointId, InvitationCancelledResponse(id)) else decline(invitation)
                    publishPeople()
                }
            }
        }
    }

    private fun cancelInvitationTimer(id: String, outgoing: Boolean) {
        invitationTimers.remove(invitationTimerKey(id, outgoing))?.cancel()
    }

    private fun invitationTimerKey(id: String, outgoing: Boolean): String = if (outgoing) "out:$id" else "in:$id"

    private suspend fun publishHostedState() {
        hosted?.let {
            val room = it.asRoomState()
            canvasBridge.configureHost(
                it.id,
                room.participants.first(),
                it.endpoints.associateWith { endpoint ->
                    val profile = requireNotNull(peers[endpoint]).profile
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
        val archive = historyRepository ?: return
        val room = state.value
        val activityId = when {
            hosted?.hasGuests == true -> hosted?.id
            hosted?.id != null && acceptedActivityId == hosted?.id -> hosted?.id
            client?.credential?.isNotEmpty() == true -> client?.id
            else -> null
        } ?: return
        if (room.participants.none { it.id == room.participantId }) return
        acceptedActivityId = activityId
        val previous = pendingArchives[activityId]
        val currentIds = room.participants.map { it.id }.toSet()
        val people = (room.participants + previous?.participants.orEmpty().filterNot { it.id in currentIds }).take(48)
        pendingArchives[activityId] = PendingArchive(activityId, people, room.board, previous?.startedAtEpochMillis ?: archive.timestamp())
        if (historyCheckpointJob?.isActive == true || closing.value) return
        historyCheckpointJob = scope.launch {
            delay(500)
            operations.withLock {
                historyCheckpointJob = null
                flushPendingArchives().onFailure(::showError)
            }
        }
    }

    private suspend fun flushHistoryNow(): Result<Unit> {
        historyCheckpointJob?.cancel()
        historyCheckpointJob = null
        return flushPendingArchives()
    }

    private fun requireHistoryCapacity(activityId: String?) {
        require(historyRepository == null || (activityId != null && activityId in pendingArchives) || pendingArchives.size < 100) {
            "Past huddles could not be saved. Free some device storage before starting another huddle."
        }
    }

    private suspend fun flushPendingArchives(): Result<Unit> {
        val archive = historyRepository ?: return Result.success(Unit)
        var failure: Throwable? = null
        for (pending in pendingArchives.values.toList()) {
            val result = archive.save(pending.id, pending.participants, pending.board, pending.startedAtEpochMillis)
            if (result.isSuccess) pendingArchives.remove(pending.id) else failure = failure ?: result.exceptionOrNull()
        }
        return failure?.let { Result.failure(it) } ?: Result.success(Unit)
    }

    private fun watchAdmission(activity: ClientActivity) {
        admissionTimer?.cancel()
        admissionTimer = scope.launch {
            delay(20_000)
            operations.withLock {
                if (client === activity && activity.awaitingSnapshot) {
                    if (activity.credential.isEmpty()) {
                        client = null
                        mutableState.value = DrawingRoomState(error = "The host did not finish admission. Ask for another invitation.")
                    } else {
                        mutableState.update { it.copy(status = RoomConnectionStatus.DISCONNECTED, error = "The host did not finish admission. Reconnect to try again.") }
                    }
                    mutablePeople.update { it.copy(error = "The host did not finish admission. Ask for another invitation.") }
                }
            }
        }
    }

    private fun publishPeople() {
        mutablePeople.update {
            it.copy(
                people = peers.values.sortedWith(compareBy<NearbyPerson> { person -> person.profile.displayName.lowercase() }.thenBy { person -> person.profile.id }),
                invitation = incoming.values.firstOrNull()?.let { invitation -> NearbyInvitation(invitation.id, invitation.person) },
                outgoingInvitations = outgoing.values.map { invitation -> invitation.endpointId }.toSet(),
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

    private suspend fun operation(block: suspend () -> Unit): Result<Unit> = backgroundExecutor.execute {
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

    private data class PendingInvitation(val id: String, val endpointId: String, val activityId: String, val person: NearbyPerson)
    private class ClientActivity(val id: String, val hostProfileId: String, var hostEndpoint: String, var credential: String = "", var awaitingSnapshot: Boolean = true)
    private data class PendingArchive(val id: String, val participants: List<Participant>, val board: DrawingBoard, val startedAtEpochMillis: Long)
}
