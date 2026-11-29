package com.kotlinfoundation.koko.data.source.nearby

import com.benasher44.uuid.uuid4
import com.kotlinfoundation.koko.data.source.remote.drawing.DrawingProtocol
import com.kotlinfoundation.koko.domain.model.drawing.requireValidDrawingId
import com.kotlinfoundation.koko.domain.model.nearby.NearbyLimits
import kotlinx.serialization.decodeFromString
import kotlinx.serialization.encodeToString
import kotlin.time.TimeSource

/** Versioned, strictly bounded public-profile and activity envelopes over native bytes. */
object NearbyProtocol {
    fun announcement(profileId: String): ByteArray {
        requireValidDrawingId(profileId)
        return "HDL3:$profileId".encodeToByteArray().also { require(it.size <= NearbyConfiguration.MAX_ENDPOINT_INFO_BYTES) }
    }

    fun announcedProfileId(bytes: ByteArray): String {
        require(bytes.size in 6..NearbyConfiguration.MAX_ENDPOINT_INFO_BYTES) { "Invalid nearby announcement." }
        val text = bytes.decodeToString(throwOnInvalidSequence = true)
        require(text.startsWith("HDL3:")) { "Unsupported nearby version." }
        return text.removePrefix("HDL3:").also(::requireValidDrawingId)
    }

    fun encode(message: NearbyMessage): ByteArray =
        DrawingProtocol.json.encodeToString<NearbyMessage>(message).encodeToByteArray().also {
            require(it.size <= DrawingProtocol.MAX_FRAME_BYTES) { "The nearby message is too large." }
        }

    fun decode(bytes: ByteArray): NearbyMessage {
        require(bytes.size in 1..DrawingProtocol.MAX_FRAME_BYTES) { "Invalid nearby message size." }
        return DrawingProtocol.json.decodeFromString<NearbyMessage>(bytes.decodeToString(throwOnInvalidSequence = true))
    }
}

/**
 * Binary framing permits existing 256 KiB drawing snapshots over <=24 KiB native payloads.
 * Each peer can reserve at most two incomplete transfers; old and duplicate chunks are bounded.
 */
class NearbyFramer(
    private val nowMillis: () -> Long = monotonicClock(),
) {
    private val pending = mutableMapOf<String, MutableMap<String, Transfer>>()
    private val completed = mutableMapOf<String, MutableMap<String, Long>>()

    fun split(bytes: ByteArray): List<ByteArray> {
        require(bytes.size in 1..DrawingProtocol.MAX_FRAME_BYTES) { "Invalid nearby message size." }
        val id =
            uuid4()
                .toString()
                .replace("-", "")
                .chunked(2)
                .map { it.toInt(16).toByte() }
                .toByteArray()
        val count = (bytes.size + CHUNK_BYTES - 1) / CHUNK_BYTES
        return List(count) { index ->
            val length = minOf(CHUNK_BYTES, bytes.size - index * CHUNK_BYTES)
            ByteArray(HEADER_BYTES + length).apply {
                MAGIC.copyInto(this)
                id.copyInto(this, 4)
                putInt(20, index, 2)
                putInt(22, count, 2)
                putInt(24, bytes.size, 4)
                bytes.copyInto(this, HEADER_BYTES, index * CHUNK_BYTES, index * CHUNK_BYTES + length)
            }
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
        require(bytes.size in HEADER_BYTES + 1..NearbyConfiguration.MAX_PAYLOAD_BYTES) { "Invalid nearby frame size." }
        require(MAGIC.indices.all { bytes[it] == MAGIC[it] }) { "Unsupported nearby framing." }
        val id = bytes.copyOfRange(4, 20).joinToString("") { (it.toInt() and 255).toString(16).padStart(2, '0') }
        val index = bytes.readInt(20, 2)
        val count = bytes.readInt(22, 2)
        val total = bytes.readInt(24, 4)
        require(total in 1..DrawingProtocol.MAX_FRAME_BYTES) { "Invalid nearby transfer size." }
        require(count == (total + CHUNK_BYTES - 1) / CHUNK_BYTES && index in 0 until count) { "Invalid nearby chunk index." }
        val expected = minOf(CHUNK_BYTES, total - index * CHUNK_BYTES)
        require(bytes.size == HEADER_BYTES + expected) { "Invalid nearby chunk length." }
        if (completed[endpointId]?.containsKey(id) == true) return null
        require(endpointId in pending || pending.size < NearbyLimits.MAX_PEOPLE) { "Too many nearby transfers." }
        val transfers = pending.getOrPut(endpointId) { mutableMapOf() }
        val transfer =
            transfers.getOrPut(id) {
                require(transfers.size < MAX_TRANSFERS_PER_PEER) { "Too many incomplete nearby transfers." }
                Transfer(total, count, nowMillis())
            }
        require(transfer.total == total && transfer.parts.size == count) { "Conflicting nearby transfer header." }
        val part = bytes.copyOfRange(HEADER_BYTES, bytes.size)
        val previous = transfer.parts[index]
        require(previous == null || previous.contentEquals(part)) { "Conflicting duplicate nearby chunk." }
        transfer.parts[index] = part
        if (transfer.parts.any { it == null }) return null
        val result = ByteArray(total)
        transfer.parts.forEachIndexed { partIndex, data -> data!!.copyInto(result, partIndex * CHUNK_BYTES) }
        transfers.remove(id)
        if (transfers.isEmpty()) pending.remove(endpointId)
        val recent = completed.getOrPut(endpointId) { mutableMapOf() }
        while (recent.size >= MAX_COMPLETED_PER_PEER) recent.remove(recent.keys.first())
        recent[id] = nowMillis()
        return result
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
        pending.values.forEach { values -> values.entries.removeAll { now - it.value.started >= TIMEOUT_MILLIS } }
        pending.entries.removeAll { it.value.isEmpty() }
        completed.values.forEach { values -> values.entries.removeAll { now - it.value >= TIMEOUT_MILLIS } }
        completed.entries.removeAll { it.value.isEmpty() }
    }

    private class Transfer(
        val total: Int,
        count: Int,
        val started: Long,
    ) {
        val parts = arrayOfNulls<ByteArray>(count)
    }

    companion object {
        const val CHUNK_BYTES = 20 * 1024
        const val HEADER_BYTES = 28
        const val TIMEOUT_MILLIS = 30_000L
        private const val MAX_TRANSFERS_PER_PEER = 2
        private const val MAX_COMPLETED_PER_PEER = 32
        private val MAGIC = byteArrayOf(0x48, 0x44, 0x4c, 0x31)
    }
}

private fun ByteArray.putInt(
    offset: Int,
    value: Int,
    width: Int,
) {
    repeat(width) { this[offset + it] = (value ushr ((width - it - 1) * 8)).toByte() }
}

private fun ByteArray.readInt(
    offset: Int,
    width: Int,
): Int {
    var result = 0
    repeat(width) { result = (result shl 8) or (this[offset + it].toInt() and 255) }
    return result
}

private fun monotonicClock(): () -> Long {
    val origin = TimeSource.Monotonic.markNow()
    return { origin.elapsedNow().inWholeMilliseconds }
}
