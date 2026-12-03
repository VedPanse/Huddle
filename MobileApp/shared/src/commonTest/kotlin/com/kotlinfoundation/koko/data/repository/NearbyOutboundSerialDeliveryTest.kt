package com.kotlinfoundation.koko.data.repository

import com.kotlinfoundation.koko.data.source.nearby.CanvasInkEnvelope
import com.kotlinfoundation.koko.data.source.nearby.CanvasInkScope
import com.kotlinfoundation.koko.data.source.nearby.CanvasOperationRequest
import com.kotlinfoundation.koko.data.source.nearby.CanvasPreviewRequest
import com.kotlinfoundation.koko.data.source.nearby.CanvasSnapshotRequest
import com.kotlinfoundation.koko.data.source.nearby.NearbyFramer
import com.kotlinfoundation.koko.data.source.nearby.ProfilePing
import com.kotlinfoundation.koko.data.source.nearby.RecoveryHeartbeat
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** Virtual byte costs establish scheduling order and backpressure, not physical Bluetooth latency. */
@OptIn(ExperimentalCoroutinesApi::class)
class NearbyOutboundSerialDeliveryTest {
    @Test
    fun `heartbeats and another peer progress between canonical frames under continuous latest ink`() = runTest {
        val fixture = SerialDeliveryFixture(backgroundScope, { testScheduler.currentTime })
        try {
            fixture.connect("drawing", "other")
            val canonical = CanvasOperationRequest("room", geometryBytes(6 * 1024))
            val large = fixture.enqueue("drawing", canonical)
            runCurrent()
            assertEquals(1, fixture.native.calls.size)
            assertFalse(large.isCompleted)

            val heartbeat = RecoveryHeartbeat("group", 1, "host", 1, "a".repeat(64))
            val live = fixture.enqueue("drawing", heartbeat)
            val independent = fixture.enqueue("other", ProfilePing("other-person"))
            var produced = 0
            val drawing = backgroundScope.launch {
                repeat(30) { index ->
                    fixture.enqueue("drawing", preview(index.toLong()))
                    produced++
                    delay(200)
                }
            }

            val frameCost = NearbyFramer.PREFERRED_CHUNK_BYTES + NearbyFramer.HEADER_BYTES + SerialSdkTransport.FRAME_OVERHEAD_MILLIS
            advanceTimeBy(frameCost * 6)
            runCurrent()
            assertTrue(live.isCompleted, "A heartbeat must reach the wire before the large canonical message finishes.")
            assertTrue(independent.isCompleted, "Another peer must progress while this peer's message is incomplete.")
            live.await()
            independent.await()
            assertFalse(large.isCompleted, "A frame receipt must not acknowledge the complete logical operation.")
            assertTrue((fixture.diagnostics.state.value.counters[NearbyDiagnosticEvent.PREVIEW_COALESCED] ?: 0) > 0)

            drawing.cancelAndJoin()
            val latest = preview(1_000)
            val trailing = fixture.enqueue("drawing", latest)
            large.await()
            trailing.await()
            val delivered = fixture.native.messages.map { it.message }
            assertTrue(delivered.indexOf(heartbeat) < delivered.indexOf(canonical))
            assertTrue(delivered.indexOf(ProfilePing("other-person")) < delivered.indexOf(canonical))
            assertEquals(latest, delivered.filterIsInstance<CanvasPreviewRequest>().last())
            assertTrue(delivered.filterIsInstance<CanvasPreviewRequest>().size < produced)
            assertEquals(1, fixture.native.maximumOutstanding, "The hidden SDK FIFO must never acquire a second waiting payload.")
            assertEquals(1, fixture.native.maximumPhysicallyActive)
            assertTrue(fixture.native.calls.all { it.bytes.size <= NearbyFramer.PREFERRED_CHUNK_BYTES + NearbyFramer.HEADER_BYTES })
            assertTrue(fixture.failures.isEmpty())
        } finally {
            fixture.close()
            runCurrent()
        }
    }

    @Test
    fun `a logical receipt and later same-stream work remain fenced until the final frame`() = runTest {
        val fixture = SerialDeliveryFixture(backgroundScope, { testScheduler.currentTime })
        try {
            fixture.connect("peer")
            val canonical = CanvasOperationRequest("room", geometryBytes(3 * 1024))
            val first = fixture.enqueue("peer", canonical)
            val following = CanvasSnapshotRequest("room")
            val next = fixture.enqueue("peer", following)
            runCurrent()
            val frameCost = fixture.native.calls.single().bytes.size + SerialSdkTransport.FRAME_OVERHEAD_MILLIS
            advanceTimeBy(frameCost)
            runCurrent()
            assertEquals(1, fixture.native.calls.count { it.completedAt != null })
            assertTrue(fixture.native.messages.isEmpty())
            assertFalse(first.isCompleted)
            assertFalse(next.isCompleted)

            first.await()
            next.await()
            assertEquals(listOf(canonical, following), fixture.native.messages.map { it.message })
            assertEquals(1, fixture.native.maximumOutstanding)
            assertTrue(fixture.failures.isEmpty())
        } finally {
            fixture.close()
            runCurrent()
        }
    }

    @Test
    fun `an authority change between interleaved frames prevents the rest of the old operation leaving`() = runTest {
        var authority = 1
        val fixture = SerialDeliveryFixture(backgroundScope, { testScheduler.currentTime }) { _, _ ->
            val captured = authority
            NearbyOutboundGuard { captured == authority }
        }
        try {
            fixture.connect("peer", "other")
            var framesAtRevocation = 0
            fixture.native.onMessage = { endpoint, _ ->
                if (endpoint == "other") {
                    framesAtRevocation = fixture.native.calls.count { it.endpoint == "peer" }
                    authority++
                }
            }
            val obsolete = fixture.enqueue("peer", CanvasOperationRequest("room", geometryBytes(6 * 1024)))
            runCurrent()
            val independent = fixture.enqueue("other", ProfilePing("authority-changed"))
            independent.await()
            assertFailsWith<StaleNearbyDelivery> { obsolete.await() }
            assertTrue(framesAtRevocation > 0)
            val peerFrames = fixture.native.calls.filter { it.endpoint == "peer" }
            val afterRevocation = peerFrames.drop(framesAtRevocation)
            assertEquals(1, afterRevocation.size, "Only the transfer-retirement marker may follow revocation.")
            val abort = afterRevocation.single().bytes
            assertEquals(NearbyFramer.HEADER_BYTES, abort.size, "Revocation must send no additional document bytes.")
            assertTrue(abort.copyOfRange(20, NearbyFramer.HEADER_BYTES).all { it == 0.toByte() }, "Abort index, count and total are zero.")
            assertContentEquals(peerFrames.first().bytes.copyOfRange(4, 20), abort.copyOfRange(4, 20))
            assertEquals(listOf(ProfilePing("authority-changed")), fixture.native.messages.map { it.message })
            assertTrue(fixture.native.messages.none { it.endpoint == "peer" }, "The obsolete operation must never assemble.")
            assertEquals(1, fixture.native.maximumOutstanding)
            assertTrue(fixture.failures.isEmpty())
        } finally {
            fixture.close()
            runCurrent()
        }
    }

    private fun preview(sequence: Long) = CanvasPreviewRequest(
        "room",
        "bounded-ink-".repeat(50),
        ink = CanvasInkEnvelope(CanvasInkScope("board", 1, "authority", "connection"), "gesture", 1, sequence, "update"),
    )

    /** Stable high-entropy ASCII keeps compression from collapsing the multi-frame scheduling case. */
    private fun geometryBytes(size: Int): String {
        var state = 0x6A09E667
        return buildString(size) {
            repeat(size) {
                state = state xor (state shl 13)
                state = state xor (state ushr 17)
                state = state xor (state shl 5)
                append((33 + ((state.toLong() and 0xFFFF_FFFFL) % 94).toInt()).toChar())
            }
        }
    }
}
