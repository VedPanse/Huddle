package com.kotlinfoundation.koko.data.repository

import com.kotlinfoundation.koko.data.source.nearby.ActivityHostResponse
import com.kotlinfoundation.koko.data.source.nearby.ActivityPhaseResponse
import com.kotlinfoundation.koko.data.source.nearby.CanvasBlobResponse
import com.kotlinfoundation.koko.data.source.nearby.CanvasInkEnvelope
import com.kotlinfoundation.koko.data.source.nearby.CanvasInkScope
import com.kotlinfoundation.koko.data.source.nearby.CanvasLeaseResponse
import com.kotlinfoundation.koko.data.source.nearby.CanvasOperationRequest
import com.kotlinfoundation.koko.data.source.nearby.CanvasPresenceRequest
import com.kotlinfoundation.koko.data.source.nearby.CanvasPreviewRequest
import com.kotlinfoundation.koko.data.source.nearby.CanvasSnapshotRequest
import com.kotlinfoundation.koko.data.source.nearby.NearbyFramer
import com.kotlinfoundation.koko.data.source.nearby.NearbyMessage
import com.kotlinfoundation.koko.data.source.nearby.NearbyProtocol
import com.kotlinfoundation.koko.data.source.nearby.NearbyTransport
import com.kotlinfoundation.koko.data.source.nearby.ProfilePing
import com.kotlinfoundation.koko.data.source.remote.response.drawing.DrawingBoardResponse
import com.kotlinfoundation.koko.data.source.remote.response.drawing.ParticipantResponse
import com.kotlinfoundation.koko.data.source.remote.response.drawing.RoomSnapshotResponse
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlin.io.encoding.Base64
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertTrue

/** Real framing and terminal native receipts exercise queue policy without permissions, radios or IO. */
@OptIn(ExperimentalCoroutinesApi::class)
class NearbyOutboundSchedulerTest {
    @Test
    fun `one slow endpoint cannot block another and one endpoint never has two native sends in flight`() =
        runTest {
            val fixture = SchedulerFixture(backgroundScope)
            try {
                fixture.connect("slow", "fast")
                val slow = fixture.enqueue("slow", ProfilePing("slow-first"))
                val slowNext = fixture.enqueue("slow", ProfilePing("slow-next"))
                val fast = fixture.enqueue("fast", ProfilePing("fast-first"))
                val fastNext = fixture.enqueue("fast", ProfilePing("fast-next"))
                runCurrent()
                assertEquals(
                    setOf("slow", "fast"),
                    fixture.native.calls
                        .map { it.endpoint }
                        .toSet(),
                )
                assertEquals(2, fixture.native.calls.size)
                fixture.native.finish("fast")
                runCurrent()
                fast.await()
                assertEquals(3, fixture.native.calls.size)
                fixture.native.finish("fast")
                runCurrent()
                fastNext.await()
                assertFalse(slow.isCompleted)
                assertFalse(slowNext.isCompleted)
                fixture.native.finish("slow")
                runCurrent()
                slow.await()
                fixture.native.finish("slow")
                runCurrent()
                slowNext.await()
                assertEquals(1, fixture.native.maximumPerEndpoint)
                assertTrue(fixture.failures.isEmpty())
            } finally {
                fixture.scheduler.close()
                runCurrent()
            }
        }

    @Test
    fun `a replacement connection rejects old pending work and stale disconnect cannot remove the new binding`() =
        runTest {
            val fixture = SchedulerFixture(backgroundScope)
            try {
                fixture.scheduler.connected("peer", 1)
                val obsolete = fixture.scheduler.enqueue("peer", 1, ProfilePing("old"))
                fixture.scheduler.connected("peer", 2)
                fixture.scheduler.disconnected("peer", 1)
                val current = fixture.scheduler.enqueue("peer", 2, ProfilePing("new"))
                runCurrent()
                assertFailsWith<StaleNearbyDelivery> { obsolete.await() }
                assertEquals(listOf<NearbyMessage>(ProfilePing("new")), fixture.native.messages)
                fixture.native.finish("peer")
                runCurrent()
                current.await()
                assertTrue(fixture.failures.isEmpty(), "An obsolete binding is cancellation, not a delivery failure.")
            } finally {
                fixture.scheduler.close()
                runCurrent()
            }
        }

    @Test
    fun `replacing an active connection cancels its exact token and allows the new incarnation to send`() =
        runTest {
            val fixture = SchedulerFixture(backgroundScope)
            try {
                fixture.scheduler.connected("peer", 1)
                val old = fixture.scheduler.enqueue("peer", 1, ProfilePing("old-active"))
                runCurrent()
                val oldToken =
                    fixture.native.calls
                        .single()
                        .token
                fixture.scheduler.connected("peer", 2)
                val next = fixture.scheduler.enqueue("peer", 2, ProfilePing("new-active"))
                runCurrent()
                assertFailsWith<StaleNearbyDelivery> { old.await() }
                assertEquals(listOf("peer" to oldToken), fixture.native.cancelled)
                assertEquals(listOf<NearbyMessage>(ProfilePing("old-active"), ProfilePing("new-active")), fixture.native.messages)
                fixture.native.finish("peer")
                runCurrent()
                next.await()
                assertTrue(fixture.failures.isEmpty())
                assertEquals(1, fixture.native.maximumPerEndpoint)
            } finally {
                fixture.scheduler.close()
                runCurrent()
            }
        }

    @Test
    fun `captured authority is checked at dispatch and again before each frame`() =
        runTest {
            var authority = 1
            val fixture =
                SchedulerFixture(backgroundScope) { _, _ ->
                    val captured = authority
                    NearbyOutboundGuard { captured == authority }
                }
            try {
                fixture.connect("peer")
                val obsolete = fixture.enqueue("peer", CanvasSnapshotRequest("room"))
                authority = 2
                runCurrent()
                assertFailsWith<StaleNearbyDelivery> { obsolete.await() }
                assertTrue(fixture.native.calls.isEmpty())

                val geometry = Base64.encode(Random(42).nextBytes(NearbyFramer.CHUNK_BYTES * 2))
                val large = fixture.enqueue("peer", CanvasOperationRequest("room", geometry))
                runCurrent()
                assertEquals(1, fixture.native.calls.size)
                assertTrue(fixture.native.messages.isEmpty(), "The first native frame is only part of this message.")
                authority = 3
                fixture.native.finish("peer")
                runCurrent()
                assertFailsWith<StaleNearbyDelivery> { large.await() }
                assertEquals(1, fixture.native.calls.size, "No further frame may leave after its captured authority changes.")
                assertTrue(fixture.failures.isEmpty())
            } finally {
                fixture.scheduler.close()
                runCurrent()
            }
        }

    @Test
    fun `weighted lanes give identity control canonical ink and bulk independent progress`() =
        runTest {
            val fixture = SchedulerFixture(backgroundScope)
            try {
                fixture.connect("bulk", "presence", "canonical-a", "canonical-b", "control-a", "control-b", "control-c", "control-d")
                fixture.enqueue("bulk", blob())
                fixture.enqueue("presence", presence())
                fixture.enqueue("canonical-a", CanvasSnapshotRequest("room-a"))
                fixture.enqueue("canonical-b", CanvasSnapshotRequest("room-b"))
                listOf("control-a", "control-b", "control-c", "control-d").forEach { fixture.enqueue(it, ProfilePing(it)) }
                runCurrent()
                assertEquals(
                    listOf("control-a", "control-b", "canonical-a", "control-c", "presence", "canonical-b", "control-d", "bulk"),
                    fixture.native.calls.map { it.endpoint },
                )
                assertEquals(8, fixture.native.messages.size)
            } finally {
                fixture.scheduler.close()
                runCurrent()
            }
        }

    @Test
    fun `admission and phase barriers fence later canonical and bulk work without blocking another endpoint`() =
        runTest {
            val admission =
                ActivityHostResponse(
                    "room",
                    RoomSnapshotResponse(
                        "room",
                        DrawingBoardResponse(0, emptyList()),
                        listOf(ParticipantResponse("host", "Host"), ParticipantResponse("peer", "Peer")),
                    ),
                    resumeCredential = "test-admission-proof",
                    phase = "waiting",
                )
            listOf<NearbyMessage>(admission, ActivityPhaseResponse("room", "canvas")).forEach { barrier ->
                val fixture = SchedulerFixture(backgroundScope)
                try {
                    warmCanonicalTurn(fixture)
                    // Two earlier control selections leave the next weighted turn on CANONICAL.
                    // Without the endpoint barrier, the later lease used to overtake admission here.
                    val opening = fixture.enqueue("peer", barrier)
                    val lease = fixture.enqueue("peer", CanvasLeaseResponse("room", emptyMap()))
                    val snapshot = fixture.enqueue("peer", blob("after-opening"))
                    val independent = fixture.enqueue("other", CanvasSnapshotRequest("other-room"))
                    runCurrent()
                    assertEquals(
                        listOf("other", "peer"),
                        fixture.native.calls
                            .drop(2)
                            .map { it.endpoint },
                    )
                    assertEquals(barrier, fixture.native.messages.last())
                    assertFalse(lease.isCompleted)
                    assertFalse(snapshot.isCompleted)
                    fixture.native.finish("other")
                    runCurrent()
                    independent.await()
                    assertFalse(opening.isCompleted)
                    assertEquals(4, fixture.native.calls.size, "An unrelated completion cannot release the peer's admission fence.")
                    fixture.native.finish("peer")
                    runCurrent()
                    opening.await()
                    assertIs<CanvasLeaseResponse>(fixture.native.messages.last())
                    assertFalse(snapshot.isCompleted)
                    fixture.native.finish("peer")
                    runCurrent()
                    lease.await()
                    assertIs<CanvasBlobResponse>(fixture.native.messages.last())
                    fixture.native.finish("peer")
                    runCurrent()
                    snapshot.await()
                    assertTrue(fixture.failures.isEmpty())
                } finally {
                    fixture.scheduler.close()
                    runCurrent()
                }
            }
        }

    @Test
    fun `saturated bulk leaves four delivery slots reserved for fresh control messages`() =
        runTest {
            val fixture = SchedulerFixture(backgroundScope)
            try {
                repeat(17) { index ->
                    val endpoint = "bulk-$index"
                    fixture.connect(endpoint)
                    fixture.enqueue(endpoint, blob(index.toString()))
                }
                runCurrent()
                assertEquals(12, fixture.native.calls.size)
                repeat(4) { index ->
                    val endpoint = "control-$index"
                    fixture.connect(endpoint)
                    fixture.enqueue(endpoint, ProfilePing(endpoint))
                }
                runCurrent()
                assertEquals(16, fixture.native.calls.size)
                assertEquals(4, fixture.native.calls.count { it.endpoint.startsWith("control-") })
            } finally {
                fixture.scheduler.close()
                runCurrent()
            }
        }

    @Test
    fun `only pending UPDATEs conflate while terminal markers retain order and fence the next gesture`() =
        runTest {
            val fixture = SchedulerFixture(backgroundScope)
            try {
                fixture.connect("peer")
                val blocker = fixture.enqueue("peer", ProfilePing("hold"))
                runCurrent()
                val first = fixture.enqueue("peer", ink(1, 1, "update"))
                val newer = fixture.enqueue("peer", ink(1, 2, "update"))
                val finishedFirst = fixture.enqueue("peer", ink(1, 3, "finished"))
                val nextUpdate = fixture.enqueue("peer", ink(2, 1, "update"))
                val cancelledNext = fixture.enqueue("peer", ink(2, 2, "cancelled"))
                first.await()
                newer.await()
                assertFalse(finishedFirst.isCompleted)
                assertFalse(nextUpdate.isCompleted)
                assertFalse(cancelledNext.isCompleted)
                assertEquals(2L, fixture.diagnostics.state.value.counters[NearbyDiagnosticEvent.PREVIEW_COALESCED])
                fixture.native.finish("peer")
                runCurrent()
                blocker.await()
                assertEquals("finished", fixture.native.lastInk().phase)
                fixture.native.finish("peer")
                runCurrent()
                finishedFirst.await()
                assertEquals(
                    "update",
                    fixture.native.lastInk().phase,
                    "The earlier UPDATE fences a higher-priority terminal in the same stream.",
                )
                fixture.native.finish("peer")
                runCurrent()
                nextUpdate.await()
                assertEquals("cancelled", fixture.native.lastInk().phase)
                fixture.native.finish("peer")
                runCurrent()
                cancelledNext.await()
                val phases =
                    fixture.native.messages
                        .filterIsInstance<CanvasPreviewRequest>()
                        .map { it.ink?.phase }
                assertEquals(listOf("finished", "update", "cancelled"), phases)
            } finally {
                fixture.scheduler.close()
                runCurrent()
            }
        }

    @Test
    fun `reliable per-person queue rejects overflow without replacing any accepted intention`() =
        runTest {
            val fixture = SchedulerFixture(backgroundScope)
            try {
                fixture.connect("peer")
                val tickets = List(64) { index -> fixture.enqueue("peer", ProfilePing("reliable-$index")) }
                assertFailsWith<IllegalStateException> { fixture.enqueue("peer", ProfilePing("overflow")) }
                assertTrue(tickets.none { it.isCompleted })
                assertEquals(64, fixture.diagnostics.state.value.peakQueuedMessages)
                runCurrent()
                repeat(64) {
                    fixture.native.finish("peer")
                    runCurrent()
                }
                tickets.forEach { it.await() }
                assertEquals(List<NearbyMessage>(64) { ProfilePing("reliable-$it") }, fixture.native.messages)
                val recoveredSlot = fixture.enqueue("peer", ProfilePing("slot-released"))
                runCurrent()
                fixture.native.finish("peer")
                runCurrent()
                recoveredSlot.await()
                assertTrue(fixture.failures.isEmpty())
            } finally {
                fixture.scheduler.close()
                runCurrent()
            }
        }

    @Test
    fun `byte limits reject queues before message counts do`() =
        runTest {
            val endpointFixture = SchedulerFixture(backgroundScope)
            val globalFixture = SchedulerFixture(backgroundScope)
            val message = CanvasOperationRequest("room", "x".repeat(240_000))
            val messageBytes = NearbyProtocol.encode(message).size
            try {
                endpointFixture.connect("peer")
                val accepted = mutableListOf<Deferred<Unit>>()
                repeat((1024 * 1024) / messageBytes) { accepted += endpointFixture.enqueue("peer", message) }
                assertTrue(accepted.size < 64)
                assertFailsWith<IllegalStateException> { endpointFixture.enqueue("peer", message) }
                assertTrue(accepted.none { it.isCompleted })
                assertEquals(accepted.size * messageBytes, endpointFixture.diagnostics.state.value.peakQueuedBytes)

                val globalMessages = (8 * 1024 * 1024) / messageBytes
                repeat(globalMessages) { index ->
                    val endpoint = "group-${index / 4}"
                    globalFixture.connect(endpoint)
                    globalFixture.enqueue(endpoint, message)
                }
                globalFixture.connect("overflow-endpoint")
                assertFailsWith<IllegalStateException> { globalFixture.enqueue("overflow-endpoint", message) }
                assertEquals(globalMessages * messageBytes, globalFixture.diagnostics.state.value.peakQueuedBytes)
                assertTrue(endpointFixture.native.calls.isEmpty())
                assertTrue(globalFixture.native.calls.isEmpty())
            } finally {
                endpointFixture.scheduler.close()
                globalFixture.scheduler.close()
                runCurrent()
            }
        }

    @Test
    fun `delivery timeout cancels only its exact native token while another endpoint remains usable`() =
        runTest {
            val fixture = SchedulerFixture(backgroundScope)
            try {
                fixture.connect("slow", "fast")
                val slow = fixture.enqueue("slow", ProfilePing("slow"))
                val fast = fixture.enqueue("fast", ProfilePing("fast"))
                runCurrent()
                val slowToken =
                    fixture.native.calls
                        .single { it.endpoint == "slow" }
                        .token
                fixture.native.finish("fast")
                runCurrent()
                fast.await()
                advanceTimeBy(14_999)
                runCurrent()
                assertFalse(slow.isCompleted)
                advanceTimeBy(1)
                runCurrent()
                assertFailsWith<NearbyDeliveryTimeout> { slow.await() }
                assertEquals(listOf("slow" to slowToken), fixture.native.cancelled)
                assertEquals(listOf("slow"), fixture.failures.map { it.first })
                assertIs<NearbyDeliveryTimeout>(fixture.failures.single().second)
                val afterTimeout = fixture.enqueue("fast", ProfilePing("still-live"))
                runCurrent()
                fixture.native.finish("fast")
                runCurrent()
                afterTimeout.await()
                assertEquals(0, fixture.native.closeCount)
                assertEquals(1L, fixture.diagnostics.state.value.counters[NearbyDiagnosticEvent.DELIVERY_FAILED])
            } finally {
                fixture.scheduler.close()
                runCurrent()
            }
        }

    private fun blob(id: String = "transfer") = CanvasBlobResponse("room", id, "snapshot", "{}", 0, 1, 4, "data")

    private fun presence() = CanvasPresenceRequest("room", null, null, 0.0, 0.0, 100.0, 100.0)

    private fun ink(
        ordinal: Long,
        sequence: Long,
        phase: String,
    ) = CanvasPreviewRequest(
        "room",
        null,
        ink = CanvasInkEnvelope(CanvasInkScope("board", 1, "authority", "connection"), "gesture-$ordinal", ordinal, sequence, phase),
    )
}

private class SchedulerFixture(
    scope: CoroutineScope,
    capture: (String, NearbyMessage) -> NearbyOutboundGuard = { _, _ -> NearbyOutboundGuard { true } },
) {
    val native = SchedulerNativeTransport()
    val diagnostics = NearbyDiagnostics()
    val failures = mutableListOf<Pair<String, Throwable>>()
    val scheduler =
        NearbyOutboundScheduler(scope, native, capture, failure = {
            endpoint,
            error,
            ->
            failures += endpoint to error
        }, diagnostics = diagnostics)

    fun connect(vararg endpoints: String) {
        endpoints.forEach { scheduler.connected(it, 1) }
    }

    suspend fun enqueue(
        endpoint: String,
        message: NearbyMessage,
    ) = scheduler.enqueue(endpoint, 1, message)
}

private class SchedulerNativeTransport : NearbyTransport {
    override val isSupported = true
    override val events = emptyFlow<com.kotlinfoundation.koko.data.source.nearby.NearbyTransportEvent>()
    val calls = mutableListOf<NativeDelivery>()
    val messages = mutableListOf<NearbyMessage>()
    val cancelled = mutableListOf<Pair<String, String>>()
    private val framers = mutableMapOf<String, NearbyFramer>()
    private val active = mutableMapOf<String, Int>()
    var maximumPerEndpoint = 0
        private set
    var closeCount = 0
        private set

    override suspend fun start(endpointInfo: ByteArray) = Unit

    override suspend fun connect(
        endpointId: String,
        endpointInfo: ByteArray,
    ) = Unit

    override suspend fun approve(endpointId: String) = Unit

    override suspend fun reject(endpointId: String) = Unit

    override suspend fun disconnect(endpointId: String) = Unit

    override suspend fun stopDiscovery() = Unit

    override suspend fun send(
        endpointId: String,
        bytes: ByteArray,
    ) {
        error("The scheduler must correlate every native delivery.")
    }

    override suspend fun send(
        endpointId: String,
        bytes: ByteArray,
        deliveryId: String,
    ) {
        val delivery = NativeDelivery(endpointId, deliveryId)
        calls += delivery
        active[endpointId] = (active[endpointId] ?: 0) + 1
        maximumPerEndpoint = maxOf(maximumPerEndpoint, active.getValue(endpointId))
        framers.getOrPut(endpointId) { NearbyFramer { 0L } }.accept(endpointId, bytes)?.let { messages += NearbyProtocol.decode(it) }
        try {
            delivery.receipt.await()
        } finally {
            active[endpointId] = active.getValue(endpointId) - 1
        }
    }

    override suspend fun cancelSend(
        endpointId: String,
        deliveryId: String,
    ) {
        val delivery = calls.single { it.endpoint == endpointId && it.token == deliveryId }
        if (!delivery.receipt.isCompleted) {
            cancelled += endpointId to deliveryId
            delivery.receipt.cancel()
        }
    }

    fun finish(endpoint: String) {
        calls.first { it.endpoint == endpoint && !it.receipt.isCompleted }.receipt.complete(Unit)
    }

    fun lastInk() = (messages.last() as CanvasPreviewRequest).ink!!

    override fun close() {
        closeCount++
    }

    class NativeDelivery(
        val endpoint: String,
        val token: String,
        val receipt: CompletableDeferred<Unit> = CompletableDeferred(),
    )
}

private suspend fun TestScope.warmCanonicalTurn(fixture: SchedulerFixture) {
    fixture.connect("warmup-a", "warmup-b", "peer", "other")
    val warmupA = fixture.enqueue("warmup-a", ProfilePing("a"))
    val warmupB = fixture.enqueue("warmup-b", ProfilePing("b"))
    runCurrent()
    fixture.native.finish("warmup-a")
    fixture.native.finish("warmup-b")
    runCurrent()
    warmupA.await()
    warmupB.await()
}
