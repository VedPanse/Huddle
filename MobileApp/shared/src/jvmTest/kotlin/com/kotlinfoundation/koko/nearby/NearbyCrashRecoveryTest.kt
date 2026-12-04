package com.kotlinfoundation.koko.nearby

import com.kotlinfoundation.koko.data.source.nearby.RecoveryAccepted
import com.kotlinfoundation.koko.data.source.nearby.RecoveryBootstrap
import com.kotlinfoundation.koko.data.source.nearby.RecoveryPrepare
import com.kotlinfoundation.koko.data.source.nearby.RecoveryPropose
import com.kotlinfoundation.koko.domain.model.canvas.CanvasCommand
import com.kotlinfoundation.koko.domain.model.nearby.NearbyCrashRecoveryStage
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.async
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

@OptIn(ExperimentalCoroutinesApi::class)
class NearbyCrashRecoveryTest {
    @Test
    fun `surviving majority recovers the exact accepted canvas and old isolated host cannot write`() =
        runTest {
            val room = CrashRecoveryTestRoom(this)
            try {
                room.open()
                val submitted = async { room.host.repository.submitCanvasConfirmed(note("accepted", room.host.id)) }
                runCurrent()
                assertTrue(submitted.await().isSuccess)
                room.settle()
                val firstProposal =
                    room.network.packets
                        .mapNotNull { it.message as? RecoveryPropose }
                        .last()
                assertTrue(firstProposal.previousVoters.isEmpty())
                val old = room.host.repository.canvasState.value.document
                room.isolateHost()
                room.settle(7_100)
                val successor = room.guests.first()
                val other = room.guests.last()
                assertTrue(successor.repository.state.value.isHost, room.errors())
                val recovered = successor.repository.canvasState.value.document
                assertNotEquals(old.id, recovered.id)
                assertEquals(old.elements, recovered.elements)
                assertEquals(old.generation, recovered.generation)
                assertEquals(old.revision, recovered.revision)
                assertEquals(recovered, other.repository.canvasState.value.document)
                assertTrue(other.repository.canvasState.value.ready, room.errors())
                assertFalse(room.host.repository.canvasState.value.ready)
                assertTrue(
                    room.host.repository
                        .submitCanvas(note("isolated", room.host.id))
                        .isFailure,
                )
                val next = async { successor.repository.submitCanvasConfirmed(note("continued", successor.id)) }
                runCurrent()
                assertTrue(next.await().isSuccess)
                room.settle()
                val proposals = room.network.packets.mapNotNull { it.message as? RecoveryPropose }
                val adoption = proposals.first { it.adoption && it.activityId == recovered.id }
                val firstAppend =
                    proposals.first {
                        !it.adoption && it.groupId == adoption.groupId &&
                            it.previousSha256 == adoption.valueSha256
                    }
                assertEquals(setOf(successor.id, other.id), firstAppend.previousVoters.toSet())
                assertTrue(
                    other.repository.canvasState.value.document.elements
                        .any { it.id == "continued" },
                )
                val guestEdit = async { other.repository.submitCanvasConfirmed(note("surviving-guest-edit", other.id)) }
                runCurrent()
                assertTrue(guestEdit.await().isSuccess, room.errors())
            } finally {
                room.close()
            }
        }

    @Test
    fun `one survivor out of two remains fenced without manufacturing an election`() =
        runTest {
            val room = CrashRecoveryTestRoom(this, count = 2)
            try {
                room.open()
                val previous =
                    room.guests
                        .single()
                        .repository.canvasState.value.document
                room.host.repository.close()
                room.settle(22_000)
                val survivor = room.guests.single()
                assertFalse(survivor.repository.state.value.isHost)
                assertFalse(survivor.repository.canvasState.value.ready)
                assertEquals(previous, survivor.repository.canvasState.value.document)
                assertTrue(survivor.repository.submitCanvas(note("no-quorum", survivor.id)).isFailure)
            } finally {
                room.close()
            }
        }

    @Test
    fun `failed durable votes cannot acknowledge or publish the proposed edit`() =
        runTest {
            val room = CrashRecoveryTestRoom(this)
            try {
                room.open()
                room.guests.forEach {
                    room.stores
                        .getValue(it.id)
                        .votes.failWrites = true
                }
                val before = room.host.repository.canvasState.value.document
                val start = room.network.packets.size
                val pending = async { room.host.repository.submitCanvasConfirmed(note("not-durable", room.host.id)) }
                runCurrent()
                room.settle(12_100)
                assertTrue(pending.await().isFailure)
                assertEquals(before, room.host.repository.canvasState.value.document)
                assertFalse(
                    room.network.packets
                        .drop(start)
                        .any { it.message is RecoveryAccepted },
                )
            } finally {
                room.close()
            }
        }

    @Test
    fun `a restarted logical voter needs fresh consent then retains its old promises during two-peer reauthorization`() =
        runTest {
            val room = CrashRecoveryTestRoom(this, count = 2)
            try {
                room.open()
                val oldGuest = room.guests.single()
                val retained =
                    room.stores
                        .getValue(oldGuest.id)
                        .votes.rows.value.values
                        .single()
                oldGuest.repository.close()
                runCurrent()
                val restarted = room.network.node("restarted", oldGuest.profile)
                restarted.discover()
                runCurrent()
                assertEquals(NearbyCrashRecoveryStage.FORMING, restarted.repository.recoveryState.value.stage)
                assertFalse(restarted.repository.canvasState.value.ready)
                room.host.repository
                    .invite(restarted.endpoint)
                    .getOrThrow()
                runCurrent()
                restarted.repository.acceptInvitation(assertNotNull(restarted.repository.peopleState.value.invitation).id).getOrThrow()
                room.settle(200)
                assertTrue(room.host.repository.canvasState.value.ready, room.errors())
                assertTrue(
                    restarted.repository.canvasState.value.ready,
                    restarted.repository.recoveryState.value
                        .toString(),
                )
                val closedOld =
                    room.stores
                        .getValue(oldGuest.id)
                        .votes.rows.value
                        .getValue(retained.id)
                assertEquals("TERMINAL", closedOld.status)
                assertTrue(closedOld.promisedRound > retained.promisedRound)
                assertTrue(room.network.packets.any { (it.message as? RecoveryBootstrap)?.reauthorize == true })
                assertTrue(room.network.packets.any { it.message is RecoveryPrepare })
                assertEquals(room.host.repository.canvasState.value.document, restarted.repository.canvasState.value.document)
                assertTrue(
                    room.host.repository
                        .submitCanvasConfirmed(
                            CanvasCommand.Add(
                                (note("after-restart", room.host.id) as CanvasCommand.Add).element,
                            ),
                        ).isSuccess,
                )
            } finally {
                room.close()
            }
        }
}
