package com.kotlinfoundation.koko.data.source.nearby

import com.kotlinfoundation.koko.data.source.local.canvas.CanvasDocumentCodec
import com.kotlinfoundation.koko.domain.model.canvas.CanvasBounds
import com.kotlinfoundation.koko.domain.model.canvas.CanvasCommand
import com.kotlinfoundation.koko.domain.model.canvas.CanvasContent
import com.kotlinfoundation.koko.domain.model.canvas.CanvasElement
import com.kotlinfoundation.koko.domain.model.canvas.CanvasInkNib
import com.kotlinfoundation.koko.domain.model.canvas.CanvasOperation
import com.kotlinfoundation.koko.domain.model.canvas.CanvasPoint
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFails
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class CompactInkOperationPacketTest {
    private val activity = "1de26ad0-a5e8-40dd-9eb3-0b8420c595cf"
    private val operationId = "71e38914-a62b-4f7f-a2b0-3c34ea18bbee"
    private val author = "bfe16efe-644c-4f4f-8fb7-ebba2a67150b"
    private val scope = CanvasSubmittedInkScope(activity, author, "beef".repeat(8), generation = 9)

    @Test
    fun fullPrecisionAddsRoundTripThroughTheNormalPacketWithEveryNibAndTransform() {
        val points = List(213) { CanvasPoint(it / 213.0, ((it * 79) % 213) / 213.0) } + CanvasPoint(-0.0, 0.12345678912345678)
        for (nib in CanvasInkNib.entries) {
            val packet = ink(points, nib, listOf(1, 100)).copy(requestAck = true)
            val raw = NearbyProtocol.encode(packet)
            assertTrue(CompactInkOperationPacket.matches(raw))
            val wire = NearbyWireCompression.encode(raw)
            val legacy = packet.copy(compactInk = false)
            val legacyBytes = NearbyWireCompression.encode(NearbyProtocol.encode(legacy)).size
            assertTrue(wire.size + NearbyFramer.PREFERRED_CHUNK_BYTES <= legacyBytes, "Expected at least one frame of savings.")
            assertEquals(legacy, NearbyProtocol.decode(wire))
        }
    }

    @Test
    fun boundedDisplayOutlinesAndWithdrawalsUseOneFrameAndRetainTheirExactScope() {
        val packet =
            ink(
                List(16) { CanvasPoint(it / 1_000.0, (1_000 - it) / 1_000.0) },
                CanvasInkNib.FOUNTAIN_PEN,
            ).copy(submittedInk = scope)
        for (origin in listOf(false, true)) {
            val scoped = packet.copy(submittedInk = scope.copy(origin = origin))
            val withdrawal = packet.copy(operation = operationId, submittedInk = scope.copy(origin = origin, withdrawn = true))
            for (message in listOf(scoped, withdrawal)) {
                val raw = NearbyProtocol.encode(message)
                assertTrue(CompactInkOperationPacket.matches(raw))
                assertTrue(raw.size <= NearbyFramer.PREFERRED_CHUNK_BYTES, "Expected a single native frame, got ${raw.size} bytes.")
                assertEquals(message.copy(compactInk = false), NearbyProtocol.decode(raw))
            }
        }
    }

    @Test
    fun unnegotiatedAndNonInkOperationsUseJsonAndMalformedBinaryIsRejected() {
        val packet = ink(listOf(CanvasPoint(0.1234, 0.91234)), CanvasInkNib.PEN)
        val legacy = packet.copy(compactInk = false)
        val other = packet.copy(operation = CanvasDocumentCodec.encodeOperation(CanvasOperation(operationId, 9, CanvasCommand.Clear)))
        for (message in listOf(legacy, other)) {
            val bytes = NearbyProtocol.encode(message)
            assertFalse(CompactInkOperationPacket.matches(bytes))
            assertEquals(message.copy(compactInk = false), NearbyProtocol.decode(bytes))
        }
        val raw = NearbyProtocol.encode(packet)
        listOf(raw + 1.toByte(), raw.copyOf(raw.size - 1), raw.copyOf().also { it[2] = 4 }).forEach {
            assertFails { NearbyProtocol.decode(it) }
        }
    }

    private fun ink(
        points: List<CanvasPoint>,
        nib: CanvasInkNib,
        breaks: List<Int> = emptyList(),
    ): CanvasOperationRequest {
        val element =
            CanvasElement(
                "68465ee6-a42d-4b88-8810-b25d856781a2",
                author,
                CanvasBounds(-13.25, 32.5, 617.1, 172.3),
                CanvasContent.Ink(points, 0xF4CC55AB, 2.13145678, nib, breaks),
                rotationDegrees = 24.5432,
                zIndex = 11,
                version = 2,
                groupId = "existing-group",
            )
        val edit = CanvasOperation(operationId, 9, CanvasCommand.Add(element))
        return CanvasOperationRequest(activity, CanvasDocumentCodec.encodeOperation(edit), compactInk = true)
    }
}
