package com.kotlinfoundation.koko.data.repository

import com.kotlinfoundation.koko.data.source.nearby.NearbyHostedActivity
import com.kotlinfoundation.koko.domain.model.drawing.DrawingBoard
import com.kotlinfoundation.koko.domain.model.drawing.DrawingRoomState
import com.kotlinfoundation.koko.domain.model.drawing.Participant
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlin.time.Duration.Companion.milliseconds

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

    /** Remembers acceptance only for an open canvas; waiting studios never enter the save queue. */
    fun queueAccepted(
        hosted: NearbyHostedActivity?,
        client: NearbyClientActivity?,
        previousActivityId: String?,
        room: DrawingRoomState,
    ): String? {
        val activityId = acceptedHistoryActivityId(hosted, client, previousActivityId, room).takeIf { isEnabled }
        if (activityId != null) queue(activityId, room)
        return activityId ?: previousActivityId
    }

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
                delay(CHECKPOINT_DEBOUNCE_MILLIS.milliseconds)
                operations.withLock {
                    scheduledWrite = null
                    flushPending().onFailure(showError)
                }
            }
    }

    fun requireCapacity(activityId: String?) {
        require(repository == null || (activityId != null && activityId in pending) || pending.size < MAX_PENDING_CHECKPOINTS) {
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
        // Keep descriptive field names for records beyond the three-entry destructuring convention.
        @Suppress("DestructuringDeclaration")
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

private const val CHECKPOINT_DEBOUNCE_MILLIS = 500L
private const val MAX_PENDING_CHECKPOINTS = 100
