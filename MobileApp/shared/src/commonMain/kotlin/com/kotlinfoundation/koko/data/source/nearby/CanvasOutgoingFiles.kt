package com.kotlinfoundation.koko.data.source.nearby

import com.kotlinfoundation.koko.domain.model.CanvasAsset
import com.kotlinfoundation.koko.domain.model.CanvasAssetLimits

/** Retains source assets once, never expands them into a list of queued chunks. */
internal class CanvasOutgoingFiles {
    private val active = mutableMapOf<Pair<String, String>, Entry>()
    val entries: List<Entry> get() = active.values.toList()

    fun existingAsset(id: String): CanvasAsset? = active.values.firstOrNull { it.asset.id == id }?.asset

    fun add(entry: Entry) {
        require(
            active.size < MAX_OUTGOING_FILES || (entry.peerId to entry.transferId) in active,
        ) { "File transfers are busy. Retry shortly." }
        val distinct = active.values.associate { it.asset.id to it.asset.bytes.size }.toMutableMap()
        distinct[entry.asset.id] = entry.asset.bytes.size
        require(distinct.values.sumOf { it.toLong() } <= CanvasAssetLimits.MAX_FILE_BYTES) {
            "File transfer buffers are busy. Retry shortly."
        }
        val key = entry.peerId to entry.transferId
        require(active[key]?.let { it.asset.id == entry.asset.id && it.asset.sha256 == entry.asset.sha256 } != false) {
            "Conflicting file transfer identifier."
        }
        active[key] = entry
    }

    fun find(
        endpoint: String,
        id: String,
        assetId: String,
        generation: Long,
    ): Entry? =
        active.values.firstOrNull { entry ->
            val sameRequest = entry.transferId == id && entry.endpoint == endpoint
            val sameAsset = entry.asset.id == assetId && entry.generation == generation
            sameRequest && sameAsset
        }

    fun remove(entry: Entry) {
        active.remove(entry.peerId to entry.transferId)
    }

    fun clear() {
        active.clear()
    }

    class Entry(
        val transferId: String,
        var endpoint: String?,
        val peerId: String,
        val asset: CanvasAsset,
        val generation: Long,
        val upload: Boolean,
        var lastActivityMillis: Long,
    ) {
        private var lastOffset: Int? = null
        private var lastLength = 0

        /** Null means a harmless replay of an already superseded pull request. */
        fun chunk(
            offset: Int,
            nowMillis: Long,
        ): ByteArray? {
            require(offset in asset.bytes.indices && offset % FILE_CHUNK_BYTES == 0) { "Invalid file chunk request." }
            val previous = lastOffset
            if (previous != null && offset < previous) return null
            require(previous == null || offset == previous || offset == previous + lastLength) { "Skipped file chunk request." }
            val length = minOf(FILE_CHUNK_BYTES, asset.bytes.size - offset)
            lastOffset = offset
            lastLength = length
            lastActivityMillis = nowMillis
            return ByteArray(length) { asset.bytes[offset + it] }
        }
    }
}

private const val MAX_OUTGOING_FILES = 4
