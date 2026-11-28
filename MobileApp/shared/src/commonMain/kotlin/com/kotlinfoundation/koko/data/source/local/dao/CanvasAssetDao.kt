package com.kotlinfoundation.koko.data.source.local.dao

import androidx.room3.Dao
import androidx.room3.Query
import androidx.room3.Upsert
import com.kotlinfoundation.koko.data.source.local.entity.CanvasAssetEntity

@Dao
interface CanvasAssetDao {
    @Query("SELECT * FROM canvas_asset WHERE id = :id")
    suspend fun getById(id: String): CanvasAssetEntity?

    @Upsert
    suspend fun upsert(entity: CanvasAssetEntity)

    @Query("DELETE FROM canvas_asset WHERE id = :id")
    suspend fun deleteById(id: String)
}
