package com.kotlinfoundation.koko.nearby

import com.kotlinfoundation.koko.data.source.nearby.RecoveryArm
import com.kotlinfoundation.koko.data.source.nearby.RecoveryCommit
import com.kotlinfoundation.koko.data.source.nearby.RecoveryParentDecision
import com.kotlinfoundation.koko.domain.model.drawing.RoomConnectionStatus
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
class NearbyCrashRecoveryParentDecisionTest {
    @Test
    fun `learnt terminal is gossiped to the added voter and prepared child recovers after original host dies before Arm`() =
        runTest {
            val room = CrashRecoveryTestRoom(this)
            try {
                room.open()
                val parent = room.host.repository.recoveryState.value.groupId
                room.network.packetDelivery = { packet -> (packet.message as? RecoveryArm)?.groupId.let { it == null || it == parent } }
                val late = room.network.node("late")
                late.discover()
                runCurrent()
                room.host.repository
                    .invite(late.endpoint)
                    .getOrThrow()
                runCurrent()
                late.repository.acceptInvitation(assertNotNull(late.repository.peopleState.value.invitation).id).getOrThrow()
                room.settle(200)
                assertTrue(
                    late.repository.canvasState.value.ready,
                    late.repository.recoveryState.value
                        .toString(),
                )
                val initialEdit = async { late.repository.submitCanvasConfirmed(note("prepared-child-edit", late.id)) }
                runCurrent()
                initialEdit.await().getOrThrow()
                assertTrue(
                    room.stores
                        .getValue(room.guests.first().id)
                        .votes.rows.value
                        .getValue(assertNotNull(parent))
                        .status == "TERMINAL",
                )
                room.host.repository.close()
                runCurrent()
                room.settle(8_100)
                val successor = room.guests.first()
                assertTrue(successor.repository.state.value.isHost, room.errors())
                assertTrue(successor.repository.canvasState.value.ready, room.errors())
                assertTrue(
                    late.repository.canvasState.value.ready,
                    late.repository.recoveryState.value
                        .toString(),
                )
                assertEquals(successor.repository.canvasState.value.document, late.repository.canvasState.value.document)
                assertEquals(
                    successor.repository.canvasState.value.document,
                    room.guests
                        .last()
                        .repository.canvasState.value.document,
                )
            } finally {
                room.close()
            }
        }

    @Test
    fun `surviving old majority repairs accepted terminal after all original decision and child Arm deliveries are lost`() =
        runTest {
            val room = CrashRecoveryTestRoom(this)
            try {
                room.open()
                val parent = assertNotNull(room.host.repository.recoveryState.value.groupId)
                room.dropOriginalTransitionCertificates(parent)
                val late = room.network.node("late")
                late.discover()
                runCurrent()
                room.host.repository
                    .invite(late.endpoint)
                    .getOrThrow()
                runCurrent()
                late.repository.acceptInvitation(assertNotNull(late.repository.peopleState.value.invitation).id).getOrThrow()
                room.settle(200)
                room.guests.forEach { guest ->
                    val unlearnt =
                        room.stores
                            .getValue(guest.id)
                            .votes.rows.value
                            .getValue(parent)
                    assertTrue(unlearnt.acceptedSequence > unlearnt.committedSequence)
                    assertEquals("ACTIVE", unlearnt.status)
                }
                assertFalse(late.repository.canvasState.value.ready)
                room.host.repository.close()
                runCurrent()
                room.settle(15_100)
                val successor = room.guests.first()
                assertTrue(successor.repository.state.value.isHost, room.errors())
                assertTrue(successor.repository.canvasState.value.ready, room.errors())
                assertTrue(
                    late.repository.canvasState.value.ready,
                    late.repository.recoveryState.value
                        .toString(),
                )
                assertEquals(successor.repository.canvasState.value.document, late.repository.canvasState.value.document)
                assertEquals(
                    successor.repository.canvasState.value.document,
                    room.guests
                        .last()
                        .repository.canvasState.value.document,
                )
                val edit = async { late.repository.submitCanvasConfirmed(note("surviving-old-majority", late.id)) }
                runCurrent()
                edit.await().getOrThrow()
                room.settle()
                assertTrue(
                    successor.repository.canvasState.value.document.elements
                        .any { it.id == "surviving-old-majority" },
                )
            } finally {
                room.close()
            }
        }

    @Test
    fun `unknown two-voter parent decision cannot be invented by a prepared two-of-three child`() =
        runTest {
            val room = CrashRecoveryTestRoom(this, count = 2)
            try {
                room.open()
                val parent = assertNotNull(room.host.repository.recoveryState.value.groupId)
                room.network.packetDelivery = { packet ->
                    val oldDecision = (packet.message as? RecoveryCommit)?.groupId == parent
                    val childArm = (packet.message as? RecoveryArm)?.groupId?.let { it != parent } == true
                    !oldDecision && !childArm
                }
                val late = room.network.node("late")
                late.discover()
                runCurrent()
                room.host.repository
                    .invite(late.endpoint)
                    .getOrThrow()
                runCurrent()
                late.repository.acceptInvitation(assertNotNull(late.repository.peopleState.value.invitation).id).getOrThrow()
                room.settle(200)
                room.host.repository.close()
                runCurrent()
                room.settle(25_000)
                assertFalse(
                    room.guests
                        .single()
                        .repository.state.value.isHost,
                )
                assertFalse(late.repository.state.value.isHost)
                assertFalse(
                    room.guests
                        .single()
                        .repository.canvasState.value.ready,
                )
                assertFalse(late.repository.canvasState.value.ready)
                assertTrue(late.repository.state.value.status != RoomConnectionStatus.IDLE)
            } finally {
                room.close()
            }
        }

    private fun CrashRecoveryTestRoom.dropOriginalTransitionCertificates(parent: String) {
        network.packetDelivery = { packet ->
            val originalDecision =
                packet.from == host.endpoint &&
                    when (val message = packet.message) {
                        is RecoveryCommit -> message.groupId == parent
                        is RecoveryParentDecision -> true
                        else -> false
                    }
            val childArm = (packet.message as? RecoveryArm)?.groupId?.let { it != parent } == true
            !originalDecision && !childArm
        }
    }
}
