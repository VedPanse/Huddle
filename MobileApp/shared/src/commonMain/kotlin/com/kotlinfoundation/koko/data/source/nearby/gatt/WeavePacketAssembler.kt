package com.kotlinfoundation.koko.data.source.nearby.gatt

/**
 * Splits opaque Nearby socket records into the existing Weave first/last packets. Counters continue
 * across records in each direction; the connection's initial control packet consumes counter zero.
 * Native write completion and Nearby payload-delivery completion are separate from fragmentation.
 */
internal object WeavePacketFragmenter {
    const val MAX_MESSAGE_BYTES = 64 * 1024

    fun fragment(
        message: ByteArray,
        packetSize: Int = WeavePacketCodec.MIN_PACKET_SIZE,
        initialCounter: Int = 1,
        maxMessageBytes: Int = MAX_MESSAGE_BYTES,
    ): List<ByteArray> {
        WeavePacketCodec.requirePacketSize(packetSize)
        WeavePacketCodec.requireCounter(initialCounter)
        require(maxMessageBytes in 1..MAX_MESSAGE_BYTES) { "Invalid Weave record budget." }
        require(message.size <= maxMessageBytes) { "Weave record exceeds the connection budget." }
        val payloadSize = packetSize - WeavePacketCodec.HEADER_SIZE
        val count = maxOf(1, (message.size + payloadSize - 1) / payloadSize)
        return List(count) { index ->
            val start = index * payloadSize
            val end = minOf(message.size, start + payloadSize)
            WeavePacketCodec.data(
                counter = (initialCounter + index) % WeavePacketCodec.COUNTER_MODULUS,
                first = index == 0,
                last = index == count - 1,
                payload = message.copyOfRange(start, end),
                packetSize = packetSize,
            )
        }
    }
}

/**
 * A bounded, ordered Weave data lane after socket negotiation. Use a new instance on reconnect.
 * A malformed, missing, duplicated or reordered packet closes this lane and discards partial bytes;
 * there is no packet recovery in Weave. Empty fragments are rejected unless the whole record is
 * empty, bounding processing to packets that make progress. The caller owns the deadline and calls [close]
 * on timeout/disconnect. The eight-value counter detects ordering errors, not authenticated replay.
 */
internal class WeavePacketAssembler(
    private val packetSize: Int = WeavePacketCodec.MIN_PACKET_SIZE,
    initialCounter: Int = 1,
    private val maxMessageBytes: Int = WeavePacketFragmenter.MAX_MESSAGE_BYTES,
) {
    private var expectedCounter = initialCounter
    private var buffer: ByteArray? = null
    private var bufferedBytes = 0
    private var closed = false

    init {
        WeavePacketCodec.requirePacketSize(packetSize)
        WeavePacketCodec.requireCounter(initialCounter)
        require(maxMessageBytes in 1..WeavePacketFragmenter.MAX_MESSAGE_BYTES) { "Invalid Weave record budget." }
    }

    /** Returns a complete record only at the last packet; partial records never reach the caller. */
    fun accept(bytes: ByteArray): ByteArray? {
        check(!closed) { "The Weave receive lane is closed." }
        try {
            val packet = WeavePacketCodec.decode(bytes, packetSize)
            require(packet is WeavePacket.Data) { "Expected Weave data after socket negotiation." }
            require(packet.counter == expectedCounter) { "Unexpected Weave packet counter." }
            require(packet.first == (buffer == null)) { "Unexpected Weave first-packet flag." }
            require(packet.payload.isNotEmpty() || (packet.first && packet.last)) { "Weave packet makes no progress." }
            require(packet.payload.size <= maxMessageBytes - bufferedBytes) { "Weave record exceeds the connection budget." }
            val target = buffer ?: ByteArray(maxMessageBytes).also { buffer = it }
            packet.payload.copyInto(target, bufferedBytes)
            bufferedBytes += packet.payload.size
            expectedCounter = (expectedCounter + 1) % WeavePacketCodec.COUNTER_MODULUS
            if (!packet.last) return null
            val message = target.copyOf(bufferedBytes)
            buffer = null
            bufferedBytes = 0
            return message
        } catch (error: IllegalArgumentException) {
            close()
            throw error
        }
    }

    /** Releases incomplete bytes. A closed or failed lane cannot be reused for another connection. */
    fun close() {
        closed = true
        buffer = null
        bufferedBytes = 0
    }
}
