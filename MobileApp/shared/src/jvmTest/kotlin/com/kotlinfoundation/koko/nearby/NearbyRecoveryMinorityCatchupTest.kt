package com.kotlinfoundation.koko.nearby

import com.kotlinfoundation.koko.data.repository.NearbyDiagnosticEvent
import com.kotlinfoundation.koko.data.source.local.entity.CanvasRecoveryCheckpointEntity
import com.kotlinfoundation.koko.data.source.nearby.RecoveryAccepted
import com.kotlinfoundation.koko.data.source.nearby.RecoveryPart
import com.kotlinfoundation.koko.data.source.nearby.RecoveryPropose
import com.kotlinfoundation.koko.domain.model.nearby.NearbyCrashRecoveryStage
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.async
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

/** A majority may advance while a healthy slower voter still owes its previous exact acceptance. */
@OptIn(ExperimentalCoroutinesApi::class)
class NearbyRecoveryMinorityCatchupTest {
    @Test
    fun `a late minority acknowledgement releases the next proposal after the majority round has ended`() =
        runTest {
            val room = CrashRecoveryTestRoom(this)
            try {
                val held = prepareTwoEdits(room)
                assertWaitingForExactAcknowledgement(room, held)

                room.network.packetDelivery = null
                room.network.send(held.packet.from, held.packet.to, held.acknowledgement)
                room.settle()

                assertCaughtUp(room, held)
            } finally {
                room.close()
            }
        }

    @Test
    fun `host and slower voter can confirm the next edit after the other voter crashes and one earlier receipt was lost`() =
        runTest {
            val room = CrashRecoveryTestRoom(this)
            try {
                val held = prepareTwoEdits(room)
                val fast = room.guests.first()
                val survivor = room.guests.last()
                room.network.partition(room.host.endpoint, fast.endpoint)
                room.network.partition(survivor.endpoint, fast.endpoint)
                room.network.packetDelivery = null

                val edit = async { room.host.repository.submitCanvasConfirmed(note("remaining-majority", room.host.id)) }
                room.settle(8_000)

                assertTrue(edit.isCompleted, "The remaining majority stalled after one receipt was lost. ${room.errors()}")
                assertTrue(edit.await().isSuccess, room.errors())
                val accepted =
                    room.stores
                        .getValue(survivor.id)
                        .votes.rows.value
                        .getValue(held.acknowledgement.groupId)
                assertTrue(accepted.committedSequence > held.second.committedSequence)
                val current = room.host.repository.canvasState.value.document
                assertEquals(listOf("first-majority-edit", "second-majority-edit", "remaining-majority"), current.elements.map { it.id })
                assertEquals(current, survivor.repository.canvasState.value.document)
                assertEquals(
                    1,
                    room.network.packets.count { packet ->
                        packet.from == room.host.endpoint && packet.to == survivor.endpoint &&
                            (packet.message as? RecoveryPart)?.requestId == held.acknowledgement.requestId
                    },
                )
            } finally {
                room.close()
            }
        }

    @Test
    fun `wrong request ballot sequence or value cannot release a minority delivery queue`() =
        runTest {
            val room = CrashRecoveryTestRoom(this)
            try {
                val held = prepareTwoEdits(room)
                val acknowledgement = held.acknowledgement
                val otherHash = if (acknowledgement.valueSha256.startsWith('0')) "1".repeat(64) else "0".repeat(64)
                val unrelated =
                    listOf(
                        acknowledgement.copy(requestId = "another-checkpoint-request"),
                        acknowledgement.copy(round = acknowledgement.round + 1),
                        acknowledgement.copy(sequence = acknowledgement.sequence + 1),
                        acknowledgement.copy(valueSha256 = otherHash),
                    )
                unrelated.forEach { packet ->
                    room.network.send(held.packet.from, held.packet.to, packet)
                    room.settle()
                    assertWaitingForExactAcknowledgement(room, held)
                }

                room.network.packetDelivery = null
                room.network.send(held.packet.from, held.packet.to, acknowledgement)
                room.settle()
                assertCaughtUp(room, held)
            } finally {
                room.close()
            }
        }

    private suspend fun prepareTwoEdits(room: CrashRecoveryTestRoom): HeldMinorityAcceptance {
        room.open()
        val minority = room.guests.last()
        var held: GroupNearbyFixture.Packet? = null
        room.network.packetDelivery = { packet ->
            val firstAcceptance =
                held == null && packet.from == minority.endpoint &&
                    packet.to == room.host.endpoint && packet.message is RecoveryAccepted
            if (firstAcceptance) held = packet
            !firstAcceptance
        }
        assertTrue(
            room.host.repository
                .submitCanvasConfirmed(note("first-majority-edit", room.host.id))
                .isSuccess,
            room.errors(),
        )
        room.settle()
        val packet = assertNotNull(held)
        val acknowledgement = packet.message as RecoveryAccepted
        val group = acknowledgement.groupId
        val first =
            room.stores
                .getValue(minority.id)
                .votes.rows.value
                .getValue(group)
        assertEquals(acknowledgement.sequence, first.acceptedSequence)
        assertEquals(acknowledgement.valueSha256, first.acceptedValueSha256)

        assertTrue(
            room.host.repository
                .submitCanvasConfirmed(note("second-majority-edit", room.host.id))
                .isSuccess,
            room.errors(),
        )
        room.settle()
        val second =
            room.stores
                .getValue(room.host.id)
                .votes.rows.value
                .getValue(group)
        assertEquals(first.acceptedSequence + 1, second.acceptedSequence)
        assertEquals(second.acceptedSequence, second.committedSequence)
        return HeldMinorityAcceptance(packet, acknowledgement, first, second)
    }

    private fun assertWaitingForExactAcknowledgement(
        room: CrashRecoveryTestRoom,
        held: HeldMinorityAcceptance,
    ) {
        val minority = room.guests.last()
        val current =
            room.stores
                .getValue(minority.id)
                .votes.rows.value
                .getValue(held.acknowledgement.groupId)
        assertEquals(held.first.acceptedSequence, current.acceptedSequence)
        assertEquals(held.first.acceptedValueSha256, current.acceptedValueSha256)
        assertFalse(
            room.network.packets.any { packet ->
                packet.from == room.host.endpoint && packet.to == minority.endpoint &&
                    (packet.message as? RecoveryPropose)?.sequence == held.second.acceptedSequence
            },
        )
        assertConnectedAndActive(room)
    }

    private fun assertCaughtUp(
        room: CrashRecoveryTestRoom,
        held: HeldMinorityAcceptance,
    ) {
        val minority = room.guests.last()
        val current =
            room.stores
                .getValue(minority.id)
                .votes.rows.value
                .getValue(held.acknowledgement.groupId)
        assertEquals(held.second.acceptedSequence, current.acceptedSequence)
        assertEquals(held.second.acceptedValueSha256, current.acceptedValueSha256)
        assertEquals(held.second.acceptedValueJson, current.acceptedValueJson)
        assertEquals(held.second.committedSequence, current.committedSequence)
        assertEquals(held.second.committedValueSha256, current.committedValueSha256)
        assertEquals(held.second.committedValueJson, current.committedValueJson)
        val canonical = room.host.repository.canvasState.value.document
        room.guests.forEach { assertEquals(canonical, it.repository.canvasState.value.document) }
        assertConnectedAndActive(room)
    }

    private fun assertConnectedAndActive(room: CrashRecoveryTestRoom) {
        room.nodes.forEach { node ->
            assertEquals(NearbyCrashRecoveryStage.ACTIVE, node.repository.recoveryState.value.stage, room.errors())
            assertTrue(node.repository.canvasState.value.ready, room.errors())
            assertEquals(2, node.repository.peopleState.value.people.size, room.errors())
            assertEquals(0L, node.repository.diagnosticState.value.counters[NearbyDiagnosticEvent.NATIVE_DISCONNECTED] ?: 0L)
        }
    }
}

private class HeldMinorityAcceptance(
    val packet: GroupNearbyFixture.Packet,
    val acknowledgement: RecoveryAccepted,
    val first: CanvasRecoveryCheckpointEntity,
    val second: CanvasRecoveryCheckpointEntity,
)
