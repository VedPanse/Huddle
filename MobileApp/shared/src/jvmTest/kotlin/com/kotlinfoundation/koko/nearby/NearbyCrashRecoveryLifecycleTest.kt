package com.kotlinfoundation.koko.nearby

import com.kotlinfoundation.koko.data.source.nearby.CanvasBlobResponse
import com.kotlinfoundation.koko.data.source.nearby.CanvasSnapshotRequest
import com.kotlinfoundation.koko.data.source.nearby.NearbyCrashRecoveryMessage
import com.kotlinfoundation.koko.data.source.nearby.RecoveryAccepted
import com.kotlinfoundation.koko.domain.model.drawing.RoomConnectionStatus
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.async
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
class NearbyCrashRecoveryLifecycleTest {
    @Test
    fun `late admitted guest has no ready snapshot until both configurations are fenced and new voting group armed`() =
        runTest {
            val room = CrashRecoveryTestRoom(this, count = 2)
            try {
                room.open()
                val late = room.network.node("late")
                late.discover()
                runCurrent()
                val held = CompletableDeferred<Unit>()
                val entered = CompletableDeferred<Unit>()
                room.stores
                    .getValue(late.id)
                    .votes.beforeWrite = { row ->
                    if (row.status == "FORMING") {
                        entered.complete(Unit)
                        held.await()
                    }
                }
                room.host.repository
                    .invite(late.endpoint)
                    .getOrThrow()
                runCurrent()
                late.repository.acceptInvitation(assertNotNull(late.repository.peopleState.value.invitation).id).getOrThrow()
                runCurrent()
                assertTrue(entered.isCompleted)
                assertFalse(late.repository.canvasState.value.ready)
                assertFalse(room.host.repository.canvasState.value.ready)
                assertTrue(
                    room.host.repository.peopleState.value.people
                        .any { it.profile.id == late.id },
                )
                val activityId = assertNotNull(room.host.repository.peopleState.value.activity).id
                room.network.send(late.endpoint, room.host.endpoint, CanvasSnapshotRequest(activityId))
                runCurrent()
                assertTrue(
                    room.host.repository.peopleState.value.people
                        .any { it.profile.id == late.id },
                )
                held.complete(Unit)
                room.settle(200)
                assertTrue(
                    late.repository.canvasState.value.ready,
                    late.repository.recoveryState.value
                        .toString(),
                )
                assertTrue(room.host.repository.canvasState.value.ready, room.errors())
                assertEquals(room.host.repository.canvasState.value.document, late.repository.canvasState.value.document)
            } finally {
                room.close()
            }
        }

    @Test
    fun `connected guest withdrawal closes old quorum before host continues as a solo new group`() =
        runTest {
            val room = CrashRecoveryTestRoom(this, count = 2)
            try {
                room.open()
                val previousGroup = room.host.repository.recoveryState.value.groupId
                val departure =
                    async {
                        room.guests
                            .single()
                            .repository
                            .leave()
                    }
                runCurrent()
                room.settle(200)
                assertTrue(departure.await().isSuccess)
                assertNull(
                    room.guests
                        .single()
                        .repository.state.value.error,
                )
                assertEquals(
                    RoomConnectionStatus.IDLE,
                    room.guests
                        .single()
                        .repository.state.value.status,
                )
                assertTrue(room.host.repository.state.value.isHost)
                assertTrue(room.host.repository.canvasState.value.ready, room.errors())
                assertNotEquals(previousGroup, room.host.repository.recoveryState.value.groupId)
                val edit = async { room.host.repository.submitCanvasConfirmed(note("solo", room.host.id)) }
                runCurrent()
                assertTrue(edit.await().isSuccess)
            } finally {
                room.close()
            }
        }

    @Test
    fun `explicit host END is learnt durably even when bare activity ended packet is lost`() =
        runTest {
            val room = CrashRecoveryTestRoom(this, count = 2)
            try {
                room.open()
                room.network.packetDelivery = { it.message !is com.kotlinfoundation.koko.data.source.nearby.ActivityEndedResponse }
                val departure = async { room.host.repository.leave() }
                runCurrent()
                room.settle(200)
                assertTrue(departure.await().isSuccess)
                assertNull(
                    room.guests
                        .single()
                        .repository.state.value.error,
                )
                assertEquals(
                    RoomConnectionStatus.IDLE,
                    room.guests
                        .single()
                        .repository.state.value.status,
                )
                assertFalse(
                    room.guests
                        .single()
                        .repository.canvasState.value.ready,
                )
                assertTrue(
                    room.stores
                        .getValue(room.guests.single().id)
                        .votes.rows.value.values
                        .any { it.status == "TERMINAL" },
                )
            } finally {
                room.close()
            }
        }

    @Test
    fun `majority accepted edit is recovered when host dies before receiving any acceptance or publishing`() =
        runTest {
            val room = CrashRecoveryTestRoom(this)
            try {
                room.open()
                val source = room.host.repository.canvasState.value.document
                room.network.packetDelivery = { !(it.to == room.host.endpoint && it.message is RecoveryAccepted) }
                val ambiguous = async { room.host.repository.submitCanvasConfirmed(note("accepted-not-published", room.host.id)) }
                runCurrent()
                assertFalse(ambiguous.isCompleted)
                assertEquals(source, room.host.repository.canvasState.value.document)
                assertTrue(
                    room.guests.all { guest ->
                        room.stores.getValue(guest.id).votes.rows.value.values.any {
                            it.acceptedValueJson.contains("accepted-not-published")
                        }
                    },
                )
                room.host.repository.close()
                runCurrent()
                room.settle(7_100)
                val recovered =
                    room.guests
                        .first()
                        .repository.canvasState.value.document
                assertNotEquals(source.id, recovered.id)
                assertTrue(recovered.elements.any { it.id == "accepted-not-published" }, room.errors())
                assertEquals(
                    recovered,
                    room.guests
                        .last()
                        .repository.canvasState.value.document,
                )
                assertTrue(ambiguous.await().isFailure)
            } finally {
                room.close()
            }
        }

    @Test
    fun `partitioned old minority cannot answer a new admitted snapshot request from cached authority`() =
        runTest {
            val room = CrashRecoveryTestRoom(this)
            try {
                room.open()
                val oldActivity = room.host.repository.canvasState.value.document.id
                room.network.packetDelivery = { packet ->
                    val hostLane = packet.from == room.host.endpoint || packet.to == room.host.endpoint
                    !(hostLane && packet.message is NearbyCrashRecoveryMessage)
                }
                room.settle(7_100)
                assertTrue(
                    room.guests
                        .first()
                        .repository.state.value.isHost,
                    room.errors(),
                )
                val before = room.network.packets.size
                room.network.send(room.guests.first().endpoint, room.host.endpoint, CanvasSnapshotRequest(oldActivity))
                runCurrent()
                room.settle(12_100)
                assertFalse(
                    room.network.packets.drop(before).any { packet ->
                        packet.from == room.host.endpoint && (packet.message as? CanvasBlobResponse)?.kind == "document"
                    },
                )
                assertFalse(room.host.repository.canvasState.value.ready)
            } finally {
                room.close()
            }
        }
}
