package com.kotlinfoundation.koko.data.repository

import com.kotlinfoundation.koko.data.BackgroundExecutor
import com.kotlinfoundation.koko.data.source.local.HuddleHistoryCodec
import com.kotlinfoundation.koko.data.source.local.dao.HuddleHistoryDao
import com.kotlinfoundation.koko.domain.model.HuddleHistory
import com.kotlinfoundation.koko.domain.model.HuddleHistorySummary
import com.kotlinfoundation.koko.domain.model.drawing.DrawingBoard
import com.kotlinfoundation.koko.domain.model.drawing.Participant
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlin.time.Clock

/** Retains accepted activities locally, querying small previews in explicitly requested pages. */
class HuddleHistoryRepository(
    private val dao: HuddleHistoryDao,
    private val backgroundExecutor: BackgroundExecutor,
    private val nowEpochMillis: () -> Long = { Clock.System.now().toEpochMilliseconds() },
) {
    private val edits = Mutex()

    fun observeHistory(limit: Int = 20): Flow<List<HuddleHistorySummary>> {
        require(limit > 0) { "The history page size must be positive." }
        return dao
            .observeSummaries(limit)
            .map { rows -> rows.map(HuddleHistoryCodec::summary) }
            .flowOn(backgroundExecutor.scope)
    }

    suspend fun get(id: String): Result<HuddleHistory?> =
        backgroundExecutor.execute {
            Result.success(dao.getById(id)?.let(HuddleHistoryCodec::decode))
        }

    /** Stale checkpoints cannot replace a later accepted revision. A resume preserves the start date. */
    suspend fun save(
        activityId: String,
        participants: List<Participant>,
        board: DrawingBoard,
        startedAtEpochMillis: Long? = null,
    ): Result<Unit> =
        backgroundExecutor.execute {
            edits.withLock {
                val previous = dao.getById(activityId)
                if (previous != null && previous.boardRevision > board.revision) return@withLock Result.success(Unit)
                val known = previous?.let { HuddleHistoryCodec.participants(it.participantsJson) }.orEmpty()
                val currentIds = participants.map { it.id }.toSet()
                val people = (participants + known.filterNot { it.id in currentIds }).take(48)
                val now = timestamp()
                val started = previous?.startedAtEpochMillis ?: startedAtEpochMillis ?: now
                val updated = maxOf(now, started, previous?.updatedAtEpochMillis ?: 0)
                val title = people.take(2).joinToString(" & ") { it.name }
                val history = HuddleHistory(activityId, title, people, board, started, updated)
                dao.upsert(HuddleHistoryCodec.encode(history))
                Result.success(Unit)
            }
        }

    internal fun timestamp(): Long = nowEpochMillis().also { require(it >= 0) { "The archive clock is invalid." } }
}
