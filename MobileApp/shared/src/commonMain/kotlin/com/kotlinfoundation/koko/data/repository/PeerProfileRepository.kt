package com.kotlinfoundation.koko.data.repository

import com.benasher44.uuid.uuid4
import com.kotlinfoundation.koko.data.BackgroundExecutor
import com.kotlinfoundation.koko.data.source.local.dao.PeerProfileDao
import com.kotlinfoundation.koko.data.source.local.entity.toEntity
import com.kotlinfoundation.koko.data.source.local.entity.toModel
import com.kotlinfoundation.koko.domain.model.OrbColor
import com.kotlinfoundation.koko.domain.model.PeerProfile
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/** Persists only this device's public profile; no discovered person's data is stored. */
class PeerProfileRepository(
    private val dao: PeerProfileDao,
    private val backgroundExecutor: BackgroundExecutor,
) {
    private val edits = Mutex()
    val profile: Flow<PeerProfile?> = dao.observeOwn().map { it?.toModel() }

    suspend fun load(): Result<PeerProfile?> = backgroundExecutor.execute { Result.success(dao.getOwn()?.toModel()) }

    suspend fun save(
        name: String,
        photoBytes: List<Byte>,
        orbColor: OrbColor = OrbColor.EMERALD,
    ): Result<PeerProfile> =
        backgroundExecutor.execute {
            edits.withLock {
                val saved = PeerProfile(dao.getOwn()?.id ?: uuid4().toString(), name.trim(), photoBytes.toList(), orbColor)
                dao.upsert(saved.toEntity())
                Result.success(saved)
            }
        }
}
