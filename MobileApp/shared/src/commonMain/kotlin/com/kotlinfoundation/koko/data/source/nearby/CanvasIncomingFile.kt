package com.kotlinfoundation.koko.data.source.nearby

import com.kotlinfoundation.koko.data.repository.CanvasRestoredTransfer
import com.kotlinfoundation.koko.domain.model.CanvasTransferScope

/** A contiguous pull receiver owns one bounded buffer and verifies every repeated byte. */
internal class CanvasIncomingFile(
    val peerId: String,
    var endpoint: String?,
    var transferId: String,
    val manifest: CanvasFileManifestResponse,
    val generation: Long,
    var lastActivityMillis: Long,
    restored: CanvasRestoredTransfer? = null,
) {
    private val buffer = restored?.takeBuffer() ?: ByteArray(manifest.byteCount)
    var checkpointId: String? = restored?.checkpoint?.id
    var checkpointScope: CanvasTransferScope? = restored?.checkpoint?.scope
    var receivedBytes: Int = restored?.checkpoint?.receivedBytes ?: 0
        private set

    init {
        require(buffer.size == manifest.byteCount && receivedBytes in 0..manifest.byteCount) { "Invalid restored file buffer." }
    }

    fun accept(
        offset: Int,
        bytes: ByteArray,
        nowMillis: Long,
    ): Boolean {
        validateChunk(offset, bytes)
        if (offset == receivedBytes) {
            bytes.copyInto(buffer, offset)
            receivedBytes += bytes.size
        }
        lastActivityMillis = nowMillis
        return receivedBytes == manifest.byteCount
    }

    /** Validation precedes durable append, so failed storage never advances the in-memory resume frontier. */
    fun validateChunk(
        offset: Int,
        bytes: ByteArray,
    ) {
        require(offset in 0 until manifest.byteCount && offset % FILE_CHUNK_BYTES == 0) { "Invalid file chunk offset." }
        require(bytes.size == minOf(FILE_CHUNK_BYTES, manifest.byteCount - offset)) { "Invalid file chunk length." }
        if (offset < receivedBytes) {
            require(offset + bytes.size <= receivedBytes && bytes.indices.all { buffer[offset + it] == bytes[it] }) {
                "Conflicting repeated file chunk."
            }
        } else {
            require(offset == receivedBytes) { "A file chunk arrived before its requested offset." }
        }
    }

    /** Ownership transfers to the immutable asset only after all chunks are present. */
    fun completedAsset(): com.kotlinfoundation.koko.domain.model.CanvasAsset {
        check(receivedBytes == manifest.byteCount)
        return manifest.asAsset(buffer)
    }
}
