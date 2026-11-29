package com.kotlinfoundation.koko.data.source.localnetwork

import com.kotlinfoundation.koko.data.source.remote.drawing.DrawingProtocol
import com.kotlinfoundation.koko.data.source.remote.request.drawing.ClientMessageRequest
import com.kotlinfoundation.koko.data.source.remote.request.drawing.JoinRoomRequest
import com.kotlinfoundation.koko.data.source.remote.request.drawing.UpdateStrokeRequest
import com.kotlinfoundation.koko.data.source.remote.response.drawing.BoardClearedResponse
import com.kotlinfoundation.koko.data.source.remote.response.drawing.ParticipantsChangedResponse
import com.kotlinfoundation.koko.data.source.remote.response.drawing.RoomErrorResponse
import com.kotlinfoundation.koko.data.source.remote.response.drawing.RoomSnapshotResponse
import com.kotlinfoundation.koko.data.source.remote.response.drawing.ServerMessageResponse
import com.kotlinfoundation.koko.data.source.remote.response.drawing.StrokeUpdatedResponse
import com.kotlinfoundation.koko.data.source.remote.response.drawing.asResponse
import com.kotlinfoundation.koko.domain.model.drawing.DrawingBoard
import com.kotlinfoundation.koko.domain.model.drawing.DrawingLimits
import com.kotlinfoundation.koko.domain.model.drawing.Participant
import com.kotlinfoundation.koko.domain.model.drawing.RoomInvite
import io.ktor.server.application.install
import io.ktor.server.cio.CIO
import io.ktor.server.cio.CIOApplicationEngine
import io.ktor.server.engine.EmbeddedServer
import io.ktor.server.engine.embeddedServer
import io.ktor.server.routing.routing
import io.ktor.server.websocket.DefaultWebSocketServerSession
import io.ktor.server.websocket.WebSockets
import io.ktor.server.websocket.pingPeriod
import io.ktor.server.websocket.timeout
import io.ktor.server.websocket.webSocket
import io.ktor.websocket.CloseReason
import io.ktor.websocket.Frame
import io.ktor.websocket.close
import io.ktor.websocket.readText
import io.ktor.websocket.send
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.SerializationException
import java.net.Inet4Address
import java.net.NetworkInterface
import java.security.MessageDigest
import java.util.UUID
import java.util.concurrent.atomic.AtomicInteger
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.seconds

actual fun createRoomHost(dispatcher: CoroutineDispatcher): RoomHost = DesktopRoomHost(dispatcher)

/**
 * Owns one in-memory LAN room. All board mutations and admission snapshots are ordered by the
 * room mutex; bounded per-client queues prevent one stalled socket from blocking everybody.
 *
 * The invitation is a bearer credential, not transport encryption. This prototype deliberately
 * makes no claim to protect traffic from other users of the local network.
 */
class DesktopRoomHost(
    private val dispatcher: CoroutineDispatcher,
) : RoomHost {
    override val isSupported: Boolean = true

    private val lifecycleMutex = Mutex()
    private var running: RunningRoom? = null

    @Suppress("TooGenericExceptionCaught") // Any startup failure must close the server and lifetime, then rethrow unchanged.
    override suspend fun start(): HostedRoom =
        withContext(dispatcher) {
            lifecycleMutex.withLock {
                check(running == null) { "End the current room before creating another." }
                val room = HostedSession()
                val serverLifetime = SupervisorJob()
                val serverScope = CoroutineScope(dispatcher + serverLifetime)
                // Explicit ownership matters: the implicit withContext scope would make the long-lived
                // server its child, preventing start() from returning until that server stopped.
                val server =
                    serverScope.embeddedServer(CIO, host = "0.0.0.0", port = 0) {
                        install(WebSockets) {
                            pingPeriod = 20.seconds
                            timeout = 40.seconds
                            maxFrameSize = DrawingProtocol.MAX_FRAME_BYTES.toLong()
                        }
                        routing {
                            webSocket("/room") { room.serve(this) }
                        }
                    }
                try {
                    server.start(wait = false)
                    val port =
                        server.engine
                            .resolvedConnectors()
                            .first()
                            .port
                    val localInvite = RoomInvite("127.0.0.1", port, room.token)
                    val invites = localAddresses().map { RoomInvite(it, port, room.token) }
                    running = RunningRoom(server, room, serverLifetime)
                    HostedRoom(room.roomId, localInvite, invites.ifEmpty { listOf(localInvite) })
                } catch (error: Exception) {
                    withContext(NonCancellable) {
                        try {
                            server.stop(0, SERVER_STOP_TIMEOUT_MILLIS)
                        } finally {
                            serverLifetime.cancelAndJoin()
                        }
                    }
                    throw error
                }
            }
        }

    override suspend fun clearBoard() {
        val room =
            lifecycleMutex.withLock { running?.room }
                ?: error("Create a room before clearing its board.")
        room.clearBoard()
    }

    override suspend fun stop() =
        withContext(dispatcher + NonCancellable) {
            lifecycleMutex.withLock {
                val current = running ?: return@withLock
                running = null
                try {
                    current.room.close()
                    current.server.stop(0, SERVER_STOP_TIMEOUT_MILLIS)
                } finally {
                    current.lifetime.cancelAndJoin()
                }
            }
        }

    private data class RunningRoom(
        val server: EmbeddedServer<CIOApplicationEngine, CIOApplicationEngine.Configuration>,
        val room: HostedSession,
        val lifetime: Job,
    )
}

private class HostedSession {
    val roomId: String = UUID.randomUUID().toString()
    val token: String = UUID.randomUUID().toString().replace("-", "")

    private val mutex = Mutex()
    private val connections = AtomicInteger()
    private val peers = linkedMapOf<String, Peer>()
    private val identitySecrets = mutableMapOf<String, String>()
    private var board = DrawingBoard()
    private var closed = false

    suspend fun serve(session: DefaultWebSocketServerSession) {
        if (connections.incrementAndGet() > MAX_CONNECTIONS) {
            connections.decrementAndGet()
            session.close(CloseReason(CloseReason.Codes.TRY_AGAIN_LATER, "Room is busy."))
        } else {
            serveAdmittedConnection(session)
        }
    }

    private suspend fun serveAdmittedConnection(session: DefaultWebSocketServerSession) {
        var peer: Peer? = null
        try {
            val join = withTimeoutOrNull(JOIN_TIMEOUT_MILLIS.milliseconds) { session.receiveMessage() } as? JoinRoomRequest
            if (join == null || !validJoin(join, token)) {
                session.close(CloseReason(CloseReason.Codes.VIOLATED_POLICY, "Invalid room invitation."))
                return
            }
            val candidate = Peer(Participant(join.participantId, join.name.trim()), session)
            val admitted = admit(join, candidate)
            if (!admitted) {
                session.close(CloseReason(CloseReason.Codes.VIOLATED_POLICY, "Room full or identity not admitted."))
                return
            }
            peer = candidate
            exchangeUpdates(session, candidate)
        } catch (error: CancellationException) {
            throw error
        } catch (_: SerializationException) {
            session.close(CloseReason(CloseReason.Codes.CANNOT_ACCEPT, "Malformed drawing message."))
        } catch (_: IllegalArgumentException) {
            session.close(CloseReason(CloseReason.Codes.CANNOT_ACCEPT, "Invalid drawing message."))
        } finally {
            withContext(NonCancellable) {
                peer?.let { departed ->
                    mutex.withLock {
                        if (peers[departed.participant.id] === departed) {
                            peers.remove(departed.participant.id)
                            if (!closed) broadcast(ParticipantsChangedResponse(participants()))
                        }
                        departed.outgoing.close()
                    }
                }
                connections.decrementAndGet()
            }
        }
    }

    private suspend fun admit(
        join: JoinRoomRequest,
        candidate: Peer,
    ): Boolean =
        mutex.withLock {
            val previousSecret = identitySecrets[join.participantId]
            val previousPeer = peers[join.participantId]
            val identityMatches =
                previousSecret == null ||
                    MessageDigest.isEqual(previousSecret.toByteArray(), join.resumeToken.toByteArray())
            if (closed || !identityMatches || admissionCapacityReached(previousPeer, previousSecret)) {
                false
            } else {
                identitySecrets[join.participantId] = join.resumeToken
                peers[join.participantId] = candidate
                // Queueing the snapshot while holding the same lock as updates eliminates
                // the race where a joining client misses an operation between snapshot and subscription.
                candidate.enqueue(snapshot())
                broadcast(ParticipantsChangedResponse(participants()))
                // A lost Wi-Fi link can leave its old socket alive until heartbeat expiry.
                // Only possession of the private resume credential can replace that socket.
                previousPeer?.session?.cancel(CancellationException("Participant reconnected."))
                true
            }
        }

    private fun admissionCapacityReached(
        previousPeer: Peer?,
        previousSecret: String?,
    ): Boolean =
        (previousPeer == null && peers.size >= MAX_PARTICIPANTS) ||
            (previousSecret == null && identitySecrets.size >= MAX_IDENTITIES)

    private suspend fun exchangeUpdates(
        session: DefaultWebSocketServerSession,
        candidate: Peer,
    ) {
        val writer =
            session.launch {
                for (message in candidate.outgoing) session.send(message)
            }
        try {
            for (frame in session.incoming) {
                val request = decode(frame)
                if (request !is UpdateStrokeRequest) {
                    session.close(CloseReason(CloseReason.Codes.VIOLATED_POLICY, "Expected a drawing update."))
                    break
                }
                update(candidate, request)
            }
        } finally {
            writer.cancelAndJoin()
        }
    }

    suspend fun clearBoard() =
        mutex.withLock {
            check(!closed) { "This room has ended." }
            board = board.clear()
            broadcast(BoardClearedResponse(board.revision, board.generation))
        }

    suspend fun close() =
        mutex.withLock {
            closed = true
            peers.values.forEach { it.session.cancel(CancellationException("Room ended.")) }
            peers.clear()
        }

    private suspend fun update(
        peer: Peer,
        request: UpdateStrokeRequest,
    ) = mutex.withLock {
        if (closed || peers[peer.participant.id] !== peer) return@withLock
        if (request.boardGeneration != board.generation) {
            peer.enqueue(RoomErrorResponse("The board was cleared. Start a new stroke."))
            return@withLock
        }
        try {
            val stroke = request.stroke.asDomain(peer.participant.id)
            val next = board.update(stroke)
            if (next == board) return@withLock
            // A room snapshot must always fit the same bounded frame accepted by every client.
            // Limiting individual strokes alone cannot guarantee this for a long session.
            if (encode(snapshot(next)).encodeToByteArray().size > DrawingProtocol.MAX_FRAME_BYTES - SNAPSHOT_RESERVE_BYTES) {
                peer.enqueue(RoomErrorResponse("The board is full. Ask the host to clear it."))
                return@withLock
            }
            board = next
            broadcast(StrokeUpdatedResponse(board.revision, stroke.asResponse(), board.generation))
        } catch (_: IllegalArgumentException) {
            peer.enqueue(RoomErrorResponse("Drawing update rejected: invalid or conflicting stroke."))
        }
    }

    private fun participants() = peers.values.map { it.participant.asResponse() }

    private fun snapshot(value: DrawingBoard = board) =
        RoomSnapshotResponse(
            roomId = roomId,
            board = value.asResponse(),
            participants = participants(),
        )

    private fun broadcast(message: ServerMessageResponse) {
        val encoded = encode(message)
        peers.values.forEach { it.enqueue(encoded) }
    }

    private class Peer(
        val participant: Participant,
        val session: DefaultWebSocketServerSession,
    ) {
        val outgoing = Channel<String>(capacity = PEER_QUEUE_CAPACITY)

        fun enqueue(message: ServerMessageResponse) = enqueue(encode(message))

        fun enqueue(message: String) {
            if (outgoing.trySend(message).isFailure) {
                session.cancel(CancellationException("Connection is too slow. Reconnect for a snapshot."))
            }
        }
    }

    private companion object {
        const val MAX_PARTICIPANTS = 8
        const val MAX_CONNECTIONS = 16
        const val MAX_IDENTITIES = 64

        // Admission can add participant metadata after the last stroke was accepted.
        const val SNAPSHOT_RESERVE_BYTES = 4_096
    }
}

private suspend fun DefaultWebSocketServerSession.receiveMessage(): ClientMessageRequest = decode(incoming.receive())

private fun decode(frame: Frame): ClientMessageRequest {
    require(frame is Frame.Text) { "Text frames are required." }
    require(frame.data.size <= DrawingProtocol.MAX_FRAME_BYTES) { "Message exceeds the frame limit." }
    return DrawingProtocol.json.decodeFromString<ClientMessageRequest>(frame.readText())
}

private fun encode(message: ServerMessageResponse): String = DrawingProtocol.json.encodeToString(message)

private fun localAddresses(): List<String> =
    NetworkInterface
        .getNetworkInterfaces()
        .toList()
        .filter { it.isUp && !it.isLoopback && !it.isVirtual }
        .flatMap { it.inetAddresses.toList() }
        .asSequence()
        .filterIsInstance<Inet4Address>()
        .filter { it.isSiteLocalAddress }
        .map { it.hostAddress }
        .distinct()
        .sorted()
        .toList()

private const val JOIN_TIMEOUT_MILLIS = 5_000L
private const val PEER_QUEUE_CAPACITY = 32
private const val SERVER_STOP_TIMEOUT_MILLIS = 1_000L

private fun validJoin(
    join: JoinRoomRequest,
    expectedToken: String,
): Boolean =
    join.protocolVersion == DrawingProtocol.VERSION &&
        MessageDigest.isEqual(join.token.toByteArray(), expectedToken.toByteArray()) &&
        join.resumeToken.matches(Regex("[a-f0-9]{32}")) &&
        join.participantId.matches(Regex("[A-Za-z0-9-]{1,64}")) &&
        join.name.trim().length in 1..DrawingLimits.MAX_NAME_LENGTH &&
        join.name.none { it.isISOControl() }
