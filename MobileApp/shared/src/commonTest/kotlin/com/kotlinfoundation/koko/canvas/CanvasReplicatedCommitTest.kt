package com.kotlinfoundation.koko.canvas

import com.kotlinfoundation.koko.data.source.local.canvas.CanvasDocumentCodec
import com.kotlinfoundation.koko.data.source.nearby.CanvasDeltaResponse
import com.kotlinfoundation.koko.data.source.nearby.CanvasOperationAckResponse
import com.kotlinfoundation.koko.data.source.nearby.CanvasOperationRequest
import com.kotlinfoundation.koko.data.source.nearby.CanvasRoomBridge
import com.kotlinfoundation.koko.data.source.nearby.CanvasWireMessage
import com.kotlinfoundation.koko.domain.model.canvas.CanvasBounds
import com.kotlinfoundation.koko.domain.model.canvas.CanvasCommand
import com.kotlinfoundation.koko.domain.model.canvas.CanvasContent
import com.kotlinfoundation.koko.domain.model.canvas.CanvasDocument
import com.kotlinfoundation.koko.domain.model.canvas.CanvasElement
import com.kotlinfoundation.koko.domain.model.canvas.CanvasOperation
import com.kotlinfoundation.koko.domain.model.canvas.CanvasReplicatedEdit
import com.kotlinfoundation.koko.domain.model.drawing.Participant
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.async
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

@OptIn(ExperimentalCoroutinesApi::class)
class CanvasReplicatedCommitTest {
    @Test
    fun `host content history and confirmation stay unchanged until durable replication completes`() =
        runTest {
            val gate = CompletableDeferred<Unit>()
            var staged: CanvasReplicatedEdit? = null
            val fixture =
                ReplicatedBridgeFixture(backgroundScope) { edit ->
                    staged = edit
                    gate.await()
                }
            fixture.start()
            val pending = fixture.bridge.beginConfirmed(CanvasCommand.Add(replicatedNote()))
            runCurrent()
            assertEquals(0, assertNotNull(staged).previous.elements.size)
            assertEquals(1, assertNotNull(staged).next.elements.size)
            assertTrue(
                fixture.bridge.state.value.document.elements
                    .isEmpty(),
            )
            assertFalse(fixture.bridge.state.value.canUndo)
            assertTrue(
                fixture.bridge.state.value.leases
                    .isEmpty(),
            )
            assertFalse(pending.receipt.isCompleted)
            assertTrue(fixture.packets.none { it is CanvasDeltaResponse })
            gate.complete(Unit)
            runCurrent()
            assertTrue(pending.receipt.await().accepted)
            assertEquals(
                "host",
                fixture.bridge.state.value.document.elements
                    .single()
                    .authorId,
            )
            assertTrue(fixture.bridge.state.value.canUndo)
            assertEquals(1, fixture.packets.filterIsInstance<CanvasDeltaResponse>().size)
        }

    @Test
    fun `a failed durable vote rejects without committing and a later retry retains the original history`() =
        runTest {
            var fail = true
            val fixture = ReplicatedBridgeFixture(backgroundScope) { if (fail) error("Storage unavailable") }
            fixture.start()
            val rejected = fixture.bridge.beginConfirmed(CanvasCommand.Add(replicatedNote()))
            runCurrent()
            assertFalse(rejected.receipt.await().accepted)
            assertEquals("Storage unavailable", rejected.receipt.await().error)
            assertTrue(
                fixture.bridge.state.value.document.elements
                    .isEmpty(),
            )
            assertFalse(fixture.bridge.state.value.canUndo)
            fail = false
            val accepted = fixture.bridge.beginConfirmed(CanvasCommand.Add(replicatedNote()))
            runCurrent()
            assertTrue(accepted.receipt.await().accepted)
            fixture.bridge.submit(CanvasCommand.Undo)
            runCurrent()
            assertTrue(
                fixture.bridge.state.value.document.elements
                    .isEmpty(),
            )
            assertTrue(fixture.bridge.state.value.canRedo)
        }

    @Test
    fun `remote admission identity and final acknowledgement wait for canonical acceptance`() =
        runTest {
            val gate = CompletableDeferred<Unit>()
            val fixture = ReplicatedBridgeFixture(backgroundScope) { gate.await() }
            fixture.start()
            val operation = CanvasOperation("remote-add", 0, CanvasCommand.Add(replicatedNote()))
            fixture.bridge.receive("guest-endpoint", CanvasOperationRequest("room", CanvasDocumentCodec.encodeOperation(operation), true))
            runCurrent()
            assertTrue(fixture.packets.none { it is CanvasOperationAckResponse })
            assertTrue(
                fixture.bridge.state.value.document.elements
                    .isEmpty(),
            )
            gate.complete(Unit)
            runCurrent()
            val acknowledgement = fixture.packets.filterIsInstance<CanvasOperationAckResponse>().single()
            assertNull(acknowledgement.error)
            assertEquals(1L, acknowledgement.revision)
            assertEquals(
                "guest",
                fixture.bridge.state.value.document.elements
                    .single()
                    .authorId,
            )
        }

    @Test
    fun `malformed future generation produces a correlated rejection without terminating the queue`() =
        runTest {
            val fixture = ReplicatedBridgeFixture(backgroundScope) {}
            fixture.start()
            val invalid = CanvasOperation("invalid-generation", 100, CanvasCommand.Add(replicatedNote()))
            fixture.bridge.receive("guest-endpoint", CanvasOperationRequest("room", CanvasDocumentCodec.encodeOperation(invalid), true))
            runCurrent()
            val rejection = fixture.packets.filterIsInstance<CanvasOperationAckResponse>().single()
            assertNotNull(rejection.error)
            assertEquals(0L, rejection.generation)
            assertEquals(100L, rejection.requestGeneration)
            val pending = fixture.bridge.beginConfirmed(CanvasCommand.Add(replicatedNote()))
            runCurrent()
            assertTrue(pending.receipt.await().accepted)
        }

    @Test
    fun `membership drain pauses new intentions without rejecting work already waiting for votes`() =
        runTest {
            val gate = CompletableDeferred<Unit>()
            val fixture = ReplicatedBridgeFixture(backgroundScope) { gate.await() }
            fixture.start()
            fixture.bridge.submit(CanvasCommand.Add(replicatedNote()))
            runCurrent()
            val drained = async { fixture.bridge.pauseRecoveryAndDrain() }
            runCurrent()
            assertFalse(drained.isCompleted)
            assertFalse(fixture.bridge.state.value.ready)
            gate.complete(Unit)
            runCurrent()
            drained.await()
            assertEquals(1, fixture.bridge.state.value.document.elements.size)
            assertFalse(fixture.bridge.state.value.ready)
            fixture.bridge.resumeRecovery()
            assertTrue(fixture.bridge.state.value.ready)
        }

    @Test
    fun `a retired session cannot publish a late staged value into its replacement`() =
        runTest {
            val gate = CompletableDeferred<Unit>()
            val fixture = ReplicatedBridgeFixture(backgroundScope) { gate.await() }
            fixture.start()
            val pending = fixture.bridge.beginConfirmed(CanvasCommand.Add(replicatedNote()))
            runCurrent()
            fixture.bridge.end()
            fixture.start("replacement")
            gate.complete(Unit)
            runCurrent()
            assertTrue(pending.receipt.isCancelled)
            assertEquals("replacement", fixture.bridge.state.value.document.id)
            assertTrue(
                fixture.bridge.state.value.document.elements
                    .isEmpty(),
            )
            assertTrue(fixture.packets.none { it is CanvasDeltaResponse })
        }
}

private class ReplicatedBridgeFixture(
    scope: CoroutineScope,
    replicate: suspend (CanvasReplicatedEdit) -> Unit,
) {
    val packets = mutableListOf<CanvasWireMessage>()
    val bridge = CanvasRoomBridge(scope, { _, packet -> packets += packet }, nowMillis = { 1_000L })

    init {
        bridge.configureCommitReplication(replicate)
    }

    suspend fun start(id: String = "room") {
        bridge.configureHost(id, Participant("host", "Host"), mapOf("guest-endpoint" to Participant("guest", "Guest")), CanvasDocument(id))
        bridge.resumeRecovery()
    }
}

private fun replicatedNote(): CanvasElement =
    CanvasElement("note", "forged-author", CanvasBounds(0.0, 0.0, 120.0, 80.0), CanvasContent.Note("Shared intention"))
