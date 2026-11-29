package com.kotlinfoundation.koko.data.source.local.dao

import androidx.room3.Dao
import androidx.room3.Query
import androidx.room3.Upsert
import com.kotlinfoundation.koko.data.source.local.entity.CanvasSavedWorkEntity
import com.kotlinfoundation.koko.data.source.local.entity.CanvasSavedWorkSummaryEntity
import kotlinx.coroutines.flow.Flow

@Dao
interface CanvasSavedWorkDao {
    @Query("SELECT * FROM canvas_saved_work WHERE id = :id")
    suspend fun getById(id: String): CanvasSavedWorkEntity?

    @Query(
        "SELECT id, title, kind, owner_id, participants_json, element_count, started_at_epoch_millis, " +
            "updated_at_epoch_millis, preview_json FROM canvas_saved_work ORDER BY updated_at_epoch_millis " +
            "DESC, id DESC LIMIT :limit",
    )
    fun observeSummaries(limit: Int): Flow<List<CanvasSavedWorkSummaryEntity>>

    @Upsert
    suspend fun upsert(entity: CanvasSavedWorkEntity)

    @Query("DELETE FROM canvas_saved_work WHERE id = :id")
    suspend fun deleteById(id: String)
}
