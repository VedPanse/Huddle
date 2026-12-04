package com.kotlinfoundation.koko.data.source.nearby

import java.util.zip.DataFormatException
import java.util.zip.Deflater
import java.util.zip.Inflater

internal actual fun compressNearbyWireBytes(raw: ByteArray): ByteArray? {
    val deflater = Deflater(Deflater.BEST_SPEED)
    try {
        deflater.setInput(raw)
        deflater.finish()
        val output = ByteArray(raw.size)
        var written = 0
        while (!deflater.finished() && written < output.size) {
            val count = deflater.deflate(output, written, output.size - written)
            if (count == 0) return null
            written += count
        }
        return if (deflater.finished()) output.copyOf(written) else null
    } finally {
        deflater.end()
    }
}

internal actual fun decompressNearbyWireBytes(
    compressed: ByteArray,
    expectedBytes: Int,
): ByteArray {
    val inflater = Inflater()
    try {
        inflater.setInput(compressed)
        val output = ByteArray(expectedBytes + 1)
        var written = 0
        while (!inflater.finished() && written < output.size) {
            val count = inflater.inflate(output, written, output.size - written)
            written += count
            require(count > 0 || inflater.finished()) { NEARBY_COMPRESSION_ERROR }
        }
        require(inflater.finished() && inflater.remaining == 0 && written == expectedBytes) { NEARBY_COMPRESSION_ERROR }
        return output.copyOf(expectedBytes)
    } catch (_: DataFormatException) {
        throw IllegalArgumentException(NEARBY_COMPRESSION_ERROR)
    } finally {
        inflater.end()
    }
}
