package com.kotlinfoundation.koko.data.source.local.dao

import androidx.room3.ColumnInfo
import androidx.room3.Dao
import androidx.room3.Query
import com.kotlinfoundation.koko.data.source.local.entity.CanvasTransferChunkEntity

@Dao
interface CanvasTransferChunkDao {
    @Query("SELECT * FROM canvas_transfer_chunk WHERE checkpoint_id = :id AND offset = :offset")
    suspend fun get(
        id: String,
        offset: Int,
    ): CanvasTransferChunkEntity?

    @Query(
        "SELECT COUNT(*) AS chunk_count, COALESCE(SUM(LENGTH(bytes)), 0) AS byte_count " +
            "FROM canvas_transfer_chunk WHERE checkpoint_id = :id",
    )
    suspend fun summary(id: String): CanvasTransferChunkSummary
}

data class CanvasTransferChunkSummary(
    @ColumnInfo("chunk_count") val chunkCount: Int,
    @ColumnInfo("byte_count") val byteCount: Long,
)
