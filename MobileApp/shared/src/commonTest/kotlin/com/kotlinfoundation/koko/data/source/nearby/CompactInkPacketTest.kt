package com.kotlinfoundation.koko.data.source.nearby

import com.kotlinfoundation.koko.domain.model.canvas.CanvasBounds
import com.kotlinfoundation.koko.domain.model.canvas.CanvasContent
import com.kotlinfoundation.koko.domain.model.canvas.CanvasElement
import com.kotlinfoundation.koko.domain.model.canvas.CanvasInkNib
import com.kotlinfoundation.koko.domain.model.canvas.CanvasPoint
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFails
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

class CompactInkPacketTest {
    private val room = "f914c687-e909-401c-abc2-7945612b7fe1"
    private val documentId = "89cdba26-2104-4ada-8034-6042857fc989"
    private val strokeId = "95431512-eb82-45d6-af61-74051189ee54"
    private val actor = "76e6607d-ef45-43c6-8083-7fead9eb5492"
    private val scope = CanvasInkScope(documentId, 1, "b188ec234fa2429d91cdf66b3c4aa679", "199a5d935ef14ab5aff6849b34b89c91", 12)
    private val ink = CanvasInkEnvelope(scope, strokeId, 99, 3333, "update")
    private val element =
        CanvasElement(
            strokeId,
            actor,
            CanvasBounds(-123.456789, 321.987654, 812.3456789, 456.7891234),
            CanvasContent.Ink(List(48) { CanvasPoint(it / 47.0, 1 - it / 47.0) }, 0x55A9F4C5, 12.3456789, CanvasInkNib.BRUSH),
            rotationDegrees = 31.25,
            zIndex = 198,
            version = 3,
            groupId = "group-id",
        )
    private val geometry = assertNotNull(CanvasInkPreviewCodec.encode(element, documentId))

    @Test
    fun scopedRequestsAndGameRelaysRoundTripInOnePhysicalFrame() {
        val request = CanvasPreviewRequest(room, geometry, documentId, ink)
        val relay = CanvasPreviewResponse(room, actor, geometry, documentId, ink)
        for (packet in listOf(request, relay)) {
            val raw = NearbyProtocol.encode(packet)
            assertTrue(CompactInkPacket.matches(raw))
            val wire = NearbyWireCompression.encode(raw)
            val frames = NearbyFramer().split(wire, NearbyFramer.PREFERRED_CHUNK_BYTES)
            assertTrue(frames.single().size <= 512)
            assertEquals(packet, NearbyProtocol.decode(requireNotNull(NearbyFramer().accept("source", frames.single()))))
        }
    }

    @Test
    fun terminalFencesRemainGeometryFreeAndExact() {
        for (phase in listOf("finished", "cancelled")) {
            val packet = CanvasPreviewRequest(room, null, ink = ink.copy(phase = phase, sequence = Long.MAX_VALUE))
            val bytes = NearbyProtocol.encode(packet)
            assertTrue(CompactInkPacket.matches(bytes))
            assertEquals(packet, NearbyProtocol.decode(bytes))
            assertFails { NearbyProtocol.decode(bytes + 0.toByte()) }
        }
    }

    @Test
    fun malformedCompactPacketsCannotExpandThePointBudgetOrTruncateTheScope() {
        val packet = assertNotNull(CompactInkPacket.encode(CanvasPreviewRequest(room, geometry, ink = ink)))
        for (length in 1 until packet.size) assertFails { NearbyProtocol.decode(packet.copyOf(length)) }
        // The count immediately precedes the 16 xy pairs, each made of two 16-bit coordinates.
        packet[packet.size - 16 * 4 - 1] = 17
        assertFails { NearbyProtocol.decode(packet) }
        assertFails { NearbyProtocol.decode(packet.copyOf(485)) }
    }

    @Test
    fun unusuallyLongIdentifiersKeepTheExistingWireRepresentation() {
        val legacy =
            CanvasPreviewRequest("a".repeat(128), geometry, "b".repeat(128), ink.copy(scope = scope.copy(authorityToken = "c".repeat(128))))
        val bytes = NearbyProtocol.encode(legacy)
        assertFalse(CompactInkPacket.matches(bytes))
        assertEquals(legacy, NearbyProtocol.decode(bytes))
    }
}
