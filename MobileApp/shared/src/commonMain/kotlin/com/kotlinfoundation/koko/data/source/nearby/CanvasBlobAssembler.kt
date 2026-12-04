package com.kotlinfoundation.koko.data.source.nearby

import com.benasher44.uuid.uuid4
import com.kotlinfoundation.koko.domain.model.CanvasHuddleLineageLimits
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
        validateEnvelope(endpointId, packet)
        val bytes = Base64.decode(packet.data)
        require(bytes.size == minOf(CHUNK_BYTES, packet.total - packet.index * CHUNK_BYTES)) { "Invalid canvas transfer chunk." }
        val key = endpointId to packet.transferId
        val transfer =
            transfers[key] ?: run {
                require(
                    transfers.keys.count { it.first == endpointId } < MAX_TRANSFERS_PER_PEER && transfers.size < MAX_TRANSFERS,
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

    private fun validateEnvelope(
        endpointId: String,
        packet: CanvasBlobResponse,
    ) {
        require(packet.kind in KINDS) { "Unsupported canvas transfer." }
        require(
            endpointId.length in 1..MAX_ENDPOINT_LENGTH && packet.activityId.length in 1..MAX_ACTIVITY_ID_LENGTH &&
                packet.transferId.length in 1..MAX_TRANSFER_ID_LENGTH &&
                packet.transferId.all { it.isLetterOrDigit() || it == '-' } &&
                packet.metadata.encodeToByteArray().size <= MAX_METADATA_BYTES,
        ) { "Invalid canvas transfer metadata." }
        if (packet.kind == "asset") require(packet.total <= MAX_ASSET_BYTES) { "The asset is too large." }
        if (packet.kind == "lineage") {
            require(packet.total <= CanvasHuddleLineageLimits.MAX_ENCODED_BYTES) { "The huddle ancestry is too large." }
        }
        if (packet.kind == "file_chunk") require(packet.total <= FILE_CHUNK_BYTES) { "The file page is too large." }
        if (packet.kind == "game_document") require(packet.total <= MAX_GAME_DOCUMENT_BYTES) { "The round drawing is too large." }
        require(
            packet.total in 1..MAX_BYTES && packet.count == (packet.total + CHUNK_BYTES - 1) / CHUNK_BYTES &&
                packet.index in 0 until packet.count,
        ) { "Invalid canvas transfer size." }
        require(packet.data.length <= CHUNK_BYTES * BASE64_ENCODED_GROUP_BYTES / BASE64_SOURCE_GROUP_BYTES + BASE64_PADDING_ALLOWANCE) {
            "The canvas transfer chunk is too large."
        }
    }

    fun forget(endpointId: String) {
        transfers.keys.removeAll { it.first == endpointId }
    }

    fun clear() {
        transfers.clear()
    }

    private fun expire() {
        transfers.entries.removeAll { nowMillis() - it.value.lastProgress >= TRANSFER_IDLE_TIMEOUT_MILLIS }
    }

    data class Completed(
        val activityId: String,
        val kind: String,
        val metadata: String,
        // Completed transfers retain buffer identity equality and generated copy/hash behavior.
        // Content equality would change delivery record semantics.
        @Suppress("ArrayInDataClass")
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
        const val CHUNK_BYTES = 2 * 1024
        const val MAX_BYTES = 8 * 1024 * 1024
        private const val MAX_BUFFERED_BYTES = 16L * 1024 * 1024
        private val KINDS = setOf("document", "lineage", "asset", "game_document", "game_projection", "file_chunk")

        fun split(
            activityId: String,
            kind: String,
            metadata: String,
            bytes: ByteArray,
        ): List<CanvasBlobResponse> = pages(activityId, kind, metadata, bytes).toList()

        fun pages(
            activityId: String,
            kind: String,
            metadata: String,
            bytes: ByteArray,
        ): Sequence<CanvasBlobResponse> {
            require(
                kind in KINDS && bytes.size in 1..MAX_BYTES && metadata.encodeToByteArray().size <= MAX_METADATA_BYTES,
            ) { "The canvas transfer is too large." }
            if (kind == "asset") require(bytes.size <= MAX_ASSET_BYTES) { "The asset is too large." }
            if (kind == "lineage") {
                require(bytes.size <= CanvasHuddleLineageLimits.MAX_ENCODED_BYTES) { "The huddle ancestry is too large." }
            }
            if (kind == "file_chunk") require(bytes.size <= FILE_CHUNK_BYTES) { "The file page is too large." }
            if (kind == "game_document") require(bytes.size <= MAX_GAME_DOCUMENT_BYTES) { "The round drawing is too large." }
            val id = uuid4().toString()
            val count = (bytes.size + CHUNK_BYTES - 1) / CHUNK_BYTES
            return (0 until count).asSequence().map { index ->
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

private const val MAX_ENDPOINT_LENGTH = 128
private const val MAX_ACTIVITY_ID_LENGTH = 128
private const val MAX_TRANSFER_ID_LENGTH = 96
private const val MAX_METADATA_BYTES = 4096
private const val MAX_ASSET_BYTES = 2 * 1024 * 1024
private const val MAX_GAME_DOCUMENT_BYTES = 128 * 1024
private const val BASE64_ENCODED_GROUP_BYTES = 4
private const val BASE64_SOURCE_GROUP_BYTES = 3
private const val BASE64_PADDING_ALLOWANCE = 8
private const val MAX_TRANSFERS_PER_PEER = 2
private const val MAX_TRANSFERS = 16
private const val TRANSFER_IDLE_TIMEOUT_MILLIS = 30_000
