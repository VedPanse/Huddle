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
import com.kotlinfoundation.koko.domain.model.drawing.Participant
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class CanvasOperationAcknowledgementTest {
    @Test
    fun `the host confirms canonical acceptance and derives the actor from the admitted endpoint`() =
        runTest {
            val network = BridgeNetwork(this)
            network.start()
            val operation = add("confirmed")
            network.host.receive(
                "alice",
                CanvasOperationRequest("activity", CanvasDocumentCodec.encodeOperation(operation), requestAck = true),
            )
            network.deliver()
            val receipt = network.sent.mapNotNull { it.packet as? CanvasOperationAckResponse }.single()
            assertEquals(operation.id, receipt.operationId)
            assertEquals(network.host.state.value.document.revision, receipt.revision)
            assertNull(receipt.error)
            assertEquals(
                "alice",
                network.host.state.value.document.elements
                    .single()
                    .authorId,
            )
        }

    @Test
    fun `rejected stale edits return a correlated error instead of a false acceptance`() =
        runTest {
            val network = BridgeNetwork(this)
            network.start()
            val operation = add("stale").copy(generation = 2)
            network.host.receive(
                "alice",
                CanvasOperationRequest("activity", CanvasDocumentCodec.encodeOperation(operation), requestAck = true),
            )
            network.deliver()
            val receipt = network.sent.mapNotNull { it.packet as? CanvasOperationAckResponse }.single()
            assertEquals(2L, receipt.requestGeneration)
            assertEquals(0L, receipt.generation)
            assertTrue(!receipt.error.isNullOrBlank())
            assertTrue(
                network.host.state.value.document.elements
                    .isEmpty(),
            )
        }

    @Test
    fun `untracked gestures send no receipts and another guest cannot forge host confirmation`() =
        runTest {
            val network = BridgeNetwork(this)
            network.start()
            network.host.receive("alice", CanvasOperationRequest("activity", CanvasDocumentCodec.encodeOperation(add("normal"))))
            network.deliver()
            assertFalse(network.sent.any { it.packet is CanvasOperationAckResponse })
            assertFailsWith<IllegalArgumentException> {
                network.alice.receive("bob", CanvasOperationAckResponse("activity", "normal", 0, 1))
            }
        }

    @Test
    fun `a failed relay after commit cannot turn accepted work into a rejection receipt`() =
        runTest {
            val sent = mutableListOf<Pair<String, CanvasWireMessage>>()
            val host =
                CanvasRoomBridge(
                    backgroundScope,
                    { endpoint, packet ->
                        if (endpoint == "bob" && packet is CanvasDeltaResponse) error("The other recipient disconnected.")
                        sent += endpoint to packet
                    },
                )
            host.configureHost(
                "activity",
                Participant("host", "Host"),
                mapOf(
                    "alice" to Participant("alice", "Alice"),
                    "bob" to Participant("bob", "Bob"),
                ),
                CanvasDocument("activity"),
            )
            val operation = add("accepted-before-relay")
            host.receive("alice", CanvasOperationRequest("activity", CanvasDocumentCodec.encodeOperation(operation), requestAck = true))
            val receipt = sent.mapNotNull { it.second as? CanvasOperationAckResponse }.single()
            assertNull(receipt.error)
            assertEquals(1L, receipt.revision)
            assertEquals(1, host.state.value.document.elements.size)
        }

    private fun add(id: String): CanvasOperation =
        CanvasOperation(
            id,
            0,
            CanvasCommand.Add(
                CanvasElement("element-$id", "forged-author", CanvasBounds(0.0, 0.0, 200.0, 100.0), CanvasContent.Note("Confirmed work")),
            ),
        )
}
