package com.kotlinfoundation.koko.data.source.remote.response.drawing

import com.kotlinfoundation.koko.domain.model.drawing.DrawingBoard
import com.kotlinfoundation.koko.domain.model.drawing.DrawingPoint
import com.kotlinfoundation.koko.domain.model.drawing.DrawingStroke
import com.kotlinfoundation.koko.domain.model.drawing.Participant
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/** Every host message has an explicit discriminator; domain models remain serialization-free. */
@Serializable
sealed interface ServerMessageResponse

@Serializable
@SerialName("room_snapshot")
data class RoomSnapshotResponse(
    @SerialName("room_id") val roomId: String,
    @SerialName("board") val board: DrawingBoardResponse,
    @SerialName("participants") val participants: List<ParticipantResponse>,
) : ServerMessageResponse

@Serializable
@SerialName("stroke_updated")
data class StrokeUpdatedResponse(
    @SerialName("revision") val revision: Long,
    @SerialName("stroke") val stroke: DrawingStrokeResponse,
    @SerialName("generation") val generation: Long = 0,
) : ServerMessageResponse

@Serializable
@SerialName("participants_changed")
data class ParticipantsChangedResponse(
    @SerialName("participants") val participants: List<ParticipantResponse>,
) : ServerMessageResponse

@Serializable
@SerialName("board_cleared")
data class BoardClearedResponse(
    @SerialName("revision") val revision: Long,
    @SerialName("generation") val generation: Long,
) : ServerMessageResponse

@Serializable
@SerialName("room_error")
data class RoomErrorResponse(
    @SerialName("message") val message: String,
) : ServerMessageResponse

@Serializable
data class DrawingPointResponse(
    @SerialName("x") val x: Float,
    @SerialName("y") val y: Float,
) {
    fun asDomain(): DrawingPoint = DrawingPoint(x, y)
}

@Serializable
data class DrawingStrokeResponse(
    @SerialName("id") val id: String,
    @SerialName("author_id") val authorId: String,
    @SerialName("color_argb") val colorArgb: Long,
    @SerialName("width") val width: Float,
    @SerialName("points") val points: List<DrawingPointResponse>,
) {
    fun asDomain(): DrawingStroke =
        DrawingStroke(
            id = id,
            authorId = authorId,
            colorArgb = colorArgb,
            width = width,
            points = points.map { it.asDomain() },
        )
}

@Serializable
data class DrawingBoardResponse(
    @SerialName("revision") val revision: Long,
    @SerialName("strokes") val strokes: List<DrawingStrokeResponse>,
    @SerialName("generation") val generation: Long = 0,
) {
    fun asDomain(): DrawingBoard =
        DrawingBoard(
            revision = revision,
            strokes = strokes.map { it.asDomain() },
            generation = generation,
        )
}

@Serializable
data class ParticipantResponse(
    @SerialName("id") val id: String,
    @SerialName("name") val name: String,
) {
    fun asDomain(): Participant = Participant(id, name)
}

fun DrawingPoint.asResponse(): DrawingPointResponse = DrawingPointResponse(x, y)

fun DrawingStroke.asResponse(): DrawingStrokeResponse =
    DrawingStrokeResponse(
        id = id,
        authorId = authorId,
        colorArgb = colorArgb,
        width = width,
        points = points.map { it.asResponse() },
    )

fun DrawingBoard.asResponse(): DrawingBoardResponse =
    DrawingBoardResponse(
        revision = revision,
        strokes = strokes.map { it.asResponse() },
        generation = generation,
    )

fun Participant.asResponse(): ParticipantResponse = ParticipantResponse(id, name)
