package com.kotlinfoundation.koko.nearby

import com.kotlinfoundation.koko.data.source.nearby.CanvasWireMessage
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.async
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

@OptIn(ExperimentalCoroutinesApi::class)
class NearbyCrashRecoveryPublicationTest {
    @Test
    fun `reused public endpoint stays dormant through takeover until fresh explicit admission`() =
        runTest {
            val room = CrashRecoveryTestRoom(this)
            try {
                room.open()
                room.host.repository.close()
                runCurrent()
                val restarted = room.network.node(room.host.endpoint, room.host.profile)
                restarted.discover()
                runCurrent()
                val firstPacket = room.network.packets.size
                room.settle(8_100)
                val successor = room.guests.first()
                assertTrue(successor.repository.state.value.isHost, room.errors())
                assertTrue(successor.repository.canvasState.value.ready, room.errors())
                assertEquals(2, successor.repository.recoveryState.value.requiredVoters)
                assertFalse(
                    successor.repository.state.value.participants
                        .any { it.id == restarted.id },
                )
                assertFalse(restarted.repository.canvasState.value.ready)
                room.network.assertNoCanvasSent(restarted.endpoint, firstPacket)
                val edit = async { successor.repository.submitCanvasConfirmed(note("proof-bound-only", successor.id)) }
                runCurrent()
                edit.await().getOrThrow()
                room.settle()
                assertTrue(
                    successor.repository.canvasState.value.document.elements
                        .any { it.id == "proof-bound-only" },
                )
                room.network.assertNoCanvasSent(restarted.endpoint, firstPacket)
                successor.repository.invite(restarted.endpoint).getOrThrow()
                runCurrent()
                restarted.repository.acceptInvitation(assertNotNull(restarted.repository.peopleState.value.invitation).id).getOrThrow()
                room.settle(200)
                assertTrue(restarted.repository.canvasState.value.ready, restarted.repository.peopleState.value.error)
                assertEquals(successor.repository.canvasState.value.document, restarted.repository.canvasState.value.document)
            } finally {
                room.close()
            }
        }

    private fun GroupNearbyFixture.assertNoCanvasSent(
        endpoint: String,
        since: Int,
    ) {
        assertFalse(packets.drop(since).any { it.to == endpoint && it.message is CanvasWireMessage })
    }
}
