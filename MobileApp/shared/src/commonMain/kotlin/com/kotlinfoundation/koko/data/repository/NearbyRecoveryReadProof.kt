package com.kotlinfoundation.koko.data.repository

import com.benasher44.uuid.uuid4
import com.kotlinfoundation.koko.data.source.nearby.CanvasAssetRequest
import com.kotlinfoundation.koko.data.source.nearby.CanvasFileRequest
import com.kotlinfoundation.koko.data.source.nearby.CanvasGameRequest
import com.kotlinfoundation.koko.data.source.nearby.CanvasSnapshotRequest
import com.kotlinfoundation.koko.data.source.nearby.CanvasWireMessage
import com.kotlinfoundation.koko.data.source.nearby.RecoveryReadRequest
import com.kotlinfoundation.koko.domain.model.CanvasRecoveryBallot
import com.kotlinfoundation.koko.domain.model.canvas.CanvasReplicatedEdit
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeout
import kotlin.time.Duration.Companion.milliseconds

/** A new read grant is ordered with durable writes; a disconnected former host cannot mint one from cached readiness. */
internal data class NearbyRecoveryReadProof(
    val groupId: String,
    val ballot: CanvasRecoveryBallot,
    val sequence: Long,
    val activityId: String,
)

internal suspend fun NearbyCrashRecovery.authorizeRead(actorId: String): NearbyRecoveryReadProof =
    transitions.withLock {
        val context =
            operations.withLock {
                val current = requireNotNull(active)
                require(actorId in current.configuration.profileIds) { "Accept this activity before reading it." }
                current
            }
        val document = operations.withLock { binding.document() }
        replication.edit(CanvasReplicatedEdit(uuid4().toString(), actorId, document, document))
        operations.withLock {
            require(active === context && !context.retired && context.active)
            val row = requireNotNull(context.row)
            require(context.promisedBallot == context.acceptedBallot)
            val ballot = requireNotNull(context.acceptedBallot)
            NearbyRecoveryReadProof(context.configuration.groupId, ballot, row.committedSequence, document.id)
        }
    }

internal suspend fun NearbyCrashRecovery.authorizeProviderRead(): NearbyRecoveryReadProof {
    val context = operations.withLock { requireNotNull(active) }
    if (context.selfId == context.leaderProfileId) return authorizeRead(context.selfId)
    val requestId = uuid4().toString()
    val pending = NearbyRecoveryReadAwaiter()
    operations.withLock {
        require(context.reads.size < MAX_PENDING_READS) { "Too many pending shared read grants." }
        context.reads[requestId] = pending
    }
    try {
        send(context, requireNotNull(context.leaderProfileId), RecoveryReadRequest(context.configuration.groupId, requestId))
        return withTimeout(RECOVERY_ROUND_TIMEOUT_MILLIS.milliseconds) { pending.complete.await() }
    } finally {
        operations.withLock { context.reads.remove(requestId) }
    }
}

/** Caller still holds native admission ownership when consuming the proof. */
internal fun NearbyCrashRecovery.requireReadProof(proof: NearbyRecoveryReadProof) {
    val context = requireNotNull(active)
    require(!context.retired && context.active && context.configuration.groupId == proof.groupId)
    require(context.promisedBallot == proof.ballot && context.row?.acceptedSequence?.let { it >= proof.sequence } == true)
    require(binding.document().id == proof.activityId && context.value?.terminal == null)
}

private const val MAX_PENDING_READS = 8

internal fun CanvasWireMessage.requiresRecoveryReadBarrier(): Boolean =
    when (this) {
        is CanvasSnapshotRequest, is CanvasAssetRequest, is CanvasFileRequest, is CanvasGameRequest -> true
        else -> false
    }
