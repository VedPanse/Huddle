package com.kotlinfoundation.koko.data.source.nearby

import com.benasher44.uuid.uuid4
import kotlin.io.encoding.Base64

/** Reassembles bounded logical documents/assets without raising the native control-frame limit. */
class CanvasBlobAssembler(
    private val nowMillis: () -> Long,
) {
    private val transfers = linkedMapOf<Pair<String, String>, Pending>()

    fun accept(
        endpointId: String,
        packet: CanvasBlobResponse,
    ): Completed? {
        expire()
        require(packet.kind in KINDS) { "Unsupported canvas transfer." }
        require(
            endpointId.length in 1..128 && packet.activityId.length in 1..128 && packet.transferId.length in 1..96 &&
                packet.transferId.all { it.isLetterOrDigit() || it == '-' } &&
                packet.metadata.encodeToByteArray().size <= 4096,
        ) { "Invalid canvas transfer metadata." }
        if (packet.kind == "asset") require(packet.total <= 2 * 1024 * 1024) { "The asset is too large." }
        if (packet.kind == "game_document") require(packet.total <= 128 * 1024) { "The round drawing is too large." }
        require(
            packet.total in 1..MAX_BYTES && packet.count == (packet.total + CHUNK_BYTES - 1) / CHUNK_BYTES &&
                packet.index in 0 until packet.count,
        ) { "Invalid canvas transfer size." }
        require(packet.data.length <= CHUNK_BYTES * 4 / 3 + 8) { "The canvas transfer chunk is too large." }
        val bytes = Base64.decode(packet.data)
        require(bytes.size == minOf(CHUNK_BYTES, packet.total - packet.index * CHUNK_BYTES)) { "Invalid canvas transfer chunk." }
        val key = endpointId to packet.transferId
        val transfer =
            transfers[key] ?: run {
                require(
                    transfers.keys.count { it.first == endpointId } < 2 && transfers.size < 16,
                ) { "Too many incomplete canvas transfers." }
                require(
                    transfers.values.sumOf { it.total.toLong() } + packet.total <= MAX_BUFFERED_BYTES,
                ) { "Canvas transfers are busy. Retry shortly." }
                Pending(packet.activityId, packet.kind, packet.metadata, packet.total, arrayOfNulls(packet.count), nowMillis()).also {
                    transfers[key] =
                        it
                }
            }
        require(
            transfer.activityId == packet.activityId && transfer.kind == packet.kind && transfer.metadata == packet.metadata &&
                transfer.total == packet.total &&
                transfer.parts.size == packet.count,
        ) { "Conflicting canvas transfer." }
        val old = transfer.parts[packet.index]
        if (old != null && !old.contentEquals(bytes)) {
            transfers.remove(key)
            error("Conflicting canvas transfer chunk.")
        }
        if (old == null) {
            transfer.parts[packet.index] = bytes
            transfer.lastProgress = nowMillis()
        }
        if (transfer.parts.any { it == null }) return null
        transfers.remove(key)
        val result = ByteArray(packet.total)
        transfer.parts.forEachIndexed { index, part -> requireNotNull(part).copyInto(result, index * CHUNK_BYTES) }
        return Completed(transfer.activityId, transfer.kind, transfer.metadata, result)
    }

    fun forget(endpointId: String) {
        transfers.keys.removeAll { it.first == endpointId }
    }

    fun clear() {
        transfers.clear()
    }

    private fun expire() {
        transfers.entries.removeAll { nowMillis() - it.value.lastProgress >= 30_000 }
    }

    data class Completed(
        val activityId: String,
        val kind: String,
        val metadata: String,
        val bytes: ByteArray,
    )

    private class Pending(
        val activityId: String,
        val kind: String,
        val metadata: String,
        val total: Int,
        val parts: Array<ByteArray?>,
        var lastProgress: Long,
    )

    companion object {
        const val CHUNK_BYTES = 12 * 1024
        const val MAX_BYTES = 8 * 1024 * 1024
        private const val MAX_BUFFERED_BYTES = 16L * 1024 * 1024
        private val KINDS = setOf("document", "asset", "game_document", "game_projection")

        fun split(
            activityId: String,
            kind: String,
            metadata: String,
            bytes: ByteArray,
        ): List<CanvasBlobResponse> {
            require(
                kind in KINDS && bytes.size in 1..MAX_BYTES && metadata.encodeToByteArray().size <= 4096,
            ) { "The canvas transfer is too large." }
            if (kind == "asset") require(bytes.size <= 2 * 1024 * 1024) { "The asset is too large." }
            if (kind == "game_document") require(bytes.size <= 128 * 1024) { "The round drawing is too large." }
            val id = uuid4().toString()
            val count = (bytes.size + CHUNK_BYTES - 1) / CHUNK_BYTES
            return List(count) { index ->
                val start = index * CHUNK_BYTES
                CanvasBlobResponse(
                    activityId,
                    id,
                    kind,
                    metadata,
                    index,
                    count,
                    bytes.size,
                    Base64.encode(
                        bytes,
                        start,
                        minOf(start + CHUNK_BYTES, bytes.size),
                    ),
                )
            }
        }
    }
}
