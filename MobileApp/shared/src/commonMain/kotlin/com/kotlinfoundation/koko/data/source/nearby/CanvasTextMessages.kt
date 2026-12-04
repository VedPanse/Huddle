package com.kotlinfoundation.koko.data.source.nearby

import com.benasher44.uuid.uuid4
import com.kotlinfoundation.koko.domain.model.drawing.Participant
import com.kotlinfoundation.koko.domain.model.drawing.requireValidDrawingId
import com.kotlinfoundation.koko.domain.model.nearby.HuddleTextMessage
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

@Serializable
@SerialName("canvas_text_submit")
internal data class CanvasTextRequest(
    @SerialName("activity_id") override val activityId: String,
    @SerialName("connection") val connection: String,
    @SerialName("id") val id: String,
    @SerialName("text") val text: String,
) : CanvasWireMessage

@Serializable
@SerialName("canvas_text_post")
internal data class CanvasTextResponse(
    @SerialName("activity_id") override val activityId: String,
    @SerialName("connection") val connection: String,
    @SerialName("id") val id: String,
    @SerialName("author") val authorId: String,
    @SerialName("name") val authorName: String,
    @SerialName("text") val text: String,
) : CanvasWireMessage

/** Called under the canvas mutex. Messages are delivered live and never enter a snapshot or archive. */
internal class CanvasTextMessages(
    private val state: MutableStateFlow<CanvasLiveState>,
    private val context: () -> CanvasRoomContext,
    private val session: CanvasInkSession,
    private val send: suspend (String, CanvasWireMessage) -> Unit,
) {
    fun refreshAvailability() {
        val available =
            context().let { room ->
                if (room.isHost) {
                    room.members.keys.any { session.peers.messagingStream(it) != null }
                } else {
                    session.clientMessagingStream() != null
                }
            }
        state.value = state.value.copy(messagingAvailable = available)
    }

    suspend fun submit(
        expectedActivityId: String,
        input: String,
    ) {
        val room = context()
        require(
            expectedActivityId == room.activityId && room.activityId.isNotEmpty() && state.value.ready && state.value.messagingAvailable,
        ) {
            "Open a shared canvas with someone using this version of Huddle before messaging."
        }
        val text = checkedText(input)
        val id = uuid4().toString()
        if (room.isHost) {
            publish(room.owner, id, text)
        } else {
            val connection = requireNotNull(session.clientMessagingStream())
            send(requireNotNull(room.hostEndpoint), CanvasTextRequest(room.activityId, connection, id, text))
        }
    }

    suspend fun requested(
        endpoint: String,
        request: CanvasTextRequest,
    ) {
        val room = context()
        if (!room.isHost || !state.value.ready || request.connection != session.peers.messagingStream(endpoint)) return
        publish(room.members.getValue(endpoint), request.id, checkedText(request.text))
    }

    fun received(
        endpoint: String,
        response: CanvasTextResponse,
    ) {
        val room = context()
        val fromHost = !room.isHost && endpoint == room.hostEndpoint
        if (!fromHost || !state.value.ready || response.connection != session.clientMessagingStream()) {
            return
        }
        append(Participant(response.authorId, response.authorName), response.id, checkedText(response.text))
    }

    private suspend fun publish(
        author: Participant,
        id: String,
        text: String,
    ) {
        if (!append(author, id, text)) return
        val room = context()
        for (endpoint in room.members.keys) {
            val stream = session.peers.messagingStream(endpoint) ?: continue
            send(endpoint, CanvasTextResponse(room.activityId, stream, id, author.id, author.name, text))
        }
    }

    private fun append(
        author: Participant,
        id: String,
        text: String,
    ): Boolean {
        requireValidDrawingId(id)
        val current = state.value
        val key = "${author.id}/$id"
        if (current.messages.any { it.id == key }) return false
        val message = HuddleTextMessage(key, author.id, author.name, text)
        state.value = current.copy(messages = (current.messages + message).takeLast(HuddleTextMessage.HISTORY_LIMIT))
        return true
    }

    private fun checkedText(input: String): String {
        require(input.length in 1..HuddleTextMessage.MAX_LENGTH && input.isNotBlank()) {
            "Enter a message of up to ${HuddleTextMessage.MAX_LENGTH} characters."
        }
        require(input.none { it.isISOControl() && it != '\n' && it != '\t' }) { "The message contains unsupported characters." }
        return input.trim()
    }
}
