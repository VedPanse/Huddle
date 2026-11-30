package com.kotlinfoundation.koko.drawing

import com.kotlinfoundation.koko.data.source.localnetwork.DesktopRoomHost
import com.kotlinfoundation.koko.data.source.localnetwork.HostedRoom
import com.kotlinfoundation.koko.data.source.remote.drawing.DrawingProtocol
import com.kotlinfoundation.koko.data.source.remote.request.drawing.ClientMessageRequest
import com.kotlinfoundation.koko.data.source.remote.request.drawing.DrawingStrokeRequest
import com.kotlinfoundation.koko.data.source.remote.request.drawing.JoinRoomRequest
import com.kotlinfoundation.koko.data.source.remote.request.drawing.UpdateStrokeRequest
import com.kotlinfoundation.koko.data.source.remote.response.drawing.BoardClearedResponse
import com.kotlinfoundation.koko.data.source.remote.response.drawing.DrawingPointResponse
import com.kotlinfoundation.koko.data.source.remote.response.drawing.ParticipantsChangedResponse
import com.kotlinfoundation.koko.data.source.remote.response.drawing.RoomErrorResponse
import com.kotlinfoundation.koko.data.source.remote.response.drawing.RoomSnapshotResponse
import com.kotlinfoundation.koko.data.source.remote.response.drawing.ServerMessageResponse
import com.kotlinfoundation.koko.data.source.remote.response.drawing.StrokeUpdatedResponse
import io.ktor.client.HttpClient
import io.ktor.client.plugins.websocket.DefaultClientWebSocketSession
import io.ktor.client.plugins.websocket.WebSockets
import io.ktor.client.plugins.websocket.webSocketSession
import io.ktor.websocket.CloseReason
import io.ktor.websocket.Frame
import io.ktor.websocket.close
import io.ktor.websocket.readText
import io.ktor.websocket.send
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlinx.serialization.decodeFromString
import kotlinx.serialization.encodeToString
import java.io.EOFException
import java.util.UUID
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** Real sockets on an ephemeral loopback port; no internet, GUI, cloud, or emulator is involved. */
class DesktopRoomHostTest {
    @Test
    fun `two peers receive ordered live strokes and late join receives the same board`() =
        runBlocking {
            withRoom { _, room, client ->
                val first = client.join(room, "first")
                first.awaitMessage<RoomSnapshotResponse>()
                val second = client.join(room, "second")
                second.awaitMessage<RoomSnapshotResponse>()
                assertEquals(2, first.awaitParticipants(2).participants.size)

                first.sendRequest(UpdateStrokeRequest(stroke("one")))
                val acknowledged = first.awaitMessage<StrokeUpdatedResponse>()
                val received = second.awaitMessage<StrokeUpdatedResponse>()
                assertEquals(acknowledged, received)
                assertEquals("first", received.stroke.authorId)
                assertEquals(1L, received.revision)

                // A repeated operation followed by a second stroke on the same socket provides an
                // ordering barrier: the subsequent acknowledgement proves the duplicate was processed.
                first.sendRequest(UpdateStrokeRequest(stroke("one")))
                first.sendRequest(UpdateStrokeRequest(stroke("two")))
                assertEquals(2L, first.awaitMessage<StrokeUpdatedResponse>().revision)
                assertEquals(2L, second.awaitMessage<StrokeUpdatedResponse>().revision)

                val late = client.join(room, "late")
                val snapshot = late.awaitMessage<RoomSnapshotResponse>()
                assertEquals(room.roomId, snapshot.roomId)
                assertEquals(2L, snapshot.board.revision)
                assertEquals(listOf("one", "two"), snapshot.board.strokes.map { it.id })
            }
        }

    @Test
    fun `reconnecting participant receives contributions made while disconnected`() =
        runBlocking {
            withRoom { _, room, client ->
                val first = client.join(room, "first")
                first.awaitMessage<RoomSnapshotResponse>()
                val second = client.join(room, "second")
                second.awaitMessage<RoomSnapshotResponse>()
                second.awaitParticipants(2)
                first.sendRequest(UpdateStrokeRequest(stroke("before")))
                first.awaitMessage<StrokeUpdatedResponse>()
                second.awaitMessage<StrokeUpdatedResponse>()

                first.close()
                second.awaitParticipants(1)
                second.sendRequest(UpdateStrokeRequest(stroke("during")))
                second.awaitMessage<StrokeUpdatedResponse>()

                val reconnected = client.join(room, "first")
                val snapshot = reconnected.awaitMessage<RoomSnapshotResponse>()
                assertEquals(listOf("before", "during"), snapshot.board.strokes.map { it.id })
                assertEquals(listOf("first", "second"), snapshot.participants.map { it.id }.sorted())
                assertEquals(2L, snapshot.board.revision)
            }
        }

    @Test
    fun `wrong token and duplicate live identity are rejected before a snapshot`() =
        runBlocking {
            withRoom { _, room, client ->
                val invalid = client.join(room, "invalid", token = "incorrect-token")
                assertEquals(
                    CloseReason.Codes.VIOLATED_POLICY.code,
                    withTimeout(5_000) { invalid.closeReason.await() }?.code,
                )

                val first = client.join(room, "first")
                first.awaitMessage<RoomSnapshotResponse>()
                val duplicate = client.join(room, "first", resumeToken = "f".repeat(32))
                assertEquals(
                    CloseReason.Codes.VIOLATED_POLICY.code,
                    withTimeout(5_000) { duplicate.closeReason.await() }?.code,
                )
                first.sendRequest(UpdateStrokeRequest(stroke("still-connected")))
                assertEquals("still-connected", first.awaitMessage<StrokeUpdatedResponse>().stroke.id)
            }
        }

    @Test
    fun `private resume credential replaces a stale active connection immediately`() =
        runBlocking {
            withRoom { _, room, client ->
                val old = client.join(room, "first")
                old.awaitMessage<RoomSnapshotResponse>()
                old.sendRequest(UpdateStrokeRequest(stroke("accepted")))
                old.awaitMessage<StrokeUpdatedResponse>()

                // Keep the previous socket open to reproduce the host's view of a lost Wi-Fi link.
                val replacement = client.join(room, "first")
                val snapshot = replacement.awaitMessage<RoomSnapshotResponse>()
                assertEquals(listOf("accepted"), snapshot.board.strokes.map { it.id })
                assertEquals(listOf("first"), snapshot.participants.map { it.id })
                withTimeout(5_000) {
                    try {
                        old.closeReason.await()
                    } catch (_: EOFException) {
                        // Revoking a stale socket may end TCP before its WebSocket close handshake.
                        assertTrue(old.closeReason.isCompleted)
                    }
                }

                replacement.sendRequest(UpdateStrokeRequest(stroke("after-reconnect")))
                assertEquals(2L, replacement.awaitMessage<StrokeUpdatedResponse>().revision)
            }
        }

    @Test
    fun `public identity and room invitation cannot impersonate a departed author`() =
        runBlocking {
            withRoom { _, room, client ->
                val author = client.join(room, "author")
                author.awaitMessage<RoomSnapshotResponse>()
                val witness = client.join(room, "witness")
                witness.awaitMessage<RoomSnapshotResponse>()
                witness.awaitParticipants(2)
                author.close()
                witness.awaitParticipants(1)

                val impostor = client.join(room, "author", resumeToken = "e".repeat(32))
                assertEquals(
                    CloseReason.Codes.VIOLATED_POLICY.code,
                    withTimeout(5_000) { impostor.closeReason.await() }?.code,
                )
                val returningAuthor = client.join(room, "author")
                assertEquals(2, returningAuthor.awaitMessage<RoomSnapshotResponse>().participants.size)
            }
        }

    @Test
    fun `invalid stroke does not mutate the board or disconnect other participants`() =
        runBlocking {
            withRoom { _, room, client ->
                val first = client.join(room, "first")
                first.awaitMessage<RoomSnapshotResponse>()
                first.sendRequest(
                    UpdateStrokeRequest(stroke("invalid").copy(points = listOf(DrawingPointResponse(2f, 0.5f)))),
                )
                assertTrue(first.awaitMessage<RoomErrorResponse>().message.isNotBlank())

                first.sendRequest(UpdateStrokeRequest(stroke("valid")))
                assertEquals(1L, first.awaitMessage<StrokeUpdatedResponse>().revision)
                val second = client.join(room, "second")
                assertEquals(
                    listOf("valid"),
                    second
                        .awaitMessage<RoomSnapshotResponse>()
                        .board.strokes
                        .map { it.id },
                )
            }
        }

    @Test
    fun `clear invalidates queued strokes from the previous board generation`() =
        runBlocking {
            withRoom { host, room, client ->
                val first = client.join(room, "first")
                first.awaitMessage<RoomSnapshotResponse>()
                first.sendRequest(UpdateStrokeRequest(stroke("old")))
                first.awaitMessage<StrokeUpdatedResponse>()

                host.clearBoard()
                val clear = first.awaitMessage<BoardClearedResponse>()
                assertEquals(1L, clear.generation)
                assertEquals(2L, clear.revision)
                first.sendRequest(UpdateStrokeRequest(stroke("delayed"), boardGeneration = 0))
                first.awaitMessage<RoomErrorResponse>()
                first.sendRequest(UpdateStrokeRequest(stroke("new"), boardGeneration = clear.generation))
                assertEquals(3L, first.awaitMessage<StrokeUpdatedResponse>().revision)

                val late = client.join(room, "late")
                val snapshot = late.awaitMessage<RoomSnapshotResponse>()
                assertEquals(listOf("new"), snapshot.board.strokes.map { it.id })
                assertEquals(1L, snapshot.board.generation)
            }
        }

    @Test
    fun `malformed message closes its connection without killing the host`() =
        runBlocking {
            withRoom { _, room, client ->
                val malformed = client.join(room, "malformed")
                malformed.awaitMessage<RoomSnapshotResponse>()
                malformed.send(Frame.Text("{not-json"))
                assertEquals(
                    CloseReason.Codes.CANNOT_ACCEPT.code,
                    withTimeout(5_000) { malformed.closeReason.await() }?.code,
                )
                val valid = client.join(room, "valid")
                assertEquals(0L, valid.awaitMessage<RoomSnapshotResponse>().board.revision)
            }
        }

    @Test
    fun `host can stop and create a new empty room with a new invitation`() =
        runBlocking {
            withRoom { host, room, client ->
                val first = client.join(room, "first")
                first.awaitMessage<RoomSnapshotResponse>()
                first.sendRequest(UpdateStrokeRequest(stroke("old-room")))
                first.awaitMessage<StrokeUpdatedResponse>()
                host.stop()
                // Ending the host may terminate TCP without a WebSocket close handshake. Both
                // outcomes are valid; an expired wait is not. Catch inside the bounded wait.
                withTimeout(5_000) { runCatching { first.closeReason.await() } }

                val next = host.start()
                assertTrue(room.localInvite.token != next.localInvite.token)
                val joined = client.join(next, "first")
                assertTrue(
                    joined
                        .awaitMessage<RoomSnapshotResponse>()
                        .board.strokes
                        .isEmpty(),
                )
            }
        }
}

private suspend fun withRoom(block: suspend (DesktopRoomHost, HostedRoom, HttpClient) -> Unit) {
    val host = DesktopRoomHost(Dispatchers.IO)
    val client = HttpClient { install(WebSockets) }
    try {
        withTimeout(20_000) { block(host, host.start(), client) }
    } finally {
        host.stop()
        client.close()
    }
}

private suspend fun HttpClient.join(
    room: HostedRoom,
    id: String,
    token: String = room.localInvite.token,
    resumeToken: String = UUID.nameUUIDFromBytes(id.toByteArray()).toString().replace("-", ""),
): DefaultClientWebSocketSession =
    webSocketSession(
        host = "127.0.0.1",
        port = room.localInvite.port,
        path = "/room",
    ).apply {
        sendRequest(JoinRoomRequest(token = token, participantId = id, name = id, resumeToken = resumeToken))
    }

private suspend fun DefaultClientWebSocketSession.sendRequest(request: ClientMessageRequest) {
    send(Frame.Text(DrawingProtocol.json.encodeToString(request)))
}

private suspend inline fun <reified T : ServerMessageResponse> DefaultClientWebSocketSession.awaitMessage(): T =
    withTimeout(5_000) {
        while (true) {
            val frame = incoming.receive()
            if (frame is Frame.Text) {
                val response = DrawingProtocol.json.decodeFromString<ServerMessageResponse>(frame.readText())
                if (response is T) return@withTimeout response
            }
        }
        error("Unreachable")
    }

private suspend fun DefaultClientWebSocketSession.awaitParticipants(count: Int): ParticipantsChangedResponse =
    withTimeout(5_000) {
        var message = awaitMessage<ParticipantsChangedResponse>()
        while (message.participants.size != count) message = awaitMessage()
        message
    }

private fun stroke(id: String) =
    DrawingStrokeRequest(
        id = id,
        colorArgb = 0xFF264653,
        width = 0.005f,
        points = listOf(DrawingPointResponse(0.1f, 0.2f), DrawingPointResponse(0.4f, 0.7f)),
    )
