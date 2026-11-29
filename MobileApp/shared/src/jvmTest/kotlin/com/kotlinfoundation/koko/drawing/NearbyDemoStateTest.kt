package com.kotlinfoundation.koko.drawing

import com.kotlinfoundation.koko.domain.model.drawing.DrawingLimits
import com.kotlinfoundation.koko.domain.model.drawing.DrawingPoint
import com.kotlinfoundation.koko.presentation.components.huddle.nearbyDemoState
import com.kotlinfoundation.koko.presentation.components.huddle.withNearbyDemoEvent
import com.kotlinfoundation.koko.presentation.screens.huddle.HuddleStage
import com.kotlinfoundation.koko.presentation.screens.huddle.HuddleUiEvent
import com.kotlinfoundation.koko.presentation.screens.huddle.HuddleUiState
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** Local-only demo behavior never represents a selected person's real acceptance. */
class NearbyDemoStateTest {
    @Test
    fun `creation requires a selected person and admits only the local demo identity`() {
        val initial = nearbyDemoState()
        assertFalse(initial.canCreateHuddle)
        assertEquals(initial, initial.withNearbyDemoEvent(HuddleUiEvent.CreateHuddle))
        assertEquals(initial, initial.withNearbyDemoEvent(HuddleUiEvent.OpenCanvas))
        assertEquals(initial, initial.withNearbyDemoEvent(HuddleUiEvent.StrokeStarted(DrawingPoint(.3f, .4f))))

        val selected = initial.withNearbyDemoEvent(HuddleUiEvent.PeerSelected("demo-endpoint-0"))
        assertTrue(selected.canCreateHuddle)
        assertFalse(selected.hasRoom)
        val canvas = selected.withNearbyDemoEvent(HuddleUiEvent.CreateHuddle)
        assertEquals(HuddleStage.CANVAS, canvas.stage)
        assertTrue(canvas.canDraw)
        assertTrue(canvas.room.isHost)
        assertEquals(listOf("demo-self"), canvas.room.participants.map { it.id })
        assertEquals(setOf("demo-endpoint-0"), canvas.nearby?.outgoingInvitations)
        assertTrue(canvas.history.isEmpty())
    }

    @Test
    fun `draft point limits and clearing prevent unbounded or resurrected demo work`() {
        var state = canvas().withNearbyDemoEvent(HuddleUiEvent.StrokeStarted(DrawingPoint(.1f, .5f)))
        repeat(DrawingLimits.MAX_POINTS_PER_STROKE + 100) { index ->
            state = state.withNearbyDemoEvent(HuddleUiEvent.StrokeMoved(DrawingPoint(if (index % 2 == 0) .9f else .1f, .5f)))
        }
        assertEquals(DrawingLimits.MAX_POINTS_PER_STROKE, state.draftStroke?.points?.size)
        state = state.withNearbyDemoEvent(HuddleUiEvent.StrokeEnded)
        assertEquals(
            DrawingLimits.MAX_POINTS_PER_STROKE,
            state.room.board.strokes
                .single()
                .points.size,
        )
        state = state.withNearbyDemoEvent(HuddleUiEvent.ClearBoard).withNearbyDemoEvent(HuddleUiEvent.StrokeEnded)
        assertTrue(
            state.room.board.strokes
                .isEmpty(),
        )
        assertEquals(1L, state.room.board.generation)
        assertNull(state.draftStroke)
    }

    @Test
    fun `navigation commits work while leave resets the local canvas and selections`() {
        var state =
            canvas()
                .withNearbyDemoEvent(HuddleUiEvent.StrokeStarted(DrawingPoint(.2f, .3f)))
                .withNearbyDemoEvent(HuddleUiEvent.StrokeMoved(DrawingPoint(.6f, .7f)))
                .withNearbyDemoEvent(HuddleUiEvent.OpenTools)
        val board = state.room.board
        assertEquals(HuddleStage.TOOLS, state.stage)
        assertNull(state.draftStroke)
        assertEquals(1, board.strokes.size)
        state = state.withNearbyDemoEvent(HuddleUiEvent.Back)
        assertEquals(HuddleStage.CANVAS, state.stage)
        state = state.withNearbyDemoEvent(HuddleUiEvent.OpenRoom).withNearbyDemoEvent(HuddleUiEvent.Back)
        assertEquals(HuddleStage.CANVAS, state.stage)
        state = state.withNearbyDemoEvent(HuddleUiEvent.OpenNearby)
        assertEquals(HuddleStage.NEARBY, state.stage)
        state = state.withNearbyDemoEvent(HuddleUiEvent.CreateHuddle)
        assertEquals(HuddleStage.CANVAS, state.stage)
        assertEquals(board, state.room.board)

        state = state.withNearbyDemoEvent(HuddleUiEvent.Leave)
        assertEquals(HuddleStage.NEARBY, state.stage)
        assertFalse(state.hasRoom)
        assertFalse(state.canDraw)
        assertFalse(state.canCreateHuddle)
        assertTrue(
            state.room.board.strokes
                .isEmpty(),
        )
        assertTrue(
            state.nearby
                ?.outgoingInvitations
                .orEmpty()
                .isEmpty(),
        )
        assertTrue(state.history.isEmpty())
    }

    private fun canvas(): HuddleUiState =
        nearbyDemoState()
            .withNearbyDemoEvent(HuddleUiEvent.PeerSelected("demo-endpoint-0"))
            .withNearbyDemoEvent(HuddleUiEvent.CreateHuddle)
}
