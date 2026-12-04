package com.kotlinfoundation.koko.data.source.nearby

import com.kotlinfoundation.koko.data.source.remote.drawing.DrawingProtocol
import com.kotlinfoundation.koko.domain.model.CanvasRecoveryLimits

/** Lossless, bounded zlib envelopes; ordinary JSON retains its existing representation. */
internal object NearbyWireCompression {
    private val prefix = byteArrayOf(0x48, 0x44, 0x5A)

    fun encode(
        raw: ByteArray,
        maximumBytes: Int = DrawingProtocol.MAX_FRAME_BYTES,
    ): ByteArray {
        require(maximumBytes in 1..CanvasRecoveryLimits.MAX_VALUE_BYTES && raw.size in 1..maximumBytes) { NEARBY_COMPRESSION_ERROR }
        val compressed = if (raw.size < MINIMUM_INPUT_BYTES) null else compressNearbyWireBytes(raw)
        return if (compressed == null || compressed.size + HEADER_BYTES >= raw.size) raw else compressedEnvelope(raw, compressed)
    }

    private fun compressedEnvelope(
        raw: ByteArray,
        compressed: ByteArray,
    ): ByteArray =
        ByteArray(HEADER_BYTES + compressed.size).apply {
            prefix.copyInto(this)
            this[VERSION_OFFSET] = VERSION
            repeat(Int.SIZE_BYTES) { index ->
                this[LENGTH_OFFSET + index] =
                    (raw.size ushr ((Int.SIZE_BYTES - 1 - index) * Byte.SIZE_BITS)).toByte()
            }
            compressed.copyInto(this, HEADER_BYTES)
        }

    fun decode(
        wire: ByteArray,
        maximumBytes: Int = DrawingProtocol.MAX_FRAME_BYTES,
    ): ByteArray {
        require(maximumBytes in 1..CanvasRecoveryLimits.MAX_VALUE_BYTES && wire.size in 1..maximumBytes) { NEARBY_COMPRESSION_ERROR }
        if (wire.size < prefix.size || prefix.indices.any { wire[it] != prefix[it] }) return wire
        require(wire.size > HEADER_BYTES && wire[VERSION_OFFSET] == VERSION) { NEARBY_COMPRESSION_ERROR }
        var originalBytes = 0
        repeat(Int.SIZE_BYTES) { index ->
            originalBytes =
                (originalBytes shl Byte.SIZE_BITS) or (wire[LENGTH_OFFSET + index].toInt() and UByte.MAX_VALUE.toInt())
        }
        require(originalBytes in 1..maximumBytes) { NEARBY_COMPRESSION_ERROR }
        return decompressNearbyWireBytes(wire.copyOfRange(HEADER_BYTES, wire.size), originalBytes)
    }

    private const val MINIMUM_INPUT_BYTES = 256
    private const val VERSION_OFFSET = 3
    private const val LENGTH_OFFSET = 4
    private const val HEADER_BYTES = 8
    private const val VERSION: Byte = 1
}

internal const val NEARBY_COMPRESSION_ERROR = "Invalid compressed nearby message."

/** Returns null when a fixed raw-sized destination cannot hold a useful compressed representation. */
internal expect fun compressNearbyWireBytes(raw: ByteArray): ByteArray?

/** Inflates one complete stream into at most [expectedBytes] + 1 bytes and requires exact input consumption. */
internal expect fun decompressNearbyWireBytes(
    compressed: ByteArray,
    expectedBytes: Int,
): ByteArray
