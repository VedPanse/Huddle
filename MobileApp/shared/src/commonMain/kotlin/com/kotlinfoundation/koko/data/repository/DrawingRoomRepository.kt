package com.kotlinfoundation.koko.data.repository

import com.benasher44.uuid.uuid4
import com.kotlinfoundation.koko.data.BackgroundExecutor
import com.kotlinfoundation.koko.data.source.localnetwork.RoomHost
import com.kotlinfoundation.koko.data.source.remote.apiservices.LocalRoomApiService
import com.kotlinfoundation.koko.data.source.remote.request.drawing.UpdateStrokeRequest
import com.kotlinfoundation.koko.data.source.remote.request.drawing.asRequest
import com.kotlinfoundation.koko.data.source.remote.response.drawing.BoardClearedResponse
import com.kotlinfoundation.koko.data.source.remote.response.drawing.ParticipantsChangedResponse
import com.kotlinfoundation.koko.data.source.remote.response.drawing.RoomErrorResponse
import com.kotlinfoundation.koko.data.source.remote.response.drawing.RoomSnapshotResponse
import com.kotlinfoundation.koko.data.source.remote.response.drawing.ServerMessageResponse
import com.kotlinfoundation.koko.data.source.remote.response.drawing.StrokeUpdatedResponse
import com.kotlinfoundation.koko.domain.model.drawing.DrawingRoomState
import com.kotlinfoundation.koko.domain.model.drawing.DrawingStroke
import com.kotlinfoundation.koko.domain.model.drawing.Participant
import com.kotlinfoundation.koko.domain.model.drawing.RoomConnectionStatus
import com.kotlinfoundation.koko.domain.model.drawing.RoomInvite
import io.ktor.client.plugins.websocket.DefaultClientWebSocketSession
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.time.Duration.Companion.milliseconds

/**
 * Owns one local session. The host is authoritative; reconnect always replaces accepted state
 * from a snapshot. Screen drafts and form values are deliberately absent from this repository.
 *
 * The stable DrawingSession and local host/join entry points retain one socket lifecycle and operation lock.
 */
@Suppress("TooManyFunctions")
class DrawingRoomRepository(
    private val host: RoomHost,
    private val api: LocalRoomApiService,
    dispatcher: CoroutineDispatcher,
    private val backgroundExecutor: BackgroundExecutor,
) : DrawingSession {
    private val scope = CoroutineScope(SupervisorJob() + dispatcher)
    private val operations = Mutex()
    private val mutableState = MutableStateFlow(DrawingRoomState())
    override val state = mutableState.asStateFlow()
    val canHost: Boolean get() = host.isSupported

    private var session: DefaultClientWebSocketSession? = null
    private var receiver: Job? = null
    private var invite: RoomInvite? = null
    private var participant: Participant? = null
    private var resumeToken: String = ""

    suspend fun host(name: String): Result<Unit> =
        backgroundExecutor.execute {
            operations.withLock {
                require(state.value.status == RoomConnectionStatus.IDLE) { "Leave the current room first." }
                val identity = newParticipant(name)
                resumeToken = uuid4().toString().replace("-", "")
                val hosted = host.start()
                mutableState.value =
                    DrawingRoomState(
                        isHost = true,
                        inviteLinks = hosted.invites.map(RoomInvite::asConnectionText),
                        participantId = identity.id,
                    )
                // Session rollback must release resources for any failed native/network operation, then rethrow the original exception.
                @Suppress("TooGenericExceptionCaught")
                try {
                    open(hosted.localInvite, identity)
                } catch (error: Exception) {
                    withContext(NonCancellable) { host.stop() }
                    mutableState.value = DrawingRoomState()
                    throw error
                }
                Result.success(Unit)
            }
        }

    suspend fun join(
        connectionText: String,
        name: String,
    ): Result<Unit> =
        backgroundExecutor.execute {
            operations.withLock {
                require(state.value.status == RoomConnectionStatus.IDLE) { "Leave the current room first." }
                val endpoint = RoomInvite.parse(connectionText)
                val identity = newParticipant(name)
                resumeToken = uuid4().toString().replace("-", "")
                mutableState.value = DrawingRoomState(participantId = identity.id)
                open(endpoint, identity)
                Result.success(Unit)
            }
        }

    suspend fun reconnect(): Result<Unit> =
        backgroundExecutor.execute {
            operations.withLock {
                require(state.value.status == RoomConnectionStatus.DISCONNECTED) { "The room is not disconnected." }
                val endpoint = requireNotNull(invite) { "Join a room first." }
                val identity = requireNotNull(participant) { "Join a room first." }
                detach()
                open(endpoint, identity)
                Result.success(Unit)
            }
        }

    override suspend fun sendStroke(
        stroke: DrawingStroke,
        boardGeneration: Long,
    ): Result<Unit> =
        backgroundExecutor.execute {
            operations.withLock {
                require(state.value.status == RoomConnectionStatus.CONNECTED) { "Reconnect before drawing." }
                require(stroke.authorId == state.value.participantId) { "You can only send your own strokes." }
                require(boardGeneration == state.value.board.generation) { "The canvas was cleared. Start a new stroke." }
                api.send(requireNotNull(session), UpdateStrokeRequest(stroke.asRequest(), boardGeneration))
                Result.success(Unit)
            }
        }

    override suspend fun clearBoard(): Result<Unit> =
        backgroundExecutor.execute {
            operations.withLock {
                require(state.value.isHost && state.value.status == RoomConnectionStatus.CONNECTED) {
                    "Only the connected desktop host can clear the canvas."
                }
                host.clearBoard()
                Result.success(Unit)
            }
        }

    override suspend fun leave(): Result<Unit> =
        backgroundExecutor.execute {
            operations.withLock {
                detach()
                host.stop()
                invite = null
                participant = null
                resumeToken = ""
                mutableState.value = DrawingRoomState()
                Result.success(Unit)
            }
        }

    /** Release the socket, server and owned scope when the prototype screen is disposed. */
    override fun close() {
        scope.launch {
            try {
                withContext(NonCancellable) {
                    operations.withLock {
                        detach()
                        host.stop()
                    }
                }
            } finally {
                api.close()
                scope.cancel()
            }
        }
    }

    private suspend fun open(
        endpoint: RoomInvite,
        identity: Participant,
    ) {
        invite = endpoint
        participant = identity
        mutableState.update { it.copy(status = RoomConnectionStatus.CONNECTING, error = null) }
        var opened: DefaultClientWebSocketSession? = null
        // Session rollback must release resources for any failed native/network operation, then rethrow the original exception.
        @Suppress("TooGenericExceptionCaught")
        try {
            val connected = api.connect(endpoint, identity, resumeToken)
            opened = connected
            val snapshot = withTimeoutOrNull(SNAPSHOT_TIMEOUT_MILLIS.milliseconds) { api.receive(connected) }
            require(snapshot is RoomSnapshotResponse) { "Room unavailable. Check the address, Wi-Fi and desktop host." }
            require(snapshot.participants.any { it.id == identity.id }) { "The room did not admit this participant." }
            session = connected
            apply(snapshot)
            mutableState.update { it.copy(status = RoomConnectionStatus.CONNECTED) }
            receiver = scope.launch { receiveUpdates(connected) }
        } catch (error: Exception) {
            opened?.cancel()
            mutableState.update {
                it.copy(
                    status = RoomConnectionStatus.DISCONNECTED,
                    error = "Could not join. Check the room address, Wi-Fi, permission and desktop firewall.",
                )
            }
            throw error
        }
    }

    private suspend fun receiveUpdates(connected: DefaultClientWebSocketSession) {
        try {
            while (true) {
                val message = api.receive(connected) ?: break
                apply(message)
            }
        } catch (error: CancellationException) {
            throw error
        } catch (_: Exception) {
            // A broken or out-of-order stream requires an authoritative snapshot, not guesswork.
        } finally {
            connected.cancel()
            if (session === connected) {
                mutableState.update {
                    it.copy(
                        status = RoomConnectionStatus.DISCONNECTED,
                        error = "Connection lost. Keep both devices on the same network and reconnect. The desktop host must remain open.",
                    )
                }
            }
        }
    }

    private fun apply(message: ServerMessageResponse) {
        mutableState.update { current ->
            when (message) {
                is RoomSnapshotResponse -> {
                    current.copy(
                        board = message.board.asDomain(),
                        participants = message.participants.map { it.asDomain() },
                        error = null,
                    )
                }

                is StrokeUpdatedResponse -> {
                    current.copy(
                        board = current.board.applyRemoteStroke(message.revision, message.stroke.asDomain(), message.generation),
                        error = null,
                    )
                }

                is BoardClearedResponse -> {
                    current.copy(
                        board = current.board.applyRemoteClear(message.revision, message.generation),
                        error = null,
                    )
                }

                is ParticipantsChangedResponse -> {
                    current.copy(participants = message.participants.map { it.asDomain() })
                }

                is RoomErrorResponse -> {
                    current.copy(error = message.message.take(MAX_ERROR_LENGTH))
                }
            }
        }
    }

    private suspend fun detach() {
        val oldSession = session
        session = null
        oldSession?.cancel()
        receiver?.cancelAndJoin()
        receiver = null
    }

    private fun newParticipant(name: String): Participant = Participant(uuid4().toString(), name.trim())
}

private const val MAX_ERROR_LENGTH = 200

private const val SNAPSHOT_TIMEOUT_MILLIS = 10_000L
