package com.kotlinfoundation.koko.nearby

import com.kotlinfoundation.koko.data.source.nearby.CanvasBlobResponse
import com.kotlinfoundation.koko.data.source.nearby.CanvasPresenceRequest
import com.kotlinfoundation.koko.data.source.nearby.CanvasPreviewRequest
import com.kotlinfoundation.koko.domain.model.canvas.CanvasBounds
import com.kotlinfoundation.koko.domain.model.canvas.CanvasContent
import com.kotlinfoundation.koko.domain.model.canvas.CanvasDocument
import com.kotlinfoundation.koko.domain.model.canvas.CanvasElement
import com.kotlinfoundation.koko.domain.model.canvas.CanvasPoint
import com.kotlinfoundation.koko.domain.model.drawing.RoomConnectionStatus
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

@OptIn(ExperimentalCoroutinesApi::class)
class NearbyCanvasTransientReadinessTest {
    @Test
    fun `waiting and held restored snapshots discard transient work without relaxing editing admission`() =
        runTest {
            val network = GroupNearbyFixture(StandardTestDispatcher(testScheduler))
            val host = network.node("host")
            val guest = network.node("guest")
            try {
                listOf(host, guest).forEach { it.discover() }
                runCurrent()
                host.repository.invite(guest.endpoint).getOrThrow()
                runCurrent()
                guest.repository.acceptInvitation(assertNotNull(guest.repository.peopleState.value.invitation).id).getOrThrow()
                runCurrent()
                assertTransientDropped(guest, network)
                val held = mutableListOf<CanvasBlobResponse>()
                network.packetDelivery = { packet ->
                    val message = packet.message
                    if (packet.to == guest.endpoint && message is CanvasBlobResponse && message.kind == "document") {
                        held += message
                        false
                    } else {
                        true
                    }
                }
                val saved = CanvasDocument("past-huddle", elements = listOf(ink(host.id)))
                val activityId = assertNotNull(host.repository.peopleState.value.activity).id
                host.repository.openHostedCanvas(activityId, setOf(guest.id), saved).getOrThrow()
                advanceTimeBy(100)
                runCurrent()
                assertEquals(RoomConnectionStatus.CONNECTED, guest.repository.state.value.status)
                assertFalse(guest.repository.canvasState.value.ready)
                assertTrue(held.isNotEmpty())
                assertTransientDropped(guest, network)
                assertTrue(guest.repository.submitCanvas(note("too-early", guest.id)).isFailure)
                assertTrue(guest.repository.requestCanvasAsset("too-early-file").isFailure)
                assertTrue(guest.repository.canvasGame("join", "too-early-game").isFailure)
                network.packetDelivery = null
                held.forEach { network.send(host.endpoint, guest.endpoint, it) }
                advanceTimeBy(20)
                runCurrent()
                assertTrue(guest.repository.canvasState.value.ready)
                guest.repository.presenceCanvas(CanvasPoint(10.0, 10.0), VIEWPORT).getOrThrow()
                guest.repository.previewCanvas(ink(guest.id)).getOrThrow()
                guest.repository.submitCanvas(note("after-opening", guest.id)).getOrThrow()
                runCurrent()
                assertTrue(network.packets.any { it.from == guest.endpoint && it.message is CanvasPresenceRequest })
                assertTrue(network.packets.any { it.from == guest.endpoint && it.message is CanvasPreviewRequest })
                assertTrue(
                    host.repository.canvasState.value.document.elements
                        .any { it.id == "after-opening" },
                )
            } finally {
                network.close()
            }
        }

    private suspend fun assertTransientDropped(
        guest: GroupNearbyFixture.Node,
        network: GroupNearbyFixture,
    ) {
        val sent = network.packets.size
        guest.repository.presenceCanvas(CanvasPoint(10.0, 10.0), VIEWPORT).getOrThrow()
        guest.repository.previewCanvas(ink(guest.id)).getOrThrow()
        guest.repository.previewCanvas(null).getOrThrow()
        assertNull(guest.repository.peopleState.value.error)
        assertFalse(
            network.packets.drop(sent).any {
                it.from == guest.endpoint && (it.message is CanvasPresenceRequest || it.message is CanvasPreviewRequest)
            },
        )
    }

    private fun ink(authorId: String) =
        CanvasElement(
            "preview-$authorId",
            authorId,
            CanvasBounds(0.0, 0.0, 100.0, 100.0),
            CanvasContent.Ink(listOf(CanvasPoint(0.0, 0.0), CanvasPoint(1.0, 1.0)), 0xFFA9F4C5, 2.0),
        )
}

private val VIEWPORT = CanvasBounds(0.0, 0.0, 1024.0, 768.0)
