package com.kotlinfoundation.koko.data.source.remote.request.drawing

import com.kotlinfoundation.koko.data.source.remote.drawing.DrawingProtocol
import com.kotlinfoundation.koko.data.source.remote.response.drawing.DrawingPointResponse
import com.kotlinfoundation.koko.data.source.remote.response.drawing.asResponse
import com.kotlinfoundation.koko.domain.model.drawing.DrawingStroke
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

@Serializable
sealed interface ClientMessageRequest

/** The first message authenticates room admission and identifies the client's protocol version. */
@Serializable
@SerialName("join_room")
data class JoinRoomRequest(
    @SerialName("token") val token: String,
    @SerialName("participant_id") val participantId: String,
    @SerialName("name") val name: String,
    @SerialName("protocol_version") val protocolVersion: Int = DrawingProtocol.VERSION,
    @SerialName("resume_token") val resumeToken: String = "",
) : ClientMessageRequest {
    override fun toString(): String =
        "JoinRoomRequest(token=<redacted>, participantId=$participantId, name=$name, " +
            "protocolVersion=$protocolVersion, resumeToken=<redacted>)"
}

@Serializable
@SerialName("update_stroke")
data class UpdateStrokeRequest(
    @SerialName("stroke") val stroke: DrawingStrokeRequest,
    @SerialName("board_generation") val boardGeneration: Long = 0,
) : ClientMessageRequest

/** Author identity is deliberately absent: the host derives it from the admitted connection. */
@Serializable
data class DrawingStrokeRequest(
    @SerialName("id") val id: String,
    @SerialName("color_argb") val colorArgb: Long,
    @SerialName("width") val width: Float,
    @SerialName("points") val points: List<DrawingPointResponse>,
) {
    fun asDomain(authorId: String): DrawingStroke =
        DrawingStroke(
            id = id,
            authorId = authorId,
            colorArgb = colorArgb,
            width = width,
            points = points.map { it.asDomain() },
        )
}

fun DrawingStroke.asRequest(): DrawingStrokeRequest =
    DrawingStrokeRequest(
        id = id,
        colorArgb = colorArgb,
        width = width,
        points = points.map { it.asResponse() },
    )
