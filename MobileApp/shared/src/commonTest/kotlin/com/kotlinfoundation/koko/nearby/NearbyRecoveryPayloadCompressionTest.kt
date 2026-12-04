package com.kotlinfoundation.koko.nearby

import com.kotlinfoundation.koko.data.repository.NearbyCrashRecoveryParts
import com.kotlinfoundation.koko.data.repository.RECOVERY_PART_BYTES
import com.kotlinfoundation.koko.data.source.local.canvas.CanvasDocumentCodec
import com.kotlinfoundation.koko.data.source.nearby.NEARBY_COMPRESSION_ERROR
import com.kotlinfoundation.koko.data.source.nearby.NearbyWireCompression
import com.kotlinfoundation.koko.data.source.nearby.RecoveryPart
import com.kotlinfoundation.koko.data.source.remote.drawing.DrawingProtocol
import com.kotlinfoundation.koko.domain.model.CanvasRecoveryLimits
import com.kotlinfoundation.koko.domain.model.canvas.CanvasBounds
import com.kotlinfoundation.koko.domain.model.canvas.CanvasContent
import com.kotlinfoundation.koko.domain.model.canvas.CanvasDocument
import com.kotlinfoundation.koko.domain.model.canvas.CanvasElement
import com.kotlinfoundation.koko.domain.model.canvas.CanvasPoint
import com.kotlinfoundation.koko.util.canvas.canvasSha256
import kotlin.io.encoding.Base64
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFails
import kotlin.test.assertFailsWith
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** Recovery pages carry compressed bytes but authenticate the original bounded UTF-8 checkpoint. */
class NearbyRecoveryPayloadCompressionTest {
    @Test
    fun `whole checkpoint compression preserves exact full precision canvas geometry`() {
        val points =
            List(1_024) { index ->
                CanvasPoint(index / 1_023.0, 0.12345678901234567 + index * 0.00012345678901234)
            } + listOf(CanvasPoint(-0.0, 2.2250738585072014E-308))
        val document =
            CanvasDocument(
                "precise-recovery-board",
                elements =
                    listOf(
                        CanvasElement(
                            "pencil-curve",
                            "artist",
                            CanvasBounds(0.0, 0.0, 500.0, 400.0),
                            CanvasContent.Ink(points, 0xFFA6EFC2, 3.0),
                        ),
                    ),
            )
        val encoded = CanvasDocumentCodec.encode(document)
        val raw = encoded.encodeToByteArray()
        val wire = NearbyWireCompression.encode(raw, CanvasRecoveryLimits.MAX_VALUE_BYTES)
        assertTrue(wire.size < raw.size)
        val incoming = NearbyCrashRecoveryParts(raw.size, canvasSha256(raw))

        val restored = assemble(incoming, pages(wire, canvasSha256(raw)).reversed())

        assertEquals(encoded, restored)
        assertContentEquals(raw, restored.encodeToByteArray())
        assertEquals(document, CanvasDocumentCodec.decode(restored))
    }

    @Test
    fun `a fetch with unknown raw size accepts a checkpoint larger than the ordinary message cap`() {
        val encoded = "{\"precise\":0.12345678901234567,\"text\":\"星🌌\"}\n".repeat(8_000)
        val raw = encoded.encodeToByteArray()
        assertTrue(raw.size > DrawingProtocol.MAX_FRAME_BYTES)
        val wire = NearbyWireCompression.encode(raw, CanvasRecoveryLimits.MAX_VALUE_BYTES)
        assertFailsWith<IllegalArgumentException> { NearbyWireCompression.decode(wire) }
        val incoming = NearbyCrashRecoveryParts(null, canvasSha256(raw))

        assertEquals(encoded, assemble(incoming, pages(wire, canvasSha256(raw))))
    }

    @Test
    fun `raw uncompressed pages remain compatible with strict checkpoint assembly`() {
        var state = 0x243F6A88
        val encoded =
            buildString {
                repeat(RECOVERY_PART_BYTES * 3 + 17) {
                    state = state xor (state shl 13)
                    state = state xor (state ushr 17)
                    state = state xor (state shl 5)
                    append((32 + (state ushr 1) % 95).toChar())
                }
            }
        val raw = encoded.encodeToByteArray()
        val incoming = NearbyCrashRecoveryParts(raw.size, canvasSha256(raw))

        assertEquals(encoded, assemble(incoming, pages(raw, canvasSha256(raw))))
    }

    @Test
    fun `unique out of order pages advance progress while identical duplicates do not`() {
        val encoded = "private-checkpoint-data-".repeat(400)
        val raw = encoded.encodeToByteArray()
        val parts = pages(raw, canvasSha256(raw))
        val incoming = NearbyCrashRecoveryParts(raw.size, canvasSha256(raw))
        val first = parts.last()

        assertNull(incoming.accept(first))
        assertEquals(1, incoming.receivedParts)
        repeat(3) { assertNull(incoming.accept(first)) }
        assertEquals(1, incoming.receivedParts)
        parts.dropLast(1).dropLast(1).forEach { part -> assertNull(incoming.accept(part)) }
        assertEquals(encoded, incoming.accept(parts[parts.lastIndex - 1]))
        assertEquals(parts.size, incoming.receivedParts)
    }

    @Test
    fun `a conflicting duplicate or changed wire size cannot advance page progress`() {
        val raw = "checkpoint-".repeat(600).encodeToByteArray()
        val first = pages(raw, canvasSha256(raw)).first()
        val incoming = NearbyCrashRecoveryParts(raw.size, canvasSha256(raw))
        assertNull(incoming.accept(first))
        val conflicting = Base64.decode(first.data).apply { this[0] = (this[0].toInt() xor 1).toByte() }

        assertFailsWith<IllegalArgumentException> { incoming.accept(first.copy(data = Base64.encode(conflicting))) }
        assertFailsWith<IllegalArgumentException> { incoming.accept(first.copy(total = first.total - 1)) }
        assertEquals(1, incoming.receivedParts)
        assertEquals(raw.decodeToString(), assemble(incoming, pages(raw, canvasSha256(raw)).drop(1)))
    }

    @Test
    fun `checkpoint authentication uses the raw digest rather than the compressed wire digest`() {
        val raw = "raw-authenticated-checkpoint".repeat(300).encodeToByteArray()
        val wire = NearbyWireCompression.encode(raw, CanvasRecoveryLimits.MAX_VALUE_BYTES)
        assertTrue(wire.size < raw.size)
        val wireDigest = canvasSha256(wire)
        val wrong = NearbyCrashRecoveryParts(raw.size, wireDigest)

        val failure = assertFailsWith<IllegalArgumentException> { assemble(wrong, pages(wire, wireDigest)) }

        assertEquals("The recovery checkpoint digest does not match.", failure.message)
    }

    @Test
    fun `a known raw size must match the decoded checkpoint exactly`() {
        val raw = "declared-checkpoint-size-".repeat(300).encodeToByteArray()
        val wire = NearbyWireCompression.encode(raw, CanvasRecoveryLimits.MAX_VALUE_BYTES)
        val digest = canvasSha256(raw)

        listOf(raw.size - 1, raw.size + 1).forEach { declared ->
            val incoming = NearbyCrashRecoveryParts(declared, digest)
            assertFailsWith<IllegalArgumentException> { assemble(incoming, pages(wire, digest)) }
        }
    }

    @Test
    fun `corrupted compressed payloads are rejected before they become a checkpoint`() {
        val raw = "checkpoint-content-".repeat(300).encodeToByteArray()
        val corrupt =
            NearbyWireCompression.encode(raw, CanvasRecoveryLimits.MAX_VALUE_BYTES).copyOf().apply {
                this[lastIndex] = (last().toInt() xor 1).toByte()
            }
        val incoming = NearbyCrashRecoveryParts(raw.size, canvasSha256(raw))

        val failure = assertFailsWith<IllegalArgumentException> { assemble(incoming, pages(corrupt, canvasSha256(raw))) }

        assertEquals(NEARBY_COMPRESSION_ERROR, failure.message)
    }

    @Test
    fun `a forged expansion length cannot exceed a known checkpoint or the recovery maximum`() {
        val compressed = Base64.decode("eJzzKE1JyUm1UkitSEwuUUiqLEkt1uPyGBUcTIIAxJGRUQ==")
        val digest = canvasSha256("Huddle: exact bytes.\n".repeat(20).encodeToByteArray())
        listOf(128 to 420, null to (CanvasRecoveryLimits.MAX_VALUE_BYTES + 1)).forEach { (maximum, claimed) ->
            val incoming = NearbyCrashRecoveryParts(maximum, digest)
            val failure =
                assertFailsWith<IllegalArgumentException> {
                    assemble(incoming, pages(envelope(compressed, claimed), digest))
                }
            assertEquals(NEARBY_COMPRESSION_ERROR, failure.message)
        }
    }

    @Test
    fun `a high expansion stream cannot write beyond its smaller declared raw budget`() {
        val bomb =
            Base64.decode(
                "eJztwYEAAAAAgCC2/aUWqQoAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAABqHocD0A==",
            )
        val expected = ByteArray(128) { 'A'.code.toByte() }
        val digest = canvasSha256(expected)
        val incoming = NearbyCrashRecoveryParts(expected.size, digest)

        val failure = assertFailsWith<IllegalArgumentException> { assemble(incoming, pages(envelope(bomb, expected.size), digest)) }

        assertEquals(NEARBY_COMPRESSION_ERROR, failure.message)
    }

    @Test
    fun `wire and raw size bounds are enforced before accepting any page progress`() {
        val digest = canvasSha256("checkpoint".encodeToByteArray())
        listOf(0, -1, CanvasRecoveryLimits.MAX_VALUE_BYTES + 1).forEach { rawSize ->
            assertFailsWith<IllegalArgumentException> { NearbyCrashRecoveryParts(rawSize, digest) }
        }
        val incoming = NearbyCrashRecoveryParts(null, digest)
        listOf(0, -1, CanvasRecoveryLimits.MAX_VALUE_BYTES + 1, Int.MAX_VALUE).forEach { wireSize ->
            val page = RecoveryPart("group", "request", 0, wireSize, digest, Base64.encode(byteArrayOf(1)))
            assertFailsWith<IllegalArgumentException> { incoming.accept(page) }
            assertEquals(0, incoming.receivedParts)
        }
    }

    @Test
    fun `matching raw bytes and digest still require valid UTF8 text`() {
        val invalidUtf8 = byteArrayOf(0xC0.toByte(), 0xAF.toByte())
        val digest = canvasSha256(invalidUtf8)
        val incoming = NearbyCrashRecoveryParts(invalidUtf8.size, digest)

        assertFails { assemble(incoming, pages(invalidUtf8, digest)) }
    }

    private fun assemble(
        incoming: NearbyCrashRecoveryParts,
        pages: List<RecoveryPart>,
    ): String {
        var complete: String? = null
        pages.forEach { page -> incoming.accept(page)?.let { complete = it } }
        return requireNotNull(complete)
    }

    private fun pages(
        wire: ByteArray,
        rawDigest: String,
    ): List<RecoveryPart> =
        wire.indices.step(RECOVERY_PART_BYTES).mapIndexed { index, offset ->
            RecoveryPart(
                "group",
                "request",
                index,
                wire.size,
                rawDigest,
                Base64.encode(wire, offset, minOf(offset + RECOVERY_PART_BYTES, wire.size)),
            )
        }

    private fun envelope(
        compressed: ByteArray,
        rawBytes: Int,
    ): ByteArray =
        byteArrayOf(0x48, 0x44, 0x5A, 1) +
            ByteArray(Int.SIZE_BYTES) { index ->
                (rawBytes ushr ((3 - index) * 8)).toByte()
            } + compressed
}
