package com.kotlinfoundation.koko.nearby

import com.kotlinfoundation.koko.data.source.nearby.ActivityPhaseResponse
import com.kotlinfoundation.koko.domain.model.canvas.CanvasBounds
import com.kotlinfoundation.koko.domain.model.canvas.CanvasCommand
import com.kotlinfoundation.koko.domain.model.canvas.CanvasContent
import com.kotlinfoundation.koko.domain.model.canvas.CanvasElement
import com.kotlinfoundation.koko.domain.model.drawing.RoomConnectionStatus
import com.kotlinfoundation.koko.domain.model.nearby.NearbyActivityPhase
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

/** Uneven terminal delivery across four actual repositories; this is not a physical-radio measurement. */
@OptIn(ExperimentalCoroutinesApi::class)
class NearbyFourDeviceStartupTest {
    @Test
    fun `two slow phase receipts do not consume the other guests opening deadline`() =
        runTest {
            val network = GroupNearbyFixture(StandardTestDispatcher(testScheduler))
            val host = network.node("mac")
            val guests = listOf("ipad", "iphone", "android").map { network.node(it) }
            try {
                (listOf(host) + guests).forEach { it.discover() }
                runCurrent()
                guests.forEach { guest ->
                    host.repository.invite(guest.endpoint).getOrThrow()
                    runCurrent()
                    guest.repository.acceptInvitation(assertNotNull(guest.repository.peopleState.value.invitation).id).getOrThrow()
                    runCurrent()
                }
                network.afterDelivery = { packet ->
                    if (packet.from == host.endpoint && packet.message is ActivityPhaseResponse && packet.to != "android") {
                        delay(12_000)
                    }
                }

                val activity = assertNotNull(host.repository.peopleState.value.activity)
                val opening = async { host.repository.openHostedCanvas(activity.id, guests.map { it.id }.toSet()) }
                runCurrent()

                assertEquals(
                    guests.map { it.endpoint }.toSet(),
                    network.packets
                        .filter { it.from == host.endpoint && it.message is ActivityPhaseResponse }
                        .map { it.to }
                        .toSet(),
                    "Every guest receives phase control without waiting behind a different peer's terminal receipt.",
                )
                advanceTimeBy(12_100)
                runCurrent()
                opening.await().getOrThrow()

                (listOf(host) + guests).forEach { node ->
                    assertEquals(RoomConnectionStatus.CONNECTED, node.repository.state.value.status)
                    assertEquals(
                        NearbyActivityPhase.CANVAS,
                        node.repository.peopleState.value.activity
                            ?.phase,
                    )
                    assertTrue(node.repository.canvasState.value.ready)
                    assertEquals(host.repository.canvasState.value.document, node.repository.canvasState.value.document)
                    assertEquals(4, node.repository.state.value.participants.size)
                }
            } finally {
                network.close()
            }
        }

    @Test
    fun `four admitted devices form recovery and accept Android edits after uneven startup receipts`() =
        runTest {
            val room = CrashRecoveryTestRoom(this, count = 4)
            try {
                room.nodes.forEach { it.discover() }
                runCurrent()
                room.guests.forEach { guest ->
                    room.host.repository
                        .invite(guest.endpoint)
                        .getOrThrow()
                    runCurrent()
                    guest.repository.acceptInvitation(assertNotNull(guest.repository.peopleState.value.invitation).id).getOrThrow()
                    runCurrent()
                }
                room.network.afterDelivery = { packet ->
                    if (packet.from == room.host.endpoint && packet.message is ActivityPhaseResponse) {
                        delay(if (packet.to == room.guests.last().endpoint) 250 else 1_000)
                    }
                }
                val activity = assertNotNull(room.host.repository.peopleState.value.activity)
                val opening =
                    async {
                        room.host.repository.openHostedCanvas(activity.id, room.guests.map { it.id }.toSet())
                    }
                room.settle(1_100)
                opening.await().getOrThrow()
                room.settle(100)

                assertTrue(room.nodes.all { it.repository.canvasState.value.ready }, room.errors())
                assertTrue(room.nodes.all { it.repository.state.value.participants.size == 4 }, room.errors())
                val android = room.guests.last()
                val element =
                    CanvasElement(
                        "android-first-note",
                        android.id,
                        CanvasBounds(0.0, 0.0, 200.0, 100.0),
                        CanvasContent.Note("Present on every device"),
                    )
                val edit = async { android.repository.submitCanvasConfirmed(CanvasCommand.Add(element)) }
                room.settle(100)
                edit.await().getOrThrow()
                room.settle(100)

                room.nodes.forEach { node ->
                    assertEquals(room.host.repository.canvasState.value.document, node.repository.canvasState.value.document)
                    assertEquals(
                        element.id,
                        node.repository.canvasState.value.document.elements
                            .single()
                            .id,
                    )
                    assertTrue(node.repository.canvasState.value.ready, room.errors())
                }
            } finally {
                room.close()
            }
        }
}
