package com.kotlinfoundation.koko.data.source.local.dao

import androidx.room3.Dao
import androidx.room3.Delete
import androidx.room3.Query
import androidx.room3.Upsert
import com.kotlinfoundation.koko.data.source.local.entity.CanvasRecoveryCheckpointEntity
import kotlinx.coroutines.flow.Flow

@Dao
interface CanvasRecoveryCheckpointDao {
    @Query("SELECT * FROM canvas_recovery_checkpoint WHERE id = :id")
    suspend fun getById(id: String): CanvasRecoveryCheckpointEntity?

    @Query("SELECT * FROM canvas_recovery_checkpoint WHERE id = :id")
    fun getByIdFlow(id: String): Flow<CanvasRecoveryCheckpointEntity?>

    @Query("SELECT * FROM canvas_recovery_checkpoint")
    fun getAllFlow(): Flow<List<CanvasRecoveryCheckpointEntity>>

    @Query("SELECT * FROM canvas_recovery_checkpoint")
    suspend fun getAll(): List<CanvasRecoveryCheckpointEntity>

    @Query("SELECT COUNT(*) FROM canvas_recovery_checkpoint WHERE accepted_value_json != ''")
    suspend fun count(): Int

    @Query(
        "SELECT * FROM canvas_recovery_checkpoint WHERE owner_profile_id = :ownerId AND committed_sequence >= 0 " +
            "AND committed_value_json != '' ORDER BY id LIMIT 1 OFFSET :offset",
    )
    suspend fun retained(
        ownerId: String,
        offset: Int,
    ): CanvasRecoveryCheckpointEntity?

    @Upsert
    suspend fun upsert(entity: CanvasRecoveryCheckpointEntity)

    @Query("DELETE FROM canvas_recovery_checkpoint WHERE id = :id")
    suspend fun deleteById(id: String)

    @Delete
    suspend fun delete(entity: CanvasRecoveryCheckpointEntity)

    @Query("DELETE FROM canvas_recovery_checkpoint")
    suspend fun deleteAll()
}
