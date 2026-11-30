package com.kotlinfoundation.koko.nearby

import com.kotlinfoundation.koko.data.source.nearby.HostHandoffCommit
import com.kotlinfoundation.koko.data.source.nearby.HostHandoffJoin
import com.kotlinfoundation.koko.data.source.nearby.HostHandoffPrepare
import com.kotlinfoundation.koko.data.source.nearby.HostHandoffPromoted
import com.kotlinfoundation.koko.domain.model.drawing.RoomConnectionStatus
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

@OptIn(ExperimentalCoroutinesApi::class)
class NearbyHandoffRecoveryTest {
    @Test
    fun `a preflight member can confirm an already committed successor after the old host disconnects`() =
        runTest {
            val room = HandoffTestRoom(this)
            try {
                room.open()
                val old = room.host.repository.canvasState.value.document
                val proposal = room.offer()
                room.prepare(proposal)
                room.network.packetDelivery = { it.message !is HostHandoffPromoted }
                room.host.repository
                    .commitHostHandoff(proposal)
                    .getOrThrow()
                room.settle()
                val promoted = room.successor.repository.canvasState.value.document
                assertNotEquals(old.id, promoted.id)
                assertEquals(old.id, room.member.repository.canvasState.value.document.id)
                room.host.repository.close()
                room.settle()
                assertEquals(promoted, room.member.repository.canvasState.value.document)
                assertEquals(RoomConnectionStatus.CONNECTED, room.member.repository.state.value.status)
                assertTrue(room.successor.repository.state.value.isHost)
            } finally {
                room.close()
            }
        }

    @Test
    fun `loss before a delivered commit never automatically promotes a candidate`() =
        runTest {
            val room = HandoffTestRoom(this)
            try {
                room.open()
                val old = room.host.repository.canvasState.value.document
                val proposal = room.offer()
                room.prepare(proposal)
                room.network.packetDelivery = { it.message !is HostHandoffCommit }
                room.host.repository
                    .commitHostHandoff(proposal)
                    .getOrThrow()
                room.settle()
                room.host.repository.close()
                room.settle()
                assertFalse(room.successor.repository.state.value.isHost)
                assertFalse(room.member.repository.state.value.isHost)
                assertEquals(old, room.successor.repository.canvasState.value.document)
                assertEquals(old, room.member.repository.canvasState.value.document)
                assertTrue(
                    room.successor.repository
                        .submitCanvas(note("uncommitted", room.successor.id))
                        .isFailure,
                )
            } finally {
                room.close()
            }
        }

    @Test
    fun `an old member proof grants no admission to a different public identity`() =
        runTest {
            val room = HandoffTestRoom(this)
            val observer = room.network.node("observer")
            try {
                room.open()
                observer.discover()
                runCurrent()
                val proposal = room.offer()
                room.successor.repository
                    .acceptHostHandoff(proposal)
                    .getOrThrow()
                runCurrent()
                val prepare =
                    room.network.packets
                        .mapNotNull { packet ->
                            (packet.message as? HostHandoffPrepare)?.takeIf { packet.to == room.member.endpoint }
                        }.single()
                assertTrue(prepare.proof.isNotEmpty())
                room.network.send(observer.endpoint, room.successor.endpoint, HostHandoffJoin(proposal, prepare.activityId, prepare.proof))
                runCurrent()
                assertEquals(RoomConnectionStatus.IDLE, observer.repository.state.value.status)
                assertTrue(
                    observer.repository.canvasState.value.document.elements
                        .isEmpty(),
                )
                assertTrue(
                    room.successor.repository.state.value.participants
                        .none { it.id == observer.id },
                )
                assertNotNull(room.host.repository.peopleState.value.hostHandoff)
            } finally {
                room.close()
            }
        }
}
