package com.kotlinfoundation.koko.canvas

import com.kotlinfoundation.koko.data.source.nearby.CanvasLiveState
import com.kotlinfoundation.koko.domain.model.canvas.CanvasDocument
import com.kotlinfoundation.koko.domain.model.drawing.DrawingRoomState
import com.kotlinfoundation.koko.domain.model.drawing.RoomConnectionStatus
import com.kotlinfoundation.koko.domain.model.nearby.NearbyActivityPhase
import com.kotlinfoundation.koko.domain.model.nearby.NearbyActivityState
import com.kotlinfoundation.koko.domain.model.nearby.NearbyPeopleState
import com.kotlinfoundation.koko.presentation.canvas.asWorkspace
import com.kotlinfoundation.koko.presentation.screens.canvasworkspace.CanvasWorkspaceSharedState
import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class CanvasOpeningMappingTest {
    private val room = DrawingRoomState(status = RoomConnectionStatus.CONNECTED, participantId = "guest")
    private val nearby = NearbyPeopleState(activity = NearbyActivityState("huddle", "host", NearbyActivityPhase.CANVAS))
    private val loading = CanvasLiveState(document = CanvasDocument("huddle"), ready = false)

    @Test
    fun `an admitted canvas remains visibly opening until its ready snapshot permits editing`() {
        val opening = loading.asWorkspace(room, nearby)
        assertTrue(opening.isOpening)
        assertTrue(opening.readOnly)
        assertFalse(opening.isConnected)
        val ready = loading.copy(ready = true).asWorkspace(room, nearby)
        assertFalse(ready.isOpening)
        assertFalse(ready.readOnly)
        assertTrue(ready.isConnected)
    }

    @Test
    fun `waiting rooms disconnected sessions archives and private copies do not claim to be opening`() {
        val studio = nearby.copy(activity = NearbyActivityState("huddle", "host", NearbyActivityPhase.WAITING))
        assertFalse(loading.asWorkspace(room, studio).isOpening)
        assertFalse(loading.asWorkspace(room.copy(status = RoomConnectionStatus.DISCONNECTED), nearby).isOpening)
        assertFalse(loading.asWorkspace(room, null).isOpening)
        assertFalse(CanvasWorkspaceSharedState(readOnly = true).isOpening)
        assertFalse(CanvasWorkspaceSharedState(isConnected = true).isOpening)
    }

    @Test
    fun `recovery and genuine snapshot failures retain their existing actionable feedback`() {
        assertFalse(loading.copy(recoveryMessage = "Recovering accepted work").asWorkspace(room, nearby).isOpening)
        assertFalse(loading.copy(error = "The snapshot could not be read").asWorkspace(room, nearby).isOpening)
    }
}
