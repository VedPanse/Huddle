package com.kotlinfoundation.koko.data.source.local.dao

import androidx.room3.Dao
import androidx.room3.Query
import androidx.room3.Upsert
import com.kotlinfoundation.koko.data.source.local.entity.CanvasAssetEntity

@Dao
interface CanvasAssetDao {
    @Query("SELECT * FROM canvas_asset WHERE id = :id")
    suspend fun getById(id: String): CanvasAssetEntity?

    /** File-action readiness never reads a potentially large attachment BLOB. */
    @Query("SELECT EXISTS(SELECT 1 FROM canvas_asset WHERE id = :id)")
    suspend fun exists(id: String): Boolean

    /** Availability checks never load BLOBs, including explicit-download FILE attachments. */
    @Query("SELECT id FROM canvas_asset WHERE id IN (:ids) AND kind = :kind")
    suspend fun availableIds(
        ids: List<String>,
        kind: String,
    ): List<String>

    @Upsert
    suspend fun upsert(entity: CanvasAssetEntity)

    @Query("DELETE FROM canvas_asset WHERE id = :id")
    suspend fun deleteById(id: String)
}
