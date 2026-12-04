package com.kotlinfoundation.koko.nearby

import com.kotlinfoundation.koko.data.source.nearby.NearbyProtocol
import com.kotlinfoundation.koko.data.source.nearby.NearbyTransportEvent
import com.kotlinfoundation.koko.domain.model.canvas.CanvasBounds
import com.kotlinfoundation.koko.domain.model.canvas.CanvasCommand
import com.kotlinfoundation.koko.domain.model.canvas.CanvasContent
import com.kotlinfoundation.koko.domain.model.canvas.CanvasElement
import com.kotlinfoundation.koko.domain.model.nearby.NearbyCrashRecoveryStage
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.async
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

/** Missing scan callbacks must heal before the fixed, privately proven recovery roster becomes ready. */
@OptIn(ExperimentalCoroutinesApi::class)
class NearbyFourDeviceDiscoveryTest {
    @Test
    fun `late native discovery heals a missed pair without periodically restarting the scanner`() =
        runTest {
            val room = CrashRecoveryTestRoom(this, count = 4)
            room.network.discoveryDelivery = { observer, advertised -> setOf(observer, advertised) != setOf("c", "d") }
            try {
                room.nodes.forEach { it.discover() }
                runCurrent()
                room.guests.forEach { guest ->
                    room.host.repository
                        .invite(guest.endpoint)
                        .getOrThrow()
                    runCurrent()
                    val invitation = assertNotNull(guest.repository.peopleState.value.invitation)
                    guest.repository.acceptInvitation(invitation.id).getOrThrow()
                    runCurrent()
                }
                val activity = assertNotNull(room.host.repository.peopleState.value.activity)
                room.host.repository
                    .openHostedCanvas(activity.id, room.guests.map { it.id }.toSet())
                    .getOrThrow()
                runCurrent()
                assertFalse(room.host.repository.canvasState.value.ready)
                assertTrue(room.network.discoveryRefreshes.isEmpty())
                val invitationCount = room.network.invites().size
                room.network.discoveryDelivery = null

                room.settle(31_000)

                assertTrue(room.network.discoveryRefreshes.isEmpty(), "Continuous discovery must retain the native scan session.")
                assertFalse(room.host.repository.canvasState.value.ready, "Missing private proofs cannot be replaced by a smaller quorum.")
                val observer = room.nodes[2]
                val discovered = room.nodes[3]
                observer.transport.emit(NearbyTransportEvent.Found(discovered.endpoint, NearbyProtocol.announcement(discovered.id)))
                room.settle(100)
                assertEquals(invitationCount, room.network.invites().size)
                room.nodes.forEach { node ->
                    assertEquals(activity.id, node.repository.canvasState.value.document.id)
                    assertEquals(3, node.repository.peopleState.value.people.size)
                    assertEquals(NearbyCrashRecoveryStage.ACTIVE, node.repository.recoveryState.value.stage, room.errors())
                    assertTrue(node.repository.canvasState.value.ready, room.errors())
                }
                room.close()
                runCurrent()
                val refreshCount = room.network.discoveryRefreshes.size
                room.settle(31_000)
                assertEquals(refreshCount, room.network.discoveryRefreshes.size)
            } finally {
                room.close()
            }
        }

    @Test
    fun `one sided scans heal the four device mesh and unblock an already opening huddle`() =
        runTest {
            val room = CrashRecoveryTestRoom(this, count = 4)
            val scans = mapOf("a" to setOf("b", "c", "d"), "b" to setOf("a"), "c" to setOf("a", "b"), "d" to setOf("a", "b", "c"))
            room.network.discoveryDelivery = { observer, advertised -> advertised in scans.getValue(observer) }
            try {
                room.nodes.forEach { it.discover() }
                runCurrent()
                assertEquals(3, room.host.repository.peopleState.value.people.size)
                assertTrue(room.guests.any { it.repository.peopleState.value.people.size < 3 })
                room.guests.forEach { guest ->
                    room.host.repository
                        .invite(guest.endpoint)
                        .getOrThrow()
                    runCurrent()
                    val invitation = assertNotNull(guest.repository.peopleState.value.invitation)
                    guest.repository.acceptInvitation(invitation.id).getOrThrow()
                    runCurrent()
                }
                val activity = assertNotNull(room.host.repository.peopleState.value.activity)
                room.host.repository
                    .openHostedCanvas(activity.id, room.guests.map { it.id }.toSet())
                    .getOrThrow()
                runCurrent()
                assertFalse(room.host.repository.canvasState.value.ready, "Incomplete private mesh cannot claim recovery readiness.")

                room.settle(10_000)

                room.nodes.forEach { node ->
                    assertEquals(3, node.repository.peopleState.value.people.size, room.errors())
                    assertEquals(NearbyCrashRecoveryStage.ACTIVE, node.repository.recoveryState.value.stage, room.errors())
                    assertTrue(node.repository.canvasState.value.ready, room.errors())
                    assertEquals(4, node.repository.state.value.participants.size)
                }
                val android = room.guests.first()
                val note =
                    CanvasElement(
                        "healed-mesh-note",
                        android.id,
                        CanvasBounds(0.0, 0.0, 200.0, 100.0),
                        CanvasContent.Note("All four are here"),
                    )
                val edit = async { android.repository.submitCanvasConfirmed(CanvasCommand.Add(note)) }
                room.settle(100)
                edit.await().getOrThrow()
                room.settle(100)
                room.nodes.forEach { node ->
                    assertEquals(room.host.repository.canvasState.value.document, node.repository.canvasState.value.document)
                    assertEquals(
                        note.id,
                        node.repository.canvasState.value.document.elements
                            .single()
                            .id,
                    )
                }
            } finally {
                room.close()
            }
        }
}
