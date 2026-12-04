package com.kotlinfoundation.koko.data.source.nearby

import com.kotlinfoundation.koko.data.source.remote.drawing.DrawingProtocol
import kotlin.io.encoding.Base64
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

class NearbyWireCompressionTest {
    @Test
    fun `small and ordinary uncompressed JSON retain their wire representation`() {
        val message = """{"type":"profile_ping","nonce":"hello"}""".encodeToByteArray()
        assertContentEquals(message, NearbyWireCompression.encode(message))
        assertContentEquals(message, NearbyWireCompression.decode(message))
        val belowThreshold = ByteArray(255) { 'x'.code.toByte() }
        assertContentEquals(belowThreshold, NearbyWireCompression.encode(belowThreshold))
    }

    @Test
    fun `compression preserves UTF8 and exact full precision geometry bytes`() {
        val point = """{"point":[0.12345678901234567,-0.0,2.2250738585072014E-308],"text":"星🌌"}"""
        val original = List(64) { point }.joinToString(",", "[", "]").encodeToByteArray()
        val wire = NearbyWireCompression.encode(original)
        assertTrue(wire.size < original.size)
        assertContentEquals(original, NearbyWireCompression.decode(wire))
    }

    @Test
    fun `a known independent zlib stream decodes with its declared length`() {
        val original = "Huddle: exact bytes.\n".repeat(20).encodeToByteArray()
        assertEquals(420, original.size)
        assertContentEquals(original, NearbyWireCompression.decode(envelope(knownStream(), original.size)))
    }

    @Test
    fun `incompressible input stays raw instead of growing the transport payload`() {
        var state = 0x243F6A88
        val original =
            ByteArray(16 * 1024) {
                state = state xor (state shl 13)
                state = state xor (state ushr 17)
                state = state xor (state shl 5)
                state.toByte()
            }
        assertContentEquals(original, NearbyWireCompression.encode(original))
        assertContentEquals(original, NearbyWireCompression.decode(original))
    }

    @Test
    fun `the maximum legal decoded frame still round trips exactly`() {
        val original = ByteArray(DrawingProtocol.MAX_FRAME_BYTES) { (it % 251).toByte() }
        assertContentEquals(original, NearbyWireCompression.decode(NearbyWireCompression.encode(original)))
    }

    @Test
    fun `empty and oversized raw frames are rejected before codec work`() {
        val oversized = ByteArray(DrawingProtocol.MAX_FRAME_BYTES + 1)
        listOf(byteArrayOf(), oversized).forEach { bytes ->
            assertInvalid { NearbyWireCompression.encode(bytes) }
            assertInvalid { NearbyWireCompression.decode(bytes) }
        }
    }

    @Test
    fun `invalid versions and truncated envelopes never reach inflation`() {
        val valid = envelope(knownStream(), 420)
        listOf(valid.copyOf(3), valid.copyOf(4), valid.copyOf(7), valid.copyOf(8)).forEach { truncated ->
            assertInvalid { NearbyWireCompression.decode(truncated) }
        }
        val unsupported = valid.copyOf().apply { this[3] = 2 }
        assertInvalid { NearbyWireCompression.decode(unsupported) }
    }

    @Test
    fun `declared expansion budgets must be positive and bounded before allocation`() {
        listOf(0, -1, Int.MAX_VALUE, DrawingProtocol.MAX_FRAME_BYTES + 1).forEach { declared ->
            assertInvalid { NearbyWireCompression.decode(envelope(knownStream(), declared)) }
        }
    }

    @Test
    fun `truncated corrupted and non-zlib streams are rejected without payload details`() {
        val valid = knownStream()
        val corrupt = valid.copyOf().apply { this[lastIndex] = (last().toInt() xor 1).toByte() }
        listOf(valid.copyOf(valid.size - 1), corrupt, "private-canvas-content".encodeToByteArray()).forEach { bytes ->
            assertInvalid { NearbyWireCompression.decode(envelope(bytes, 420)) }
        }
    }

    @Test
    fun `trailing bytes and concatenated streams cannot be silently accepted`() {
        val valid = knownStream()
        listOf(valid + byteArrayOf(0), valid + valid).forEach { bytes ->
            assertInvalid { NearbyWireCompression.decode(envelope(bytes, 420)) }
        }
    }

    @Test
    fun `declared lengths must match actual output in both directions`() {
        listOf(419, 421).forEach { declared ->
            assertInvalid { NearbyWireCompression.decode(envelope(knownStream(), declared)) }
        }
    }

    @Test
    fun `a highly expanding stream stops at the declared output budget`() {
        // Independent zlib fixture: 65,536 ASCII A bytes, advertised maliciously as only 128 bytes.
        val bomb =
            Base64.decode(
                "eJztwYEAAAAAgCC2/aUWqQoAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAABqHocD0A==",
            )
        assertInvalid { NearbyWireCompression.decode(envelope(bomb, 128)) }
    }

    private fun knownStream() = Base64.decode("eJzzKE1JyUm1UkitSEwuUUiqLEkt1uPyGBUcTIIAxJGRUQ==")

    private fun envelope(
        compressed: ByteArray,
        originalBytes: Int,
    ): ByteArray =
        byteArrayOf(0x48, 0x44, 0x5A, 1) +
            ByteArray(Int.SIZE_BYTES) { index ->
                (originalBytes ushr ((3 - index) * 8)).toByte()
            } + compressed

    private fun assertInvalid(action: () -> Unit) {
        val failure = assertFailsWith<IllegalArgumentException>(block = action)
        assertEquals(NEARBY_COMPRESSION_ERROR, failure.message)
    }
}
