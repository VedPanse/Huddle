package com.kotlinfoundation.koko.data.source.nearby

/** A contiguous pull receiver owns one bounded buffer and verifies every repeated byte. */
internal class CanvasIncomingFile(
    val peerId: String,
    var endpoint: String?,
    var transferId: String,
    val manifest: CanvasFileManifestResponse,
    val generation: Long,
    var lastActivityMillis: Long,
) {
    private val buffer = ByteArray(manifest.byteCount)
    var receivedBytes: Int = 0
        private set

    fun accept(
        offset: Int,
        bytes: ByteArray,
        nowMillis: Long,
    ): Boolean {
        require(offset in 0 until manifest.byteCount && offset % FILE_CHUNK_BYTES == 0) { "Invalid file chunk offset." }
        require(bytes.size == minOf(FILE_CHUNK_BYTES, manifest.byteCount - offset)) { "Invalid file chunk length." }
        if (offset < receivedBytes) {
            require(offset + bytes.size <= receivedBytes && bytes.indices.all { buffer[offset + it] == bytes[it] }) {
                "Conflicting repeated file chunk."
            }
        } else {
            require(offset == receivedBytes) { "A file chunk arrived before its requested offset." }
            bytes.copyInto(buffer, offset)
            receivedBytes += bytes.size
        }
        lastActivityMillis = nowMillis
        return receivedBytes == manifest.byteCount
    }

    /** Ownership transfers to the immutable asset only after all chunks are present. */
    fun completedAsset(): com.kotlinfoundation.koko.domain.model.CanvasAsset {
        check(receivedBytes == manifest.byteCount)
        return manifest.asAsset(buffer)
    }
}
