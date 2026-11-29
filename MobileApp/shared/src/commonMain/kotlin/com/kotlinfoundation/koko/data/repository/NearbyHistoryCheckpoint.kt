package com.kotlinfoundation.koko.data.repository

import com.kotlinfoundation.koko.domain.model.drawing.DrawingBoard
import com.kotlinfoundation.koko.domain.model.drawing.DrawingRoomState
import com.kotlinfoundation.koko.domain.model.drawing.Participant
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * Coalesces accepted activity checkpoints while retaining failed writes for a later flush.
 * Admission and lifecycle order stay with the repository; all access uses its operation lock.
 */
internal class NearbyHistoryCheckpoint(
    private val repository: HuddleHistoryRepository?,
    private val scope: CoroutineScope,
    private val operations: Mutex,
    private val isClosing: () -> Boolean,
    private val showError: (Throwable) -> Unit,
) {
    private val pending = linkedMapOf<String, PendingArchive>()
    private var scheduledWrite: Job? = null

    val isEnabled: Boolean get() = repository != null

    /** The caller must first verify that this activity has explicitly admitted the local person. */
    fun queue(
        activityId: String,
        room: DrawingRoomState,
    ) {
        val archive = repository ?: return
        val previous = pending[activityId]
        val currentIds = room.participants.map { it.id }.toSet()
        val people = (room.participants + previous?.participants.orEmpty().filterNot { it.id in currentIds }).take(48)
        pending[activityId] =
            PendingArchive(
                activityId,
                people,
                room.board,
                previous?.startedAtEpochMillis ?: archive.timestamp(),
            )
        if (scheduledWrite?.isActive == true || isClosing()) return
        scheduledWrite =
            scope.launch {
                delay(500)
                operations.withLock {
                    scheduledWrite = null
                    flushPending().onFailure(showError)
                }
            }
    }

    fun requireCapacity(activityId: String?) {
        require(repository == null || (activityId != null && activityId in pending) || pending.size < 100) {
            "Past huddles could not be saved. Free some device storage before starting another huddle."
        }
    }

    suspend fun flushNow(): Result<Unit> {
        scheduledWrite?.cancel()
        scheduledWrite = null
        return flushPending()
    }

    private suspend fun flushPending(): Result<Unit> {
        val archive = repository ?: return Result.success(Unit)
        var failure: Throwable? = null
        for (checkpoint in pending.values.toList()) {
            val result = archive.save(checkpoint.id, checkpoint.participants, checkpoint.board, checkpoint.startedAtEpochMillis)
            if (result.isSuccess) pending.remove(checkpoint.id) else failure = failure ?: result.exceptionOrNull()
        }
        return failure?.let { Result.failure(it) } ?: Result.success(Unit)
    }

    private data class PendingArchive(
        val id: String,
        val participants: List<Participant>,
        val board: DrawingBoard,
        val startedAtEpochMillis: Long,
    )
}
