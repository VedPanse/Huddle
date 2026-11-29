package com.kotlinfoundation.koko.drawing

import com.kotlinfoundation.koko.data.source.remote.drawing.DrawingProtocol
import com.kotlinfoundation.koko.data.source.remote.request.drawing.ClientMessageRequest
import com.kotlinfoundation.koko.data.source.remote.request.drawing.JoinRoomRequest
import com.kotlinfoundation.koko.data.source.remote.request.drawing.UpdateStrokeRequest
import com.kotlinfoundation.koko.data.source.remote.request.drawing.asRequest
import com.kotlinfoundation.koko.data.source.remote.response.drawing.BoardClearedResponse
import com.kotlinfoundation.koko.data.source.remote.response.drawing.DrawingBoardResponse
import com.kotlinfoundation.koko.data.source.remote.response.drawing.DrawingPointResponse
import com.kotlinfoundation.koko.data.source.remote.response.drawing.RoomSnapshotResponse
import com.kotlinfoundation.koko.data.source.remote.response.drawing.ServerMessageResponse
import com.kotlinfoundation.koko.data.source.remote.response.drawing.StrokeUpdatedResponse
import com.kotlinfoundation.koko.data.source.remote.response.drawing.asResponse
import com.kotlinfoundation.koko.domain.model.drawing.DrawingBoard
import com.kotlinfoundation.koko.domain.model.drawing.DrawingPoint
import com.kotlinfoundation.koko.domain.model.drawing.DrawingStroke
import com.kotlinfoundation.koko.domain.model.drawing.Participant
import kotlinx.serialization.SerializationException
import kotlinx.serialization.decodeFromString
import kotlinx.serialization.encodeToString
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class DrawingProtocolTest {
    @Test
    fun `join message has a stable discriminator and versioned round trip`() {
        val request: ClientMessageRequest = JoinRoomRequest("secret", "guest", "Guest")
        val encoded = DrawingProtocol.json.encodeToString(request)

        assertTrue(encoded.contains("\"type\":\"join_room\""))
        assertTrue(encoded.contains("\"protocol_version\":1"))
        assertEquals(request, DrawingProtocol.json.decodeFromString<ClientMessageRequest>(encoded))
    }

    @Test
    fun `diagnostic text does not reveal the room admission token`() {
        val request = JoinRoomRequest("private-room-credential", "guest", "Guest")

        assertFalse(request.toString().contains("private-room-credential"))
    }

    @Test
    fun `a request cannot select its author identity`() {
        val original = stroke()
        val request: ClientMessageRequest = UpdateStrokeRequest(original.asRequest(), boardGeneration = 4)
        val encoded = DrawingProtocol.json.encodeToString(request)
        val decoded = DrawingProtocol.json.decodeFromString<ClientMessageRequest>(encoded) as UpdateStrokeRequest

        assertFalse(encoded.contains("author_id"))
        assertEquals("admitted-person", decoded.stroke.asDomain("admitted-person").authorId)
        assertEquals(4L, decoded.boardGeneration)
    }

    @Test
    fun `snapshots preserve domain state including generation and participants`() {
        val board = DrawingBoard().clear().update(stroke())
        val participant = Participant("artist", "Artist")
        val response: ServerMessageResponse =
            RoomSnapshotResponse(
                roomId = "room-1",
                board = board.asResponse(),
                participants = listOf(participant.asResponse()),
            )
        val encoded = DrawingProtocol.json.encodeToString(response)
        val decoded = DrawingProtocol.json.decodeFromString<ServerMessageResponse>(encoded) as RoomSnapshotResponse

        assertEquals(board, decoded.board.asDomain())
        assertEquals(listOf(participant), decoded.participants.map { it.asDomain() })
    }

    @Test
    fun `stroke and clear broadcasts preserve ordering information`() {
        val updates: List<ServerMessageResponse> =
            listOf(
                StrokeUpdatedResponse(8, stroke().asResponse(), generation = 2),
                BoardClearedResponse(9, generation = 3),
            )

        updates.forEach { update ->
            assertEquals(
                update,
                DrawingProtocol.json.decodeFromString<ServerMessageResponse>(
                    DrawingProtocol.json.encodeToString(update),
                ),
            )
        }
    }

    @Test
    fun `malformed and unknown messages cannot bypass the typed protocol`() {
        listOf(
            "not-json",
            """{"type":"unrecognized"}""",
            """{"type":"join_room","participant_id":"guest","name":"Guest"}""",
            """{"type":"join_room","token":"secret","participant_id":"guest","name":"Guest","admin":true}""",
        ).forEach { malformed ->
            assertFailsWith<SerializationException> {
                DrawingProtocol.json.decodeFromString<ClientMessageRequest>(malformed)
            }
        }
    }

    @Test
    fun `domain mapping validates untrusted snapshot data`() {
        assertFailsWith<IllegalArgumentException> { DrawingPointResponse(2f, 0f).asDomain() }
        assertFailsWith<IllegalArgumentException> {
            DrawingBoardResponse(1, listOf(stroke().asResponse(), stroke().asResponse())).asDomain()
        }
    }

    private fun stroke(): DrawingStroke =
        DrawingStroke(
            id = "stroke-1",
            authorId = "artist",
            colorArgb = 0xFF142850L,
            width = 0.005f,
            points = listOf(DrawingPoint(0.1f, 0.2f), DrawingPoint(0.3f, 0.4f)),
        )
}
