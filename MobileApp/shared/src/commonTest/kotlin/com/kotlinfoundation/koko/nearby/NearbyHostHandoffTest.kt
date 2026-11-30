package com.kotlinfoundation.koko.nearby

import com.kotlinfoundation.koko.data.source.nearby.HostHandoffPrepare
import com.kotlinfoundation.koko.data.source.nearby.HostHandoffPromoted
import com.kotlinfoundation.koko.domain.model.drawing.RoomConnectionStatus
import com.kotlinfoundation.koko.domain.model.nearby.NearbyHostHandoffStage
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

@OptIn(ExperimentalCoroutinesApi::class)
class NearbyHostHandoffTest {
    @Test
    fun `either device can deliberately transfer an admitted three-person canvas without changing accepted objects`() =
        runTest {
            for ((host, successor) in listOf("mac" to "phone", "phone" to "mac")) {
                val room = HandoffTestRoom(this, host, successor)
                try {
                    room.open()
                    val old = room.host.repository.canvasState.value.document
                    val proposal = room.offer()
                    assertEquals(
                        NearbyHostHandoffStage.OFFERED,
                        room.successor.repository.peopleState.value.hostHandoff
                            ?.stage,
                    )
                    assertTrue(
                        room.host.repository
                            .submitCanvas(note("blocked-host", room.host.id))
                            .isFailure,
                    )
                    room.prepare(proposal)
                    room.host.repository
                        .commitHostHandoff(proposal)
                        .getOrThrow()
                    room.settle()
                    val next = room.successor.repository.canvasState.value.document
                    assertNotEquals(old.id, next.id)
                    assertEquals(old.elements, next.elements)
                    assertEquals(old.revision, next.revision)
                    assertEquals(old.generation, next.generation)
                    assertEquals(old, room.host.repository.canvasState.value.document)
                    assertEquals(RoomConnectionStatus.IDLE, room.host.repository.state.value.status)
                    assertTrue(room.successor.repository.state.value.isHost)
                    assertFalse(room.successor.repository.canvasState.value.canUndo)
                    assertEquals(next, room.member.repository.canvasState.value.document)
                    assertNull(room.member.repository.peopleState.value.hostHandoff)
                    room.member.repository
                        .submitCanvasConfirmed(note("after-handoff", room.member.id))
                        .getOrThrow()
                    runCurrent()
                    assertEquals(room.successor.repository.canvasState.value.document, room.member.repository.canvasState.value.document)
                    assertEquals(
                        room.member.id,
                        room.successor.repository.canvasState.value.document.elements
                            .last()
                            .authorId,
                    )
                } finally {
                    room.close()
                }
            }
        }

    @Test
    fun `cancelling before commit retains the old activity and retired proofs cannot reopen preparation`() =
        runTest {
            val room = HandoffTestRoom(this)
            try {
                room.open()
                val oldId = room.host.repository.canvasState.value.document.id
                val proposal = room.offer()
                room.successor.repository
                    .acceptHostHandoff(proposal)
                    .getOrThrow()
                runCurrent()
                val delayed =
                    room.network.packets
                        .mapNotNull { packet ->
                            (packet.message as? HostHandoffPrepare)?.takeIf { packet.to == room.successor.endpoint }
                        }.single()
                room.host.repository
                    .cancelHostHandoff(proposal)
                    .getOrThrow()
                runCurrent()
                room.nodes.forEach { assertNull(it.repository.peopleState.value.hostHandoff) }
                room.network.send(room.host.endpoint, room.successor.endpoint, delayed)
                runCurrent()
                assertNull(room.successor.repository.peopleState.value.hostHandoff)
                assertEquals(oldId, room.host.repository.canvasState.value.document.id)
                room.host.repository
                    .submitCanvas(note("after-cancel", room.host.id))
                    .getOrThrow()
                runCurrent()
                assertEquals(room.host.repository.canvasState.value.document, room.successor.repository.canvasState.value.document)
            } finally {
                room.close()
            }
        }

    @Test
    fun `an ambiguous commit acknowledgement keeps the old authority frozen and can be retried without promoting twice`() =
        runTest {
            val room = HandoffTestRoom(this)
            try {
                room.open()
                val oldId = room.host.repository.canvasState.value.document.id
                val proposal = room.offer()
                room.prepare(proposal)
                room.network.packetDelivery = { it.message !is HostHandoffPromoted }
                room.host.repository
                    .commitHostHandoff(proposal)
                    .getOrThrow()
                advanceTimeBy(11_000)
                runCurrent()
                val accepted = room.successor.repository.canvasState.value.document
                assertNotEquals(oldId, accepted.id)
                assertEquals(
                    NearbyHostHandoffStage.COMMITTING,
                    room.host.repository.peopleState.value.hostHandoff
                        ?.stage,
                )
                assertTrue(
                    room.host.repository
                        .submitCanvas(note("split-authority", room.host.id))
                        .isFailure,
                )
                assertTrue(
                    room.host.repository
                        .cancelHostHandoff(proposal)
                        .isFailure,
                )
                room.network.packetDelivery = null
                room.host.repository
                    .commitHostHandoff(proposal)
                    .getOrThrow()
                room.settle()
                assertEquals(RoomConnectionStatus.IDLE, room.host.repository.state.value.status)
                assertEquals(accepted, room.successor.repository.canvasState.value.document)
                assertEquals(accepted, room.member.repository.canvasState.value.document)
            } finally {
                room.close()
            }
        }

    @Test
    fun `public observers and pending invitations never qualify for host promotion`() =
        runTest {
            val room = HandoffTestRoom(this)
            val observer = room.network.node("observer")
            try {
                room.open()
                observer.discover()
                runCurrent()
                assertTrue(
                    room.host.repository
                        .requestHostHandoff(observer.id)
                        .isFailure,
                )
                assertNull(observer.repository.peopleState.value.hostHandoff)
                room.host.repository
                    .invite(observer.endpoint)
                    .getOrThrow()
                runCurrent()
                assertNotNull(observer.repository.peopleState.value.invitation)
                assertTrue(
                    room.host.repository
                        .requestHostHandoff(observer.id)
                        .isFailure,
                )
                assertNull(observer.repository.peopleState.value.hostHandoff)
            } finally {
                room.close()
            }
        }
}
