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

    /** Every chosen profile must have participated; additional former members, names and order do not restrict the match. */
    @Suppress("AndroidUnresolvedRoomSqlReference") // SQLite JSON1 json_each.value is covered by real database membership tests.
    @Query(
        "SELECT id, title, kind, owner_id, participants_json, element_count, started_at_epoch_millis, " +
            "updated_at_epoch_millis, preview_json FROM canvas_saved_work WHERE kind = 'HUDDLE' " +
            "AND (SELECT count(DISTINCT json_extract(member.value, '$.id')) FROM json_each(participants_json) AS member " +
            "WHERE json_extract(member.value, '$.id') IN (:participantIds)) = :participantCount " +
            "AND (:beforeUpdatedAt IS NULL OR updated_at_epoch_millis < :beforeUpdatedAt " +
            "OR (updated_at_epoch_millis = :beforeUpdatedAt AND id < :beforeId)) " +
            "ORDER BY updated_at_epoch_millis DESC, id DESC LIMIT :limit",
    )
    suspend fun groupSummaries(
        participantIds: List<String>,
        participantCount: Int,
        beforeUpdatedAt: Long?,
        beforeId: String?,
        limit: Int,
    ): List<CanvasSavedWorkSummaryEntity>

    @Upsert
    suspend fun upsert(entity: CanvasSavedWorkEntity)

    @Query("DELETE FROM canvas_saved_work WHERE id = :id")
    suspend fun deleteById(id: String)
}
