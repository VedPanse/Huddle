package com.kotlinfoundation.koko.data.source.local.dao

import androidx.room3.Dao
import androidx.room3.Query
import androidx.room3.Upsert
import com.kotlinfoundation.koko.data.source.local.entity.HuddleHistoryEntity
import com.kotlinfoundation.koko.data.source.local.entity.HuddleHistorySummaryEntity
import kotlinx.coroutines.flow.Flow

@Dao
interface HuddleHistoryDao {
    @Query("SELECT * FROM huddle_history WHERE id = :id")
    suspend fun getById(id: String): HuddleHistoryEntity?

    @Query(
        "SELECT id, title, participants_json, preview_json, stroke_count, started_at_epoch_millis, " +
            "updated_at_epoch_millis FROM huddle_history ORDER BY updated_at_epoch_millis DESC, id DESC " +
            "LIMIT :limit",
    )
    fun observeSummaries(limit: Int): Flow<List<HuddleHistorySummaryEntity>>

    @Upsert
    suspend fun upsert(entity: HuddleHistoryEntity)
}
