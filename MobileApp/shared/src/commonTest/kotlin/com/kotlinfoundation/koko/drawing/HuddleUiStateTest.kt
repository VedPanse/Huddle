package com.kotlinfoundation.koko.drawing

import com.kotlinfoundation.koko.domain.model.drawing.DrawingRoomState
import com.kotlinfoundation.koko.domain.model.drawing.Participant
import com.kotlinfoundation.koko.domain.model.drawing.RoomConnectionStatus
import com.kotlinfoundation.koko.presentation.screens.huddle.HuddleStage
import com.kotlinfoundation.koko.presentation.screens.huddle.HuddleUiState
import com.kotlinfoundation.koko.presentation.screens.huddle.withRoomState
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** Connection admission and drawing eligibility remain independent of the visual destination. */
class HuddleUiStateTest {
    @Test
    fun `only the connected canvas accepts drawing`() {
        val connected = DrawingRoomState(status = RoomConnectionStatus.CONNECTED)
        for (stage in HuddleStage.entries) {
            val state = HuddleUiState(stage = stage, room = connected)
            if (stage == HuddleStage.CANVAS) assertTrue(state.canDraw) else assertFalse(state.canDraw)
            assertFalse(state.copy(isWorking = true).canDraw)
            assertFalse(state.copy(room = connected.copy(status = RoomConnectionStatus.DISCONNECTED)).canDraw)
        }
    }

    @Test
    fun `a failed first join can be edited and retried without inventing an admitted room`() {
        val state =
            HuddleUiState(
                stage = HuddleStage.JOIN,
                connectionText = "huddle://192.168.1.42:45454/0123456789abcdef0123456789abcdef",
                room = DrawingRoomState(status = RoomConnectionStatus.DISCONNECTED, participantId = "sam"),
            )

        assertFalse(state.hasRoom)
        assertTrue(state.canJoin)
        assertFalse(state.copy(displayName = "  ").canJoin)
        assertFalse(state.copy(connectionText = "").canJoin)
    }

    @Test
    fun `a disconnected admitted participant keeps the room and cannot join over it`() {
        val state =
            HuddleUiState(
                connectionText = "another invite",
                room =
                    DrawingRoomState(
                        status = RoomConnectionStatus.DISCONNECTED,
                        participantId = "sam",
                        participants = listOf(Participant("sam", "Sam")),
                    ),
            )

        assertTrue(state.hasRoom)
        assertFalse(state.canJoin)
        assertFalse(state.copy(canHost = true).canCreate)
    }

    @Test
    fun `an admitted disconnected snapshot enters the room even if connected status was skipped`() {
        val admitted =
            DrawingRoomState(
                status = RoomConnectionStatus.DISCONNECTED,
                participantId = "sam",
                participants = listOf(Participant("sam", "Sam")),
            )
        val waiting = HuddleUiState(stage = HuddleStage.JOIN)

        assertEquals(HuddleStage.ROOM, waiting.withRoomState(admitted).stage)
        assertEquals(HuddleStage.ROOM, HuddleUiState().withRoomState(admitted).stage)
        assertEquals(HuddleStage.JOIN, waiting.withRoomState(admitted.copy(participants = emptyList())).stage)
        assertEquals(HuddleStage.CANVAS, waiting.copy(stage = HuddleStage.CANVAS).withRoomState(admitted).stage)
    }
}
