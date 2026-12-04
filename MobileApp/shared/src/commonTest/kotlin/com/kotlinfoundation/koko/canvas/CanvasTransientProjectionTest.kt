package com.kotlinfoundation.koko.canvas

import com.kotlinfoundation.koko.data.source.nearby.CanvasLiveState
import com.kotlinfoundation.koko.data.source.nearby.CanvasRemotePresence
import com.kotlinfoundation.koko.domain.model.canvas.CanvasBounds
import com.kotlinfoundation.koko.domain.model.canvas.CanvasContent
import com.kotlinfoundation.koko.domain.model.canvas.CanvasDocument
import com.kotlinfoundation.koko.domain.model.canvas.CanvasElement
import com.kotlinfoundation.koko.domain.model.canvas.CanvasPoint
import com.kotlinfoundation.koko.domain.model.drawing.DrawingRoomState
import com.kotlinfoundation.koko.domain.model.drawing.Participant
import com.kotlinfoundation.koko.domain.model.nearby.HuddleTextMessage
import com.kotlinfoundation.koko.domain.model.nearby.NearbyPeopleState
import com.kotlinfoundation.koko.presentation.canvas.CanvasLiveProjection
import com.kotlinfoundation.koko.presentation.components.canvas.reconcileCanvasShared
import com.kotlinfoundation.koko.presentation.screens.canvasworkspace.CanvasPresenceUiState
import com.kotlinfoundation.koko.presentation.screens.canvasworkspace.CanvasWorkspaceSharedState
import com.kotlinfoundation.koko.presentation.screens.canvasworkspace.CanvasWorkspaceUiState
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertSame

class CanvasTransientProjectionTest {
    @Test
    fun `live messages update an already open canvas without a document change`() {
        val projection = CanvasLiveProjection()
        val live = CanvasLiveState(document = CanvasDocument("board"))
        val room = DrawingRoomState()
        val people = NearbyPeopleState()
        projection.project(live, room, people)
        val message = HuddleTextMessage("artist/1", "artist", "Artist", "Hello")
        val updated = projection.project(live.copy(messages = listOf(message)), room, people)
        assertEquals(listOf(message), updated.messages)
        assertEquals(emptyList(), projection.project(live, room, people).messages)
    }

    @Test
    fun `cursor changes reuse canonical people and game projection references`() {
        val projection = CanvasLiveProjection()
        val live = CanvasLiveState(document = CanvasDocument("board"))
        val room = DrawingRoomState(participants = listOf(Participant("artist", "Artist")))
        val people = NearbyPeopleState()
        val first = projection.project(live, room, people)
        val moved =
            live.copy(
                presence = listOf(CanvasRemotePresence("artist", CanvasPoint(5.0, 6.0), CanvasBounds(0.0, 0.0, 100.0, 100.0), 10)),
            )
        val next = projection.project(moved, room, people)
        assertSame(first.document, next.document)
        assertSame(first.people, next.people)
        assertSame(first.games, next.games)
        assertEquals(CanvasPoint(5.0, 6.0), next.presence.single().cursor)
    }

    @Test
    fun `cursor reconciliation preserves the optimistic map instead of rebuilding the canonical index`() {
        val pending =
            CanvasElement(
                "ink",
                "artist",
                CanvasBounds(0.0, 0.0, 1.0, 1.0),
                CanvasContent.Ink(listOf(CanvasPoint(0.0, 0.0)), 0xFFFFFFFF, 3.0),
            )
        val shared = CanvasWorkspaceSharedState(document = CanvasDocument("board"))
        val state = CanvasWorkspaceUiState(shared = shared, optimistic = mapOf(pending.id to pending))
        val moved = shared.copy(presence = listOf(CanvasPresenceUiState("artist", CanvasPoint(20.0, 30.0))))
        val next = reconcileCanvasShared(state, state, moved)
        assertSame(state.optimistic, next.optimistic)
        assertSame(state.selection, next.selection)
        assertSame(state.viewport, next.viewport)
    }
}
