package com.kotlinfoundation.koko.data.source.remote.apiservices

import com.kotlinfoundation.koko.data.source.remote.drawing.DrawingProtocol
import com.kotlinfoundation.koko.data.source.remote.request.drawing.ClientMessageRequest
import com.kotlinfoundation.koko.data.source.remote.request.drawing.JoinRoomRequest
import com.kotlinfoundation.koko.data.source.remote.response.drawing.ServerMessageResponse
import com.kotlinfoundation.koko.domain.model.drawing.Participant
import com.kotlinfoundation.koko.domain.model.drawing.RoomInvite
import io.ktor.client.HttpClient
import io.ktor.client.plugins.websocket.DefaultClientWebSocketSession
import io.ktor.client.plugins.websocket.webSocketSession
import io.ktor.client.request.url
import io.ktor.websocket.Frame
import io.ktor.websocket.readText
import io.ktor.websocket.send
import kotlinx.coroutines.cancel
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.time.Duration.Companion.milliseconds

/** Raw local WebSocket I/O; no Firebase interceptor, remote base URL, or credential logging. */
class LocalRoomApiService(
    private val client: HttpClient,
) {
    suspend fun connect(
        invite: RoomInvite,
        participant: Participant,
        resumeToken: String,
    ): DefaultClientWebSocketSession {
        val session =
            withTimeoutOrNull(CONNECT_TIMEOUT_MILLIS.milliseconds) {
                client.webSocketSession { url("ws://${invite.host}:${invite.port}/room") }
            } ?: error("The desktop did not respond. Check the Wi-Fi and firewall, then try again.")
        // The newly opened socket must close for any failure, including cancellation and Errors, before rethrowing.
        @Suppress("TooGenericExceptionCaught")
        try {
            send(session, JoinRoomRequest(invite.token, participant.id, participant.name, resumeToken = resumeToken))
            return session
        } catch (error: Throwable) {
            session.cancel()
            throw error
        }
    }

    suspend fun send(
        session: DefaultClientWebSocketSession,
        request: ClientMessageRequest,
    ) {
        val text = DrawingProtocol.json.encodeToString<ClientMessageRequest>(request)
        require(text.encodeToByteArray().size <= DrawingProtocol.MAX_FRAME_BYTES) { "The drawing update is too large." }
        val sent =
            withTimeoutOrNull(SEND_TIMEOUT_MILLIS.milliseconds) {
                session.send(text)
                true
            } ?: false
        if (!sent) {
            session.cancel()
            error("The connection stopped responding. Reconnect to refresh the canvas.")
        }
    }

    suspend fun receive(session: DefaultClientWebSocketSession): ServerMessageResponse? {
        for (frame in session.incoming) {
            require(frame is Frame.Text) { "The room sent an unsupported message." }
            require(frame.data.size <= DrawingProtocol.MAX_FRAME_BYTES) { "The room message is too large." }
            return DrawingProtocol.json.decodeFromString<ServerMessageResponse>(frame.readText())
        }
        return null
    }

    fun close() = client.close()
}

private const val CONNECT_TIMEOUT_MILLIS = 10_000L
private const val SEND_TIMEOUT_MILLIS = 5_000L
