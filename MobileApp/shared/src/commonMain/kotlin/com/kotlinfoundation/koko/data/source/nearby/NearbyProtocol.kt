package com.kotlinfoundation.koko.data.source.nearby

import com.benasher44.uuid.uuid4
import com.kotlinfoundation.koko.data.source.remote.drawing.DrawingProtocol
import com.kotlinfoundation.koko.domain.model.drawing.requireValidDrawingId
import com.kotlinfoundation.koko.domain.model.nearby.NearbyLimits
import kotlin.time.TimeSource

/** Versioned, strictly bounded public-profile and activity envelopes over native bytes. */
object NearbyProtocol {
    private const val ANNOUNCEMENT_PREFIX = "HDL13:"

    fun announcement(profileId: String): ByteArray {
        requireValidDrawingId(profileId)
        return "$ANNOUNCEMENT_PREFIX$profileId".encodeToByteArray().also { require(it.size <= NearbyConfiguration.MAX_ENDPOINT_INFO_BYTES) }
    }

    fun announcedProfileId(bytes: ByteArray): String {
        require(bytes.size in MIN_ANNOUNCEMENT_BYTES..NearbyConfiguration.MAX_ENDPOINT_INFO_BYTES) { "Invalid nearby announcement." }
        val text = bytes.decodeToString(throwOnInvalidSequence = true)
        require(text.startsWith(ANNOUNCEMENT_PREFIX)) { "Unsupported nearby version. Update Huddle on both devices." }
        return text.removePrefix(ANNOUNCEMENT_PREFIX).also(::requireValidDrawingId)
    }

    fun encode(message: NearbyMessage): ByteArray =
        CompactInkPacket.encode(message) ?: CompactInkOperationPacket.encode(message)
            ?: DrawingProtocol.json.encodeToString<NearbyMessage>(message).encodeToByteArray().also {
                require(it.size <= DrawingProtocol.MAX_FRAME_BYTES) { "The nearby message is too large." }
            }

    fun decode(bytes: ByteArray): NearbyMessage {
        require(bytes.size in 1..DrawingProtocol.MAX_FRAME_BYTES) { "Invalid nearby message size." }
        val raw = NearbyWireCompression.decode(bytes)
        return when {
            CompactInkPacket.matches(raw) -> CompactInkPacket.decode(raw)
            CompactInkOperationPacket.matches(raw) -> CompactInkOperationPacket.decode(raw)
            else -> DrawingProtocol.json.decodeFromString<NearbyMessage>(raw.decodeToString(throwOnInvalidSequence = true))
        }
    }
}

/**
 * Bounded framing permits 256 KiB logical messages with independently scheduled 484-byte bodies (512 bytes including framing).
 * Each peer can reserve at most two incomplete transfers; old and duplicate chunks are bounded.
 */
class NearbyFramer(
    private val nowMillis: () -> Long = monotonicClock(),
) {
    private val pending = mutableMapOf<String, MutableMap<String, Transfer>>()
    private val completed = mutableMapOf<String, MutableMap<String, Long>>()
    internal var progressSequence: Long = 0L
        private set

    fun split(
        bytes: ByteArray,
        chunkBytes: Int = CHUNK_BYTES,
    ): List<ByteArray> = outgoing(bytes, chunkBytes).let { transfer -> List(transfer.count, transfer::frame) }

    /** Retains one message and constructs only its current physical frame. */
    internal fun outgoing(
        bytes: ByteArray,
        chunkBytes: Int,
    ): Outgoing = Outgoing(bytes, chunkBytes)

    internal class Outgoing(
        private val bytes: ByteArray,
        val chunkBytes: Int,
    ) {
        private val id =
            uuid4()
                .toString()
                .replace("-", "")
                .chunked(2)
                .map { it.toInt(16).toByte() }
                .toByteArray()
        val count: Int

        init {
            require(bytes.size in 1..DrawingProtocol.MAX_FRAME_BYTES) { "Invalid nearby message size." }
            require(chunkBytes == CHUNK_BYTES || chunkBytes == PREFERRED_CHUNK_BYTES) { "Unsupported nearby frame size." }
            count = (bytes.size + chunkBytes - 1) / chunkBytes
        }

        fun frame(index: Int): ByteArray {
            require(index in 0 until count)
            val offset = index * chunkBytes
            val length = minOf(chunkBytes, bytes.size - offset)
            return header(index, count, bytes.size, length).also { bytes.copyInto(it, HEADER_BYTES, offset, offset + length) }
        }

        /** Negotiated small-frame peers can retire a partial transfer without sending stale document bytes. */
        fun abort(): ByteArray = header(0, 0, 0, 0)

        private fun header(
            index: Int,
            count: Int,
            total: Int,
            length: Int,
        ): ByteArray =
            ByteArray(HEADER_BYTES + length).apply {
                MAGIC.copyInto(this)
                id.copyInto(this, TRANSFER_ID_OFFSET)
                putInt(CHUNK_INDEX_OFFSET, index, SHORT_BYTES)
                putInt(CHUNK_COUNT_OFFSET, count, SHORT_BYTES)
                putInt(TRANSFER_SIZE_OFFSET, total, INTEGER_BYTES)
            }
    }

    fun accept(
        endpointId: String,
        bytes: ByteArray,
    ): ByteArray? {
        expire()
        require(endpointId in pending || endpointId in completed || (pending.keys + completed.keys).size < NearbyLimits.MAX_PEOPLE) {
            "Too many nearby transfer sources."
        }
        require(bytes.size in HEADER_BYTES..NearbyConfiguration.MAX_PAYLOAD_BYTES) { "Invalid nearby frame size." }
        require(MAGIC.indices.all { bytes[it] == MAGIC[it] }) { "Unsupported nearby framing." }
        val frame = readFrame(bytes)
        val id = frame.id
        if (frame.count == 0) {
            require(frame.index == 0 && frame.total == 0 && bytes.size == HEADER_BYTES) { "Invalid nearby transfer cancellation." }
            pending[endpointId]?.let { transfers ->
                transfers.remove(id)
                if (transfers.isEmpty()) pending.remove(endpointId)
            }
            rememberCompleted(endpointId, id)
            return null
        }
        val chunkBytes = frame.chunkBytes(bytes.size)
        return when {
            completed[endpointId]?.containsKey(id) == true -> {
                null
            }

            frame.count == 1 -> {
                // Complete controls reserve no incomplete transfer, even between paged streams.
                rememberCompleted(endpointId, id)
                progressSequence++
                bytes.copyOfRange(HEADER_BYTES, bytes.size)
            }

            else -> {
                assemble(endpointId, bytes, frame, chunkBytes)
            }
        }
    }

    private fun readFrame(bytes: ByteArray): Frame {
        val id =
            bytes.copyOfRange(TRANSFER_ID_OFFSET, CHUNK_INDEX_OFFSET).joinToString("") {
                (it.toInt() and BYTE_MASK).toString(16).padStart(2, '0')
            }
        val index = bytes.readInt(CHUNK_INDEX_OFFSET, SHORT_BYTES)
        val count = bytes.readInt(CHUNK_COUNT_OFFSET, SHORT_BYTES)
        val total = bytes.readInt(TRANSFER_SIZE_OFFSET, INTEGER_BYTES)
        return Frame(id, index, count, total)
    }

    private data class Frame(
        val id: String,
        val index: Int,
        val count: Int,
        val total: Int,
    ) {
        fun chunkBytes(size: Int): Int {
            require(total in 1..DrawingProtocol.MAX_FRAME_BYTES) { "Invalid nearby transfer size." }
            val smallCount = (total + PREFERRED_CHUNK_BYTES - 1) / PREFERRED_CHUNK_BYTES
            val legacyCount = (total + CHUNK_BYTES - 1) / CHUNK_BYTES
            require(count == smallCount || count == legacyCount) { "Invalid nearby chunk count." }
            val chunkBytes = if (count == smallCount) PREFERRED_CHUNK_BYTES else CHUNK_BYTES
            require(index in 0 until count) { "Invalid nearby chunk index." }
            val expected = minOf(chunkBytes, total - index * chunkBytes)
            require(size == HEADER_BYTES + expected) { "Invalid nearby chunk length." }
            return chunkBytes
        }
    }

    private fun assemble(
        endpointId: String,
        bytes: ByteArray,
        frame: Frame,
        chunkBytes: Int,
    ): ByteArray? {
        val id = frame.id
        val count = frame.count
        val total = frame.total
        val index = frame.index
        require(endpointId in pending || pending.size < NearbyLimits.MAX_PEOPLE) { "Too many nearby transfers." }
        val transfers = pending.getOrPut(endpointId) { mutableMapOf() }
        val transfer =
            transfers.getOrPut(id) {
                require(transfers.size < MAX_TRANSFERS_PER_PEER) { "Too many incomplete nearby transfers." }
                Transfer(total, count, chunkBytes, nowMillis())
            }
        require(transfer.total == total && transfer.parts.size == count && transfer.chunkBytes == chunkBytes) {
            "Conflicting nearby transfer header."
        }
        val part = bytes.copyOfRange(HEADER_BYTES, bytes.size)
        val previous = transfer.parts[index]
        require(previous == null || previous.contentEquals(part)) { "Conflicting duplicate nearby chunk." }
        transfer.parts[index] = part
        if (previous == null) {
            transfer.lastProgress = nowMillis()
            progressSequence++
        }
        return if (transfer.parts.any { it == null }) {
            null
        } else {
            val result = ByteArray(total)
            transfer.parts.forEachIndexed { partIndex, data -> data!!.copyInto(result, partIndex * chunkBytes) }
            transfers.remove(id)
            if (transfers.isEmpty()) pending.remove(endpointId)
            rememberCompleted(endpointId, id)
            result
        }
    }

    fun forget(endpointId: String) {
        pending.remove(endpointId)
        completed.remove(endpointId)
    }

    fun clear() {
        pending.clear()
        completed.clear()
    }

    private fun expire() {
        val now = nowMillis()
        pending.values.forEach { values ->
            values.entries.removeAll {
                now - it.value.lastProgress >= TIMEOUT_MILLIS || now - it.value.started >= MAX_TRANSFER_MILLIS
            }
        }
        pending.entries.removeAll { it.value.isEmpty() }
        completed.values.forEach { values -> values.entries.removeAll { now - it.value >= TIMEOUT_MILLIS } }
        completed.entries.removeAll { it.value.isEmpty() }
    }

    private fun rememberCompleted(
        endpointId: String,
        id: String,
    ) {
        val recent = completed.getOrPut(endpointId) { mutableMapOf() }
        if (id in recent) return
        while (recent.size >= MAX_COMPLETED_PER_PEER) recent.remove(recent.keys.first())
        recent[id] = nowMillis()
    }

    private class Transfer(
        val total: Int,
        count: Int,
        val chunkBytes: Int,
        val started: Long,
    ) {
        val parts = arrayOfNulls<ByteArray>(count)
        var lastProgress = started
    }

    companion object {
        const val CHUNK_BYTES = 20 * 1024
        const val PREFERRED_CHUNK_BYTES = 484
        const val HEADER_BYTES = 28
        const val TIMEOUT_MILLIS = 30_000L
        internal const val MAX_TRANSFERS_PER_PEER = 2
        private const val MAX_TRANSFER_MILLIS = 120_000L
        private const val MAX_COMPLETED_PER_PEER = 32
        private val MAGIC = byteArrayOf(0x48, 0x44, 0x4c, 0x31)
    }
}

private fun ByteArray.putInt(
    offset: Int,
    value: Int,
    width: Int,
) {
    repeat(width) { this[offset + it] = (value ushr ((width - it - 1) * BITS_PER_BYTE)).toByte() }
}

private fun ByteArray.readInt(
    offset: Int,
    width: Int,
): Int {
    var result = 0
    repeat(width) { result = (result shl BITS_PER_BYTE) or (this[offset + it].toInt() and BYTE_MASK) }
    return result
}

private fun monotonicClock(): () -> Long {
    val origin = TimeSource.Monotonic.markNow()
    return { origin.elapsedNow().inWholeMilliseconds }
}

private const val MIN_ANNOUNCEMENT_BYTES = 7
private const val TRANSFER_ID_OFFSET = 4
private const val CHUNK_INDEX_OFFSET = 20
private const val CHUNK_COUNT_OFFSET = 22
private const val TRANSFER_SIZE_OFFSET = 24
private const val SHORT_BYTES = 2
private const val INTEGER_BYTES = 4
private const val BITS_PER_BYTE = 8
private const val BYTE_MASK = 255
