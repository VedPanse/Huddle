package com.kotlinfoundation.koko.canvas

import com.kotlinfoundation.koko.data.source.nearby.CanvasInkPreviewCodec
import com.kotlinfoundation.koko.data.source.nearby.CanvasOperationRequest
import com.kotlinfoundation.koko.data.source.nearby.NearbyFramer
import com.kotlinfoundation.koko.data.source.nearby.NearbyProtocol
import com.kotlinfoundation.koko.data.source.nearby.NearbyWireCompression
import com.kotlinfoundation.koko.domain.model.canvas.CanvasBounds
import com.kotlinfoundation.koko.domain.model.canvas.CanvasCommand
import com.kotlinfoundation.koko.domain.model.canvas.CanvasContent
import com.kotlinfoundation.koko.domain.model.canvas.CanvasDocument
import com.kotlinfoundation.koko.domain.model.canvas.CanvasElement
import com.kotlinfoundation.koko.domain.model.canvas.CanvasInkNib
import com.kotlinfoundation.koko.domain.model.canvas.CanvasPoint
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

@OptIn(ExperimentalCoroutinesApi::class)
class CanvasSubmittedInkRelayTest {
    @Test
    fun admittedAuthorIsDerivedByHostAndRebindingWithdrawsOutstandingDisplay() =
        runTest {
            val network = BridgeNetwork(this)
            network.start()
            val decision = CompletableDeferred<Unit>()
            network.host.configureCommitReplication { decision.await() }
            network.host.setRecoveryReady(true)
            val stroke = ink("stroke")
            network.alice.submit(CanvasCommand.Add(stroke))
            network.deliver()
            for (observer in listOf(network.host, network.bob)) {
                val exact = stroke.copy(authorId = "alice", version = 1)
                val expected = if (observer === network.host) exact else CanvasInkPreviewCodec.sample(exact)
                assertEquals(
                    expected,
                    observer.state.value.previews
                        .single(),
                )
                assertTrue(
                    observer.state.value.document.elements
                        .isEmpty(),
                )
                assertFalse(observer.state.value.canUndo)
            }
            val relays = network.sent.filter { (it.packet as? CanvasOperationRequest)?.submittedInk?.origin == false }
            assertEquals("bob", relays.single().to)
            val relay = relays.single().packet as CanvasOperationRequest
            assertFailsWith<IllegalArgumentException> { network.host.receive("alice", relay) }
            assertFalse(network.host.outgoingInkCurrent(relay, "alice"))
            assertTrue(network.host.outgoingInkCurrent(relay, "bob"))
            network.host.disconnected("alice")
            network.deliver()
            for (observer in listOf(network.host, network.bob)) {
                assertTrue(
                    observer.state.value.previews
                        .isEmpty(),
                )
                assertTrue(
                    observer.state.value.document.elements
                        .isEmpty(),
                )
            }
            decision.complete(Unit)
        }

    @Test
    fun longBrushStrokeUsesABoundedObserverOutlineThenHandsOffToEveryOriginalPoint() =
        runTest {
            val network = BridgeNetwork(this)
            network.start()
            val decision = CompletableDeferred<Unit>()
            network.host.configureCommitReplication { decision.await() }
            network.host.setRecoveryReady(true)
            val points = List(600) { CanvasPoint(it / 599.0, ((it * 31) % 599) / 599.0) }
            val stroke = ink("long-stroke").copy(content = CanvasContent.Ink(points, 0xFFFF8800, 2.25, CanvasInkNib.BRUSH))
            val exact = stroke.copy(authorId = "alice", version = 1)

            network.alice.submit(CanvasCommand.Add(stroke))
            network.deliver()

            val packet =
                network.sent
                    .map { it.packet }
                    .filterIsInstance<CanvasOperationRequest>()
                    .single { it.submittedInk?.origin == false }
            val wireBytes = NearbyWireCompression.encode(NearbyProtocol.encode(packet)).size
            assertTrue(wireBytes <= 2 * NearbyFramer.PREFERRED_CHUNK_BYTES, "Submitted outline required $wireBytes wire bytes")
            assertEquals(
                exact,
                network.host.state.value.previews
                    .single(),
            )
            val outline =
                network.bob.state.value.previews
                    .single()
            val sampled = outline.content as CanvasContent.Ink
            assertEquals(CanvasInkPreviewCodec.MAX_POINTS, sampled.points.size)
            assertEquals(exact, outline.copy(content = sampled.copy(points = points)))
            assertTrue(
                network.bob.state.value.document.elements
                    .isEmpty(),
            )

            decision.complete(Unit)
            network.deliver()
            for (peer in listOf(network.host, network.alice, network.bob)) {
                assertEquals(
                    exact,
                    peer.state.value.document.elements
                        .single(),
                )
                assertTrue(
                    peer.state.value.previews
                        .isEmpty(),
                )
            }
        }

    @Test
    fun failedVoteWithdrawsOnlyItsOperationAndCannotBeReplayedIntoANewClientBinding() =
        runTest {
            val network = BridgeNetwork(this)
            network.start()
            val release = CompletableDeferred<Unit>()
            network.host.configureCommitReplication {
                release.await()
                error("Vote unavailable")
            }
            network.host.setRecoveryReady(true)
            network.alice.submit(CanvasCommand.Add(ink("curve")))
            network.deliver()
            val relay =
                network.sent
                    .map { it.packet }
                    .filterIsInstance<CanvasOperationRequest>()
                    .single { it.submittedInk?.origin == false }
            assertEquals(
                "curve",
                network.bob.state.value.previews
                    .single()
                    .id,
            )
            release.complete(Unit)
            network.deliver()
            for (observer in listOf(network.host, network.bob)) {
                assertTrue(
                    observer.state.value.previews
                        .isEmpty(),
                )
                assertTrue(
                    observer.state.value.document.elements
                        .isEmpty(),
                )
            }
            val scope = assertNotNull(relay.submittedInk)
            network.bob.receive("host", relay.copy(submittedInk = scope.copy(streamId = "incorrect")))
            assertTrue(
                network.bob.state.value.previews
                    .isEmpty(),
            )
            network.bob.configureClient("activity", "bob", "host", CanvasDocument("activity"), connectionId = 2)
            network.bob.receive("host", relay)
            assertTrue(
                network.bob.state.value.previews
                    .isEmpty(),
            )
        }

    private fun ink(id: String) =
        CanvasElement(
            id,
            "untrusted-author",
            CanvasBounds(0.0, 0.0, 50.0, 50.0),
            CanvasContent.Ink(List(24) { CanvasPoint(it / 23.0, it / 23.0) }, 0xFFFFFFFF, 3.0),
        )
}
