package com.kotlinfoundation.koko.presentation.canvas

import com.kotlinfoundation.koko.data.repository.CanvasStorageRepository
import com.kotlinfoundation.koko.data.source.local.canvas.CanvasDocumentCodec
import com.kotlinfoundation.koko.data.source.local.canvas.CanvasReplayCodec
import com.kotlinfoundation.koko.domain.model.CanvasSavedWork
import com.kotlinfoundation.koko.domain.model.CanvasSavedWorkKind
import com.kotlinfoundation.koko.domain.model.SavedWorkLimits
import com.kotlinfoundation.koko.domain.model.canvas.CanvasDocument
import com.kotlinfoundation.koko.domain.model.canvas.CanvasReplay
import com.kotlinfoundation.koko.domain.model.drawing.Participant
import com.kotlinfoundation.koko.domain.model.withHistoricalParticipants
import com.kotlinfoundation.koko.util.canvas.canvasSha256
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlin.time.Duration.Companion.milliseconds

/**
 * Coalesces canonical checkpoints and bounded replay journals without retaining transient editor state.
 * A failed save leaves its checkpoint queued; a concurrent replacement is never removed by an older save.
 */
internal class CanvasCheckpointJournal(
    private val scope: CoroutineScope,
    private val storage: CanvasStorageRepository?,
    private val onError: (Throwable) -> Unit,
) {
    private val pending = linkedMapOf<String, CanvasSavedWork>()
    private val mutex = Mutex()
    private val startedAt = mutableMapOf<String, Long>()
    private val signatures = mutableMapOf<String, CheckpointSignature>()
    private val knownParticipants = mutableMapOf<String, List<Participant>>()
    private val replays = mutableMapOf<String, CanvasReplay>()
    private var scheduledWrite: Job? = null
    private var closed = false

    fun replay(documentId: String): CanvasReplay? = replays[documentId]

    fun restoreReplay(
        documentId: String,
        replay: CanvasReplay,
    ) {
        replays[documentId] = replay
    }

    /** Other journals are already encoded in pending/durable checkpoints and need no memory cache. */
    fun retainReplays(documentIds: Set<String>) {
        replays.keys.retainAll(documentIds)
    }

    // Checkpoint metadata/codecs may fail; retain the queue and report any Exception, while rethrowing cancellation.
    @Suppress("TooGenericExceptionCaught")
    fun record(
        document: CanvasDocument,
        kind: CanvasSavedWorkKind,
        force: Boolean = false,
        metadata: () -> Metadata,
    ): Result<Unit> {
        if (storage == null) return Result.success(Unit)
        return try {
            require(document.id in pending || pending.size < MAX_PENDING_CHECKPOINTS) {
                "Saved canvases are waiting for storage. Free some device space before starting another."
            }
            val metadata = metadata()
            val saved = metadata.saved
            val ownerId = metadata.ownerId
            val participants = metadata.participants
            val time = metadata.time
            val visibleDocumentIds = metadata.visibleDocumentIds
            val currentPeople = participants.ifEmpty { listOf(Participant(ownerId, "You")) }
            val people =
                if (kind == CanvasSavedWorkKind.HUDDLE) {
                    val currentIds = currentPeople.map { it.id }.toSet()
                    (currentPeople + knownParticipants[document.id].orEmpty().filterNot { it.id in currentIds }).take(
                        SavedWorkLimits.MAX_PARTICIPANTS,
                    )
                } else {
                    currentPeople
                }
            val signature = CheckpointSignature(document.revision, document.generation, kind, people)
            val previous = signatures[document.id]
            val notStale = previous == null || (document.revision >= previous.revision && document.generation >= previous.generation)
            require(!force || notStale) { "A newer native checkpoint was already observed. Refresh before sealing this canvas." }
            if (notStale && (force || previous != signature)) {
                val replayJson = encodeReplay(document)
                val work =
                    CanvasSavedWork(
                        id = document.id,
                        title = document.checkpointTitle(saved, people),
                        kind = kind,
                        ownerId = ownerId,
                        participants = people,
                        documentJson = CanvasDocumentCodec.encode(document),
                        startedAtEpochMillis = saved?.startedAtEpochMillis ?: startedAt.getOrPut(document.id) { time },
                        updatedAtEpochMillis = time,
                        assetIds = document.assetIds.sorted(),
                        replayJson = replayJson,
                    )
                val pendingBytes = pending.values.filterNot { it.id == work.id }.sumOf { it.checkpointBytes() }
                require(pendingBytes + work.checkpointBytes() <= MAX_PENDING_CHECKPOINT_BYTES) {
                    "Saved canvases are waiting for storage. Free some device space before continuing."
                }
                pending[document.id] = work
                signatures[document.id] = signature
                knownParticipants[document.id] = people
                retainReplays(visibleDocumentIds)
                scheduleWrite()
            }
            Result.success(Unit)
        } catch (error: Exception) {
            if (error is CancellationException) throw error
            onError(error)
            Result.failure(error)
        }
    }

    /** Force-records this exact accepted document and verifies its durable readback before authority can move. */
    suspend fun seal(
        document: CanvasDocument,
        metadata: () -> Metadata,
    ): Result<Unit> {
        val repository = storage ?: return Result.failure(IllegalStateException("Canvas storage is unavailable."))
        val recorded = record(document, CanvasSavedWorkKind.HUDDLE, force = true, metadata = metadata)
        return if (recorded.isFailure) {
            recorded
        } else {
            val expected = requireNotNull(pending[document.id])
            scheduledWrite?.cancel()
            scheduledWrite = null
            mutex.withLock { SealedCheckpoints(this).save(repository, expected) }
        }
    }

    private class SealedCheckpoints(
        private val owner: CanvasCheckpointJournal,
    ) {
        // Durable IO/codec failures belong to this checkpoint attempt; a retry records fresh metadata and content.
        @Suppress("TooGenericExceptionCaught")
        suspend fun save(
            repository: CanvasStorageRepository,
            expected: CanvasSavedWork,
        ): Result<Unit> =
            try {
                val normalized = expected.withHistoricalParticipants(repository.get(expected.id).getOrThrow())
                repository.save(normalized).getOrThrow()
                val saved =
                    repository.get(expected.id).getOrThrow()
                        ?: error("The sealed canvas could not be read back from storage.")
                requireReadback(normalized, saved)
                if (owner.pending[expected.id] === expected) owner.pending.remove(expected.id)
                Result.success(Unit)
            } catch (error: Exception) {
                if (error is CancellationException) throw error
                Result.failure(error)
            }

        private fun requireReadback(
            expected: CanvasSavedWork,
            saved: CanvasSavedWork,
        ) {
            val expectedDocument = CanvasDocumentCodec.decode(expected.documentJson)
            val savedDocument = CanvasDocumentCodec.decode(saved.documentJson)
            val sameCheckpoint =
                expectedDocument.revision == savedDocument.revision && expectedDocument.generation == savedDocument.generation
            val sameDocument = expected.id == saved.id && expectedDocument.id == savedDocument.id
            val sameBytes = canvasSha256(expected.documentJson.encodeToByteArray()) == canvasSha256(saved.documentJson.encodeToByteArray())
            require(sameDocument && sameCheckpoint && sameBytes) { "The saved canvas does not match the sealed checkpoint." }
            val sameOwner = saved.kind == CanvasSavedWorkKind.HUDDLE && saved.ownerId == expected.ownerId
            require(sameOwner && saved.participants == expected.participants) {
                "The saved canvas does not match the sealed activity membership."
            }
        }
    }

    /** Cancels coalescing before a deliberate leave/open operation waits for all queued saves. */
    suspend fun flush(): Result<Unit> {
        scheduledWrite?.cancel()
        scheduledWrite = null
        return flushPending()
    }

    /** Stops new scheduled work; the runtime may still perform its final noncancellable flush. */
    fun close() {
        closed = true
        scheduledWrite?.cancel()
    }

    private fun encodeReplay(document: CanvasDocument): String =
        try {
            val replay = CanvasReplayCodec.appendBounded(replays[document.id], document)
            replays[document.id] = replay
            CanvasReplayCodec.encode(replay)
        } catch (_: IllegalArgumentException) {
            // Optional replay overhead must never prevent the canonical document checkpoint.
            replays.remove(document.id)
            ""
        }

    private fun scheduleWrite() {
        if (scheduledWrite?.isActive == true || closed) return
        scheduledWrite =
            scope.launch {
                delay(CHECKPOINT_COALESCE_MILLIS.milliseconds)
                val result = flushPending()
                result.onFailure(onError)
                scheduledWrite = null
                if (result.isSuccess && pending.isNotEmpty()) scheduleWrite()
            }
    }

    private suspend fun flushPending(): Result<Unit> =
        mutex.withLock {
            val repository = storage ?: return@withLock Result.success(Unit)
            for (work in pending.values.toList()) {
                val result = repository.save(work)
                if (result.isFailure) return@withLock result
                if (pending[work.id] === work) pending.remove(work.id)
            }
            Result.success(Unit)
        }

    private fun CanvasSavedWork.checkpointBytes(): Long =
        documentJson.encodeToByteArray().size.toLong() + replayJson.encodeToByteArray().size

    /** Evaluated only after the queue budget check, within the checkpoint's error boundary. */
    data class Metadata(
        val saved: CanvasSavedWork?,
        val ownerId: String,
        val participants: List<Participant>,
        val time: Long,
        val visibleDocumentIds: Set<String>,
    )

    private data class CheckpointSignature(
        val revision: Long,
        val generation: Long,
        val kind: CanvasSavedWorkKind,
        val participants: List<Participant>,
    )
}

private const val MAX_PENDING_CHECKPOINTS = 100
private const val MAX_SAVED_TITLE_LENGTH = 160
private const val MAX_PENDING_CHECKPOINT_BYTES = 32L * 1024 * 1024
private const val CHECKPOINT_COALESCE_MILLIS = 500L

private fun CanvasDocument.checkpointTitle(
    saved: CanvasSavedWork?,
    people: List<Participant>,
): String = title.ifEmpty { saved?.title ?: people.take(2).joinToString(" & ") { it.name }.take(MAX_SAVED_TITLE_LENGTH) }
