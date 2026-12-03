package com.kotlinfoundation.koko.data.source.local.dao

import androidx.room3.Dao
import androidx.room3.Insert
import androidx.room3.Query
import androidx.room3.Transaction
import androidx.room3.Upsert
import com.kotlinfoundation.koko.data.source.local.entity.CanvasTransferCheckpointEntity
import com.kotlinfoundation.koko.data.source.local.entity.CanvasTransferChunkEntity
import com.kotlinfoundation.koko.data.source.local.entity.toModel
import com.kotlinfoundation.koko.domain.model.CanvasTransferLimits
import com.kotlinfoundation.koko.domain.model.CanvasTransferResource
import com.kotlinfoundation.koko.domain.model.CanvasTransferScope

@Dao
abstract class CanvasTransferCheckpointDao {
    @Query("SELECT * FROM canvas_transfer_checkpoint WHERE id = :id")
    abstract suspend fun getById(id: String): CanvasTransferCheckpointEntity?

    @Query("SELECT * FROM canvas_transfer_checkpoint ORDER BY created_at_epoch_millis, id LIMIT 3")
    abstract suspend fun getAll(): List<CanvasTransferCheckpointEntity>

    @Upsert
    abstract suspend fun upsert(entity: CanvasTransferCheckpointEntity)

    @Query("SELECT * FROM canvas_transfer_chunk WHERE checkpoint_id = :id AND offset = :offset")
    abstract suspend fun chunk(
        id: String,
        offset: Int,
    ): CanvasTransferChunkEntity?

    @Insert
    abstract suspend fun insertChunk(chunk: CanvasTransferChunkEntity)

    @Query("DELETE FROM canvas_transfer_checkpoint WHERE id IN (:ids)")
    abstract suspend fun delete(ids: List<String>)

    /** SQLite serializes reservation checks with insertion, including independent repository instances. */
    @Transaction
    open suspend fun createBounded(candidate: CanvasTransferCheckpointEntity): CanvasTransferCheckpointEntity {
        val rows = getAll()
        val proposed = candidate.toModel()
        val existing = rows.firstOrNull { it.toModel().scope == proposed.scope && it.assetId == candidate.assetId }
        if (existing != null) {
            require(existing.toModel().resource.matches(proposed.resource)) { "The saved download refers to a different file." }
            return existing
        }
        require(rows.size < CanvasTransferLimits.MAX_PENDING) { "Finish or cancel an earlier saved file download first." }
        require(rows.sumOf { it.totalBytes.toLong() } + candidate.totalBytes <= CanvasTransferLimits.MAX_RESERVED_BYTES) {
            "Saved file downloads already reserve the available transfer space."
        }
        upsert(candidate)
        return candidate
    }

    @Transaction
    open suspend fun pin(
        id: String,
        scope: CanvasTransferScope,
        resource: CanvasTransferResource,
        sourcePeerId: String,
        nowMillis: Long,
    ): CanvasTransferCheckpointEntity {
        val row = requireNotNull(getById(id)) { "The saved download was cancelled." }
        val current = row.toModel()
        require(current.scope == scope && current.resource.matches(resource) && resource.sha256 != null) {
            "The saved download no longer matches this admitted file."
        }
        require(current.sourcePeerId == null || current.sourcePeerId == sourcePeerId) { "The saved download belongs to another sender." }
        val pinned =
            row.copy(
                expectedSha256 = resource.sha256,
                sourcePeerId = sourcePeerId,
                updatedAtEpochMillis = maxOf(nowMillis, row.updatedAtEpochMillis),
            )
        upsert(pinned)
        return pinned
    }

    /** A chunk and its durable offset advance together; repeated delivery cannot overwrite earlier bytes. */
    @Transaction
    open suspend fun append(
        expected: CanvasTransferCheckpointEntity,
        incoming: CanvasTransferChunkEntity,
        nowMillis: Long,
    ): CanvasTransferCheckpointEntity {
        val row = requireNotNull(getById(expected.id)) { "The saved download was cancelled." }
        val current = row.toModel()
        val before = expected.toModel()
        require(current.scope == before.scope && current.resource == before.resource && current.sourcePeerId == before.sourcePeerId) {
            "The admitted download changed before a chunk could be saved."
        }
        val pinnedSource = row.expectedSha256 != null && row.sourcePeerId != null
        require(pinnedSource && incoming.checkpointId == row.id) { "The file source is not pinned." }
        val previous = chunk(row.id, incoming.offset)
        if (previous != null) {
            require(previous.sha256 == incoming.sha256 && previous.bytes.contentEquals(incoming.bytes)) { "Conflicting saved file chunk." }
            return row
        }
        require(incoming.offset == row.receivedBytes && incoming.offset % CanvasTransferLimits.CHUNK_BYTES == 0) {
            "The stored file offset is not contiguous."
        }
        require(incoming.bytes.size == minOf(CanvasTransferLimits.CHUNK_BYTES, row.totalBytes - row.receivedBytes)) {
            "The stored file chunk has an invalid length."
        }
        insertChunk(incoming)
        val updated =
            row.copy(
                receivedBytes = row.receivedBytes + incoming.bytes.size,
                updatedAtEpochMillis = maxOf(nowMillis, row.updatedAtEpochMillis),
            )
        upsert(updated)
        return updated
    }

    /** Cancellation and lineage rebinding cannot race an append or delete a checkpoint that has already moved. */
    @Transaction
    open suspend fun replace(
        expected: List<CanvasTransferCheckpointEntity>,
        replacements: List<CanvasTransferCheckpointEntity>,
        removedIds: List<String>,
    ) {
        val ids = expected.map { it.id }.toSet()
        require(removedIds.all { it in ids } && replacements.all { it.id in ids }) { "Invalid saved transfer replacement." }
        expected.forEach { require(getById(it.id) == it) { "The saved transfer changed. Retry this operation." } }
        if (removedIds.isNotEmpty()) delete(removedIds)
        replacements.forEach { upsert(it) }
    }
}
