package com.kotlinfoundation.koko.data.source.local.dao

import androidx.room3.Dao
import androidx.room3.Query
import androidx.room3.Upsert
import com.kotlinfoundation.koko.data.source.local.entity.PeerProfileEntity
import kotlinx.coroutines.flow.Flow

@Dao
interface PeerProfileDao {
    @Query("SELECT * FROM peer_profile WHERE slot = 0 LIMIT 1")
    suspend fun getOwn(): PeerProfileEntity?

    @Query("SELECT * FROM peer_profile WHERE slot = 0 LIMIT 1")
    fun observeOwn(): Flow<PeerProfileEntity?>

    @Upsert
    suspend fun upsert(entity: PeerProfileEntity)
}
