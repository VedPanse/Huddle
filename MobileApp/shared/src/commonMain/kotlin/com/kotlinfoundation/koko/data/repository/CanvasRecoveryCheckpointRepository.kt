package com.kotlinfoundation.koko.data.repository

import com.kotlinfoundation.koko.data.BackgroundExecutor
import com.kotlinfoundation.koko.data.source.local.dao.CanvasRecoveryCheckpointDao
import com.kotlinfoundation.koko.data.source.local.entity.toEntity
import com.kotlinfoundation.koko.data.source.local.entity.toModel
import com.kotlinfoundation.koko.domain.model.CanvasRecoveryAcceptance
import com.kotlinfoundation.koko.domain.model.CanvasRecoveryBallot
import com.kotlinfoundation.koko.domain.model.CanvasRecoveryCheckpoint
import com.kotlinfoundation.koko.domain.model.CanvasRecoveryLimits
import com.kotlinfoundation.koko.domain.model.CanvasRecoveryStatus
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlin.time.Clock

/**
 * Durable acceptor promises and accepted values. Native admission is checked by the coordinator first.
 * Every successful write completes before a caller may emit its vote; failures grant no authority.
 */
class CanvasRecoveryCheckpointRepository(
    private val dao: CanvasRecoveryCheckpointDao,
    private val executor: BackgroundExecutor,
    private val nowMillis: () -> Long = { Clock.System.now().toEpochMilliseconds() },
) {
    private val changes = Mutex()

    suspend fun get(groupId: String): Result<CanvasRecoveryCheckpoint?> =
        executor.execute {
            Result.success(dao.getById(groupId)?.toModel()?.also(CanvasRecoveryValidation::verifyHashes))
        }

    /** One full committed value at a time bounds restart salvage, independently of retained tombstones. */
    suspend fun retained(
        ownerId: String,
        offset: Int,
    ): Result<CanvasRecoveryCheckpoint?> =
        executor.execute {
            require(offset >= 0)
            Result.success(dao.retained(ownerId, offset)?.toModel()?.also(CanvasRecoveryValidation::verifyHashes))
        }

    /** Existing terminal/vote state is never overwritten by a replayed bootstrap or a restarted process. */
    suspend fun create(initial: CanvasRecoveryCheckpoint): Result<CanvasRecoveryCheckpoint> =
        executor.execute {
            changes.withLock {
                CanvasRecoveryValidation.verifyHashes(initial)
                val existing = dao.getById(initial.id)?.toModel()
                if (existing != null) {
                    CanvasRecoveryValidation.verifyHashes(existing)
                    require(existing == initial) { "This recovery group already has durable authority state." }
                    Result.success(existing)
                } else {
                    require(dao.count() < CanvasRecoveryLimits.MAX_GROUPS) { "This device has reached its retained recovery-group limit." }
                    require(initial.status == CanvasRecoveryStatus.FORMING && initial.committedSequence == -1L)
                    persist(initial)
                    Result.success(initial)
                }
            }
        }

    /** The promise is durable before the reply exposes an accepted value to a campaigning peer. */
    suspend fun promise(
        groupId: String,
        configurationSha256: String,
        ballot: CanvasRecoveryBallot,
    ): Result<CanvasRecoveryCheckpoint> =
        update(groupId, configurationSha256) { previous ->
            require(ballot >= previous.promisedBallot()) { "A newer recovery term has already been promised." }
            previous.copy(promisedRound = ballot.round, promisedCandidateId = ballot.candidateId, updatedAtEpochMillis = nowMillis())
        }

    suspend fun accept(proposal: CanvasRecoveryAcceptance): Result<CanvasRecoveryCheckpoint> =
        update(proposal.groupId, proposal.configurationSha256) { previous ->
            require(proposal.ballot >= previous.promisedBallot()) { "This recovery proposal has been fenced by a newer term." }
            require(proposal.sequence >= previous.committedSequence) { "A recovery proposal cannot erase a committed checkpoint." }
            val duplicate = proposal.ballot == previous.acceptedBallot() && proposal.sequence == previous.acceptedSequence
            if (duplicate) {
                require(proposal.valueSha256 == previous.acceptedValueSha256 && proposal.valueJson == previous.acceptedValueJson) {
                    "A recovery ballot/sequence cannot accept two different values."
                }
                previous
            } else {
                CanvasRecoveryValidation.validateProgress(previous, proposal)
                previous.copy(
                    promisedRound = proposal.ballot.round,
                    promisedCandidateId = proposal.ballot.candidateId,
                    acceptedRound = proposal.ballot.round,
                    acceptedCandidateId = proposal.ballot.candidateId,
                    acceptedSequence = proposal.sequence,
                    acceptedValueJson = proposal.valueJson,
                    acceptedValueSha256 = proposal.valueSha256,
                    updatedAtEpochMillis = nowMillis(),
                )
            }
        }

    /** Learners commit only the exact checkpoint they durably accepted, never a bare leader claim. */
    suspend fun committed(
        groupId: String,
        sequence: Long,
        valueSha256: String,
        status: CanvasRecoveryStatus = CanvasRecoveryStatus.ACTIVE,
    ): Result<CanvasRecoveryCheckpoint> =
        executor.execute {
            changes.withLock {
                val previous = load(groupId)
                require(status in COMMIT_STATUSES)
                val updated =
                    if (sequence <= previous.committedSequence) {
                        if (sequence == previous.committedSequence) require(valueSha256 == previous.committedValueSha256)
                        previous
                    } else {
                        CanvasRecoveryValidation.requireMutable(previous)
                        CanvasRecoveryValidation.requireCommitStatus(previous, status)
                        require(sequence == previous.acceptedSequence && valueSha256 == previous.acceptedValueSha256) {
                            "The committed checkpoint was not durably accepted on this device."
                        }
                        previous.copy(
                            committedSequence = sequence,
                            committedValueJson = previous.acceptedValueJson,
                            committedValueSha256 = valueSha256,
                            status = status,
                            updatedAtEpochMillis = nowMillis(),
                        )
                    }
                persist(updated)
                Result.success(updated)
            }
        }

    /** A local leave or completed authority transition cannot be undone by public rediscovery. */
    suspend fun fence(
        groupId: String,
        status: CanvasRecoveryStatus = CanvasRecoveryStatus.FENCED,
    ): Result<CanvasRecoveryCheckpoint> =
        executor.execute {
            changes.withLock {
                require(status in FENCE_STATUSES)
                val previous = load(groupId)
                val updated =
                    if (previous.status in
                        TERMINAL_RECOVERY_CHECKPOINT_STATUSES
                    ) {
                        previous
                    } else {
                        previous.copy(status = status, updatedAtEpochMillis = nowMillis())
                    }
                persist(updated)
                Result.success(updated)
            }
        }

    /** Caller has sealed/read back the exact source archive; terminal ballots remain permanently nonvoting. */
    internal suspend fun compact(
        groupId: String,
        archivedValueSha256: String,
    ): Result<Unit> =
        executor.execute {
            changes.withLock {
                val previous = load(groupId)
                require(previous.status in TERMINAL_RECOVERY_CHECKPOINT_STATUSES && previous.acceptedValueSha256 == archivedValueSha256)
                persist(previous.copy(acceptedValueJson = "", committedValueJson = "", updatedAtEpochMillis = nowMillis()))
                Result.success(Unit)
            }
        }

    private suspend fun update(
        groupId: String,
        configurationSha256: String,
        mutation: (CanvasRecoveryCheckpoint) -> CanvasRecoveryCheckpoint,
    ): Result<CanvasRecoveryCheckpoint> =
        executor.execute {
            changes.withLock {
                val previous = load(groupId)
                CanvasRecoveryValidation.requireMutable(previous)
                require(previous.configurationSha256 == configurationSha256) { "This recovery group has a different voting configuration." }
                val updated = mutation(previous)
                persist(updated)
                Result.success(updated)
            }
        }

    private suspend fun load(groupId: String): CanvasRecoveryCheckpoint =
        requireNotNull(
            dao.getById(groupId)?.toModel(),
        ) { "This recovery group is unavailable." }.also(CanvasRecoveryValidation::verifyHashes)

    private suspend fun persist(checkpoint: CanvasRecoveryCheckpoint) {
        CanvasRecoveryValidation.verifyHashes(checkpoint)
        dao.upsert(checkpoint.toEntity())
    }
}

internal fun CanvasRecoveryCheckpoint.promisedBallot() = CanvasRecoveryBallot(promisedRound, promisedCandidateId)

internal fun CanvasRecoveryCheckpoint.acceptedBallot() = CanvasRecoveryBallot(acceptedRound, acceptedCandidateId)

internal val TERMINAL_RECOVERY_CHECKPOINT_STATUSES =
    setOf(CanvasRecoveryStatus.TERMINAL, CanvasRecoveryStatus.LEFT, CanvasRecoveryStatus.HANDOFF_COMMITTED)
private val FENCE_STATUSES = setOf(CanvasRecoveryStatus.LEFT, CanvasRecoveryStatus.FENCED)
private val COMMIT_STATUSES = setOf(CanvasRecoveryStatus.ACTIVE, CanvasRecoveryStatus.TERMINAL, CanvasRecoveryStatus.HANDOFF_COMMITTED)
