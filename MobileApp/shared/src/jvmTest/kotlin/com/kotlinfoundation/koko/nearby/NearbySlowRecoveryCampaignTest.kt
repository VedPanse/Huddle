package com.kotlinfoundation.koko.nearby

import com.kotlinfoundation.koko.data.repository.NearbyRecoveryCampaignProgress
import com.kotlinfoundation.koko.data.source.nearby.RecoveryPrepare
import com.kotlinfoundation.koko.data.source.nearby.RecoveryPropose
import com.kotlinfoundation.koko.domain.model.CanvasRecoveryBallot
import kotlinx.coroutines.delay
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class NearbySlowRecoveryCampaignTest {
    @Test
    fun `a surviving voter lets the promised successor finish a slow adoption`() =
        runTest {
            val room = CrashRecoveryTestRoom(this)
            try {
                room.open()
                val successor = room.guests.first()
                val voter = room.guests.last()
                var delayed = false
                room.network.afterDelivery = { packet ->
                    val proposal = packet.message as? RecoveryPropose
                    val matchingVoters = packet.from == successor.endpoint && packet.to == voter.endpoint
                    if (matchingVoters && proposal?.adoption == true && !delayed) {
                        delayed = true
                        delay(10_000)
                    }
                }
                val before = room.network.packets.size
                room.isolateHost()
                room.settle(22_000)
                assertTrue(delayed)
                val campaigns =
                    room.network.packets
                        .drop(before)
                        .filter { it.message is RecoveryPrepare }
                        .map { it.from }
                        .toSet()
                assertEquals(setOf(successor.endpoint), campaigns)
                assertTrue(successor.repository.state.value.isHost, room.errors())
                assertTrue(voter.repository.canvasState.value.ready, room.errors())
                assertEquals(successor.repository.canvasState.value.document, voter.repository.canvasState.value.document)
                assertFalse(room.host.repository.canvasState.value.ready)
            } finally {
                room.close()
            }
        }

    @Test
    fun `only the promised term's progress defers an election with a finite hard deadline`() {
        val progress = NearbyRecoveryCampaignProgress()
        val ballot = CanvasRecoveryBallot(2, "candidate")
        val older = CanvasRecoveryBallot(1, "candidate")
        progress.promised(ballot, 0)
        progress.progress(older, 10_000)
        progress.promised(ballot, 11_000)
        assertFalse(progress.pending(ballot, 12_001))
        progress.progress(ballot, 15_000)
        assertTrue(progress.pending(ballot, 24_000))
        progress.progress(ballot, 119_000)
        assertFalse(progress.pending(ballot, 120_000))
    }
}
