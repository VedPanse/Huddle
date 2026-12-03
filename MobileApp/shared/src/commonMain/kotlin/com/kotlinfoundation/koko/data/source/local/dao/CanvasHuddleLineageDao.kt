package com.kotlinfoundation.koko.data.source.local.dao

import androidx.room3.Dao
import androidx.room3.Insert
import androidx.room3.Query
import androidx.room3.Transaction
import com.kotlinfoundation.koko.data.source.local.entity.CanvasHuddleLineageEntity
import kotlinx.coroutines.flow.Flow

@Dao
abstract class CanvasHuddleLineageDao {
    @Query("SELECT * FROM canvas_huddle_lineage WHERE id = :id")
    abstract suspend fun getById(id: String): CanvasHuddleLineageEntity?

    @Query("SELECT * FROM canvas_huddle_lineage WHERE id = :id AND owner_id = :ownerId")
    abstract fun observe(
        id: String,
        ownerId: String,
    ): Flow<CanvasHuddleLineageEntity?>

    @Insert
    abstract suspend fun insert(entity: CanvasHuddleLineageEntity)

    /** A repeated admitted snapshot may confirm a lineage, but cannot replace a known canvas's identity. */
    @Transaction
    open suspend fun accept(entity: CanvasHuddleLineageEntity): CanvasHuddleLineageEntity {
        val previous = getById(entity.id)
        return if (previous == null) {
            insert(entity)
            entity
        } else {
            require(
                previous.ownerId == entity.ownerId && previous.hostProfileId == entity.hostProfileId &&
                    previous.ancestorsJson == entity.ancestorsJson,
            ) { "The admitted huddle ancestry conflicts with an earlier accepted snapshot." }
            previous
        }
    }
}
