package com.kotlinfoundation.koko.data.repository

import com.kotlinfoundation.koko.data.source.local.dao.CanvasTransferCheckpointDao
import com.kotlinfoundation.koko.data.source.local.dao.CanvasTransferChunkDao
import com.kotlinfoundation.koko.data.source.local.entity.CanvasTransferCheckpointEntity
import com.kotlinfoundation.koko.data.source.local.entity.toModel
import com.kotlinfoundation.koko.domain.model.CanvasAsset
import com.kotlinfoundation.koko.domain.model.CanvasAssetKind
import com.kotlinfoundation.koko.domain.model.CanvasTransferCheckpoint
import com.kotlinfoundation.koko.domain.model.CanvasTransferLimits
import com.kotlinfoundation.koko.domain.model.CanvasTransferResource
import com.kotlinfoundation.koko.domain.model.CanvasTransferScope
import com.kotlinfoundation.koko.domain.model.ownedCanvasAssetBytes
import com.kotlinfoundation.koko.util.canvas.canvasSha256

/** One owned bounded receiver buffer. No restored bytes become an available asset before full SHA-256 verification. */
class CanvasRestoredTransfer internal constructor(
    val checkpoint: CanvasTransferCheckpoint,
    buffer: ByteArray,
) {
    private var buffer: ByteArray? = buffer

    /** Ownership passes once to the admitted receiver, without allocating another whole-file buffer. */
    internal fun takeBuffer(): ByteArray = requireNotNull(buffer).also { buffer = null }

    /** Used only after restore has verified the whole received file against its pinned manifest. */
    internal fun completedAsset(): CanvasAsset {
        check(checkpoint.receivedBytes == checkpoint.resource.byteCount)
        val resource = checkpoint.resource
        return CanvasAsset(
            resource.assetId,
            resource.name,
            resource.mimeType,
            0,
            0,
            requireNotNull(resource.sha256),
            ownedCanvasAssetBytes(takeBuffer()),
            CanvasAssetKind.FILE,
        )
    }
}

internal class CanvasTransferRestoration(
    private val checkpoints: CanvasTransferCheckpointDao,
    private val chunks: CanvasTransferChunkDao,
) {
    suspend fun restore(
        scope: CanvasTransferScope,
        resources: List<CanvasTransferResource>,
    ): List<CanvasRestoredTransfer> {
        val pending = pending(scope, resources)
        return pending.map { checkpoint ->
            restoreRow(requireNotNull(checkpoints.getById(checkpoint.id)), checkpoint.resource)
        }
    }

    suspend fun pending(
        scope: CanvasTransferScope,
        resources: List<CanvasTransferResource>,
    ): List<CanvasTransferCheckpoint> {
        val rows = boundedRows()
        val eligible = rows.filter { it.matches(scope) }
        val restored = mutableListOf<CanvasTransferCheckpoint>()
        for (row in eligible) {
            val resource = resources.firstOrNull { it.assetId == row.assetId }
            if (resource == null) {
                checkpoints.replace(listOf(row), emptyList(), listOf(row.id))
            } else {
                restored += validateRow(row, resource)
            }
        }
        return restored.toList()
    }

    suspend fun load(
        scope: CanvasTransferScope,
        resource: CanvasTransferResource,
    ): CanvasRestoredTransfer? {
        val row = boundedRows().firstOrNull { it.matches(scope) && it.assetId == resource.assetId }
        return row?.let { restoreRow(it, resource) }
    }

    // Corrupt partial bytes are discarded instead of silently resetting consent to fetch an unrelated file.
    private suspend fun restoreRow(
        row: CanvasTransferCheckpointEntity,
        resource: CanvasTransferResource,
    ): CanvasRestoredTransfer {
        val checkpoint = validateRow(row, resource)
        val buffer = if (checkpoint.resource.sha256 == null) ByteArray(0) else ByteArray(checkpoint.resource.byteCount)
        copyChunks(checkpoint, buffer)
        if (checkpoint.receivedBytes == checkpoint.resource.byteCount) {
            try {
                require(canvasSha256(buffer) == checkpoint.resource.sha256) { "The saved file does not match its manifest." }
            } catch (error: IllegalArgumentException) {
                checkpoints.replace(listOf(row), emptyList(), listOf(row.id))
                throw error
            }
        }
        return CanvasRestoredTransfer(checkpoint, buffer)
    }

    private suspend fun validateRow(
        row: CanvasTransferCheckpointEntity,
        resource: CanvasTransferResource,
    ): CanvasTransferCheckpoint {
        try {
            val checkpoint = row.toModel()
            require(checkpoint.resource.matches(resource)) { "The saved file resource changed before admission." }
            val summary = chunks.summary(row.id)
            val expectedChunks = (checkpoint.receivedBytes + CanvasTransferLimits.CHUNK_BYTES - 1) / CanvasTransferLimits.CHUNK_BYTES
            require(summary.chunkCount == expectedChunks && summary.byteCount == checkpoint.receivedBytes.toLong()) {
                "The saved file download has inconsistent chunk offsets."
            }
            copyChunks(checkpoint)
            return checkpoint
        } catch (error: IllegalArgumentException) {
            checkpoints.replace(listOf(row), emptyList(), listOf(row.id))
            throw error
        }
    }

    private suspend fun copyChunks(
        checkpoint: CanvasTransferCheckpoint,
        buffer: ByteArray? = null,
    ) {
        var offset = 0
        while (offset < checkpoint.receivedBytes) {
            val chunk = requireNotNull(chunks.get(checkpoint.id, offset)) { "A saved file chunk is missing." }
            val expectedLength = minOf(CanvasTransferLimits.CHUNK_BYTES, checkpoint.resource.byteCount - offset)
            require(chunk.bytes.size == expectedLength && canvasSha256(chunk.bytes) == chunk.sha256) { "A saved file chunk is corrupt." }
            if (buffer != null) chunk.bytes.copyInto(buffer, offset)
            offset += chunk.bytes.size
        }
    }

    private suspend fun boundedRows(): List<CanvasTransferCheckpointEntity> {
        val rows = checkpoints.getAll()
        val withinCount = rows.size <= CanvasTransferLimits.MAX_PENDING
        val withinBytes = rows.sumOf { it.totalBytes.toLong() } <= CanvasTransferLimits.MAX_RESERVED_BYTES
        require(withinCount && withinBytes) {
            "Saved file downloads exceed the transfer storage budget."
        }
        return rows
    }
}
