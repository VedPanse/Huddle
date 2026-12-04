package com.kotlinfoundation.koko.nearby

import com.kotlinfoundation.koko.data.source.nearby.RecoveryAccepted
import com.kotlinfoundation.koko.domain.model.canvas.CanvasBounds
import com.kotlinfoundation.koko.domain.model.canvas.CanvasCommand
import com.kotlinfoundation.koko.domain.model.canvas.CanvasContent
import com.kotlinfoundation.koko.domain.model.canvas.CanvasElement
import com.kotlinfoundation.koko.domain.model.canvas.CanvasPoint
import com.kotlinfoundation.koko.domain.model.nearby.NearbyCrashRecoveryStage
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.async
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

@OptIn(ExperimentalCoroutinesApi::class)
class NearbySurvivorDrawingTest {
    @Test
    fun `host can leave and both remaining artists can keep drawing`() =
        runTest {
            checkSurvivors(hostExits = true, voluntary = true)
        }

    @Test
    fun `three of four artists keep the same accepted work after the host leaves`() =
        runTest {
            checkSurvivors(hostExits = true, voluntary = true, count = 4)
        }

    @Test
    fun `a guest can leave and both remaining artists can keep drawing`() =
        runTest {
            checkSurvivors(hostExits = false, voluntary = true)
        }

    @Test
    fun `after a host process exits both remaining artists can keep drawing`() =
        runTest {
            checkSurvivors(hostExits = true, voluntary = false)
        }

    @Test
    fun `after a guest process exits the original majority can keep drawing`() =
        runTest {
            checkSurvivors(hostExits = false, voluntary = false)
        }

    @Test
    fun `a lone guest of two knows the original quorum is missing`() =
        runTest {
            val room = CrashRecoveryTestRoom(this, count = 2)
            try {
                room.open()
                room.host.repository.close()
                room.settle(20_000)
                val guest = room.guests.single()
                val recovery = guest.repository.recoveryState.value
                assertEquals(NearbyCrashRecoveryStage.WAITING_FOR_QUORUM, recovery.stage, room.errors())
                assertEquals(1, recovery.availableVoters)
                assertEquals(2, recovery.requiredVoters)
                assertTrue(guest.repository.submitCanvas(note("without-majority", guest.id)).isFailure)
            } finally {
                room.close()
            }
        }

    @Test
    fun `a guest leaving during a stroke can disconnect while old quorum confirmation drains`() =
        runTest {
            val room = CrashRecoveryTestRoom(this)
            try {
                room.open()
                val guest = room.guests.first()
                val leaving = room.guests.last()
                val originalGroup = assertNotNull(room.host.repository.recoveryState.value.groupId)
                val heldVotes = mutableListOf<GroupNearbyFixture.Packet>()
                room.network.packetDelivery = { packet ->
                    if (packet.message is RecoveryAccepted && packet.to == room.host.endpoint) {
                        heldVotes += packet
                        false
                    } else {
                        true
                    }
                }
                val edit = async { guest.addStroke("already-drawing") }
                runCurrent()
                assertTrue(heldVotes.any { it.from == guest.endpoint })
                val exit = async { leaving.repository.leave().getOrThrow() }
                runCurrent()
                room.network.partition(room.host.endpoint, leaving.endpoint)
                runCurrent()
                room.network.packetDelivery = null
                heldVotes.filter { it.from == guest.endpoint }.forEach { room.network.send(it.from, it.to, it.message) }
                edit.await()
                exit.await()
                room.settle(1_000)

                assertNotEquals(originalGroup, room.host.repository.recoveryState.value.groupId, room.errors())
                guest.addStroke("after-departure")
                room.host.addStroke("still-hosting")
                room.settle()
                val expected = listOf("already-drawing", "after-departure", "still-hosting")
                for (peer in listOf(room.host, guest)) {
                    assertEquals(
                        expected,
                        peer.repository.canvasState.value.document.elements
                            .map { it.id },
                        room.errors(),
                    )
                }
            } finally {
                room.close()
            }
        }

    private suspend fun TestScope.checkSurvivors(
        hostExits: Boolean,
        voluntary: Boolean,
        count: Int = 3,
    ) {
        val room = CrashRecoveryTestRoom(this, count = count)
        try {
            room.open()
            val originalGroup = assertNotNull(room.host.repository.recoveryState.value.groupId)
            val exiting = if (hostExits) room.host else room.guests.last()
            val survivors = room.nodes.filterNot { it === exiting }
            exiting.addStroke("before-exit")
            room.settle()
            if (voluntary) {
                exiting.repository.leave().getOrThrow()
            } else {
                exiting.repository.close()
            }
            room.settle(9_000)
            assertEquals(1, survivors.count { it.repository.state.value.isHost }, room.errors())
            for (peer in survivors) {
                assertTrue(peer.repository.canvasState.value.ready, room.errors())
                if (!voluntary || hostExits) {
                    assertEquals(originalGroup, peer.repository.recoveryState.value.groupId, room.errors())
                    assertEquals(count / 2 + 1, peer.repository.recoveryState.value.requiredVoters, room.errors())
                }
                peer.addStroke("survivor-${peer.endpoint}")
            }
            room.settle(10_000)
            val expected = listOf("before-exit") + survivors.map { "survivor-${it.endpoint}" }
            for (peer in survivors) {
                assertEquals(
                    expected,
                    peer.repository.canvasState.value.document.elements
                        .map { it.id },
                    room.errors(),
                )
                assertTrue(peer.repository.canvasState.value.ready, room.errors())
            }
            if (voluntary) {
                assertNull(exiting.repository.peopleState.value.activity)
                assertTrue(
                    exiting.repository.canvasState.value.document.elements
                        .none { it.id.startsWith("survivor-") },
                )
                assertTrue(exiting.repository.submitCanvas(note("after-leave", exiting.id)).isFailure)
            }
        } finally {
            room.close()
        }
    }

    private suspend fun GroupNearbyFixture.Node.addStroke(strokeId: String) {
        val ink = CanvasContent.Ink(listOf(CanvasPoint(0.1, 0.2), CanvasPoint(0.7, 0.8)), 0xFFA6EFC2, 3.0)
        val element = CanvasElement(strokeId, id, CanvasBounds(0.0, 0.0, 32.0, 32.0), ink)
        repository.submitCanvasConfirmed(CanvasCommand.Add(element)).getOrThrow()
    }
}
