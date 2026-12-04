package com.kotlinfoundation.koko.data.repository

import com.kotlinfoundation.koko.data.source.nearby.CanvasBlobResponse
import com.kotlinfoundation.koko.data.source.nearby.CanvasInkEnvelope
import com.kotlinfoundation.koko.data.source.nearby.CanvasInkPreviewCodec
import com.kotlinfoundation.koko.data.source.nearby.CanvasInkScope
import com.kotlinfoundation.koko.data.source.nearby.CanvasOperationRequest
import com.kotlinfoundation.koko.data.source.nearby.CanvasPreviewRequest
import com.kotlinfoundation.koko.data.source.nearby.CanvasSnapshotRequest
import com.kotlinfoundation.koko.data.source.nearby.NearbyFramer
import com.kotlinfoundation.koko.data.source.nearby.NearbyMessage
import com.kotlinfoundation.koko.data.source.nearby.ProfilePing
import com.kotlinfoundation.koko.data.source.nearby.RecoveryHeartbeat
import com.kotlinfoundation.koko.data.source.nearby.dispatchCanvasFrames
import com.kotlinfoundation.koko.data.source.nearby.withFinishedOutline
import com.kotlinfoundation.koko.domain.model.canvas.CanvasBounds
import com.kotlinfoundation.koko.domain.model.canvas.CanvasContent
import com.kotlinfoundation.koko.domain.model.canvas.CanvasElement
import com.kotlinfoundation.koko.domain.model.canvas.CanvasPoint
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
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** Virtual byte costs establish scheduling order and backpressure, not physical Bluetooth latency. */
@OptIn(ExperimentalCoroutinesApi::class)
class NearbyOutboundSerialDeliveryTest {
    @Test
    fun `heartbeats and another peer progress between canonical frames under continuous latest ink`() =
        runTest {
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
                val drawing =
                    backgroundScope.launch {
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
    fun `a pending pen across two recipients reaches the next frame while an import and queued commits drain`() =
        runTest {
            // Replay a 250 ms native receipt from the measured 200–400 ms range. Hold one frame on the
            // radio and fill the queue before pen-down. Replacing geometry must retain the first peer's turn.
            val fixture = SerialDeliveryFixture(backgroundScope, { testScheduler.currentTime }, frameCostMillis = { 250L })
            try {
                fixture.connect("first", "second", "importing")
                val bulk =
                    fixture.enqueue(
                        "importing",
                        CanvasBlobResponse(
                            "room",
                            "asset-page",
                            "asset",
                            "{}",
                            0,
                            1,
                            3072,
                            geometryBytes(3_072),
                        ),
                    )
                runCurrent()
                val commits = List(6) { index -> fixture.enqueue("first", CanvasOperationRequest("room", "edit-$index")) }
                val ping = fixture.enqueue("second", ProfilePing("alive"))
                fixture.enqueue("first", preview(1))
                val second = fixture.enqueue("second", preview(1))
                val fresh = fixture.enqueue("first", preview(2))
                advanceTimeBy(500)
                runCurrent()
                fresh.await()
                val firstInk = fixture.native.messages.single { it.message is CanvasPreviewRequest }
                assertEquals("first", firstInk.endpoint)
                assertEquals(500L, firstInk.completedAt)
                assertEquals(preview(2), firstInk.message)
                assertFalse(bulk.isCompleted)
                ping.await()
                second.await()
                val secondInk = fixture.native.messages.first { it.endpoint == "second" && it.message is CanvasPreviewRequest }
                assertTrue(secondInk.completedAt <= 1_000)
                commits.forEach { it.await() }
                bulk.await()
                assertTrue(fixture.failures.isEmpty())
                assertEquals(1, fixture.native.maximumOutstanding)
            } finally {
                fixture.close()
                runCurrent()
            }
        }

    @Test
    fun `a short completed stroke survives the next gesture in one physical receipt`() =
        runTest {
            val fixture = SerialDeliveryFixture(backgroundScope, { testScheduler.currentTime }, frameCostMillis = { 250L })
            try {
                fixture.connect("peer")
                fixture.enqueue("peer", ProfilePing("awake"))
                runCurrent()
                val sample = preview(2)
                val info = requireNotNull(sample.ink)
                val finish = sample.copy(element = null, ink = info.copy(phase = "finished", sequence = 3))
                val first = fixture.enqueue("peer", sample)
                val last = fixture.enqueue("peer", finish)
                val next = preview(1, ordinal = 2)
                fixture.enqueue("peer", next)
                assertFalse(first.isCompleted)
                assertFalse(last.isCompleted)
                listOf(first, last).forEach { it.await() }
                val combined = fixture.native.messages.single { it.message is CanvasPreviewRequest }
                assertEquals(500L, combined.completedAt)
                assertEquals(2, fixture.native.calls.count { it.completedAt != null })
                assertEquals(
                    listOf(sample, finish),
                    buildList<NearbyMessage> {
                        (combined.message as CanvasPreviewRequest).dispatchCanvasFrames { add(it) }
                    },
                )
                assertNull(finish.withFinishedOutline(next))
                assertNull(finish.copy(ink = info.copy(phase = "cancelled")).withFinishedOutline(sample))
                assertNull(
                    finish.copy(ink = info.copy(phase = "finished", scope = info.scope.copy(generation = 2))).withFinishedOutline(sample),
                )
            } finally {
                fixture.close()
                runCurrent()
            }
        }

    @Test
    fun `revoking the unsent sample still allows its valid terminal fence through`() =
        runTest {
            var sampleCurrent = true
            val fixture =
                SerialDeliveryFixture(backgroundScope, { testScheduler.currentTime }, frameCostMillis = { 250L }) { _, message ->
                    NearbyOutboundGuard { message !is CanvasPreviewRequest || message.element == null || sampleCurrent }
                }
            try {
                fixture.connect("peer")
                fixture.enqueue("peer", ProfilePing("awake"))
                runCurrent()
                val sample = preview(2)
                val finish = sample.copy(element = null, ink = requireNotNull(sample.ink).copy(phase = "finished", sequence = 3))
                fixture.enqueue("peer", sample)
                val terminal = fixture.enqueue("peer", finish)
                sampleCurrent = false
                terminal.await()
                assertEquals(listOf(ProfilePing("awake"), finish), fixture.native.messages.map { it.message })
            } finally {
                fixture.close()
                runCurrent()
            }
        }

    @Test
    fun `a logical receipt and later same-stream work remain fenced until the final frame`() =
        runTest {
            val fixture = SerialDeliveryFixture(backgroundScope, { testScheduler.currentTime })
            try {
                fixture.connect("peer")
                val canonical = CanvasOperationRequest("room", geometryBytes(3 * 1024))
                val first = fixture.enqueue("peer", canonical)
                val following = CanvasSnapshotRequest("room")
                val next = fixture.enqueue("peer", following)
                runCurrent()
                val frameCost =
                    fixture.native.calls
                        .single()
                        .bytes.size + SerialSdkTransport.FRAME_OVERHEAD_MILLIS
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
    fun `an authority change between interleaved frames prevents the rest of the old operation leaving`() =
        runTest {
            var authority = 1
            val fixture =
                SerialDeliveryFixture(backgroundScope, { testScheduler.currentTime }) { _, _ ->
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
                assertTrue(
                    abort.copyOfRange(20, NearbyFramer.HEADER_BYTES).all { it == 0.toByte() },
                    "Abort index, count and total are zero.",
                )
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

    private fun preview(
        sequence: Long,
        ordinal: Long = 1,
    ): CanvasPreviewRequest {
        val points = List(16) { CanvasPoint(it / 15.0, it / 15.0) }
        val gesture = "gesture-$ordinal"
        val element = CanvasElement(gesture, "artist", CanvasBounds(0.0, 0.0, 80.0, 80.0), CanvasContent.Ink(points, 0xFFFFFFFF, 2.0))
        return CanvasPreviewRequest(
            "room",
            CanvasInkPreviewCodec.encode(element, "board"),
            ink = CanvasInkEnvelope(CanvasInkScope("board", 1, "authority", "connection"), gesture, ordinal, sequence, "update"),
        )
    }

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
