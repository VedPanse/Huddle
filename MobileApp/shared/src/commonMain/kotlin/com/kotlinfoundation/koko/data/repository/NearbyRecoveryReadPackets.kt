package com.kotlinfoundation.koko.data.repository

import com.kotlinfoundation.koko.data.source.nearby.NearbyCrashRecoveryCodec
import com.kotlinfoundation.koko.data.source.nearby.RecoveryReadGrant
import com.kotlinfoundation.koko.data.source.nearby.RecoveryReadRequest
import com.kotlinfoundation.koko.domain.model.CanvasRecoveryBallot
import com.kotlinfoundation.koko.domain.model.CanvasRecoveryCheckpoint
import com.kotlinfoundation.koko.domain.model.drawing.requireValidDrawingId
import com.kotlinfoundation.koko.domain.model.nearby.NearbyPerson
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.sync.withLock

/** Guest attachment providers ask the current majority host for a fresh ordered grant before releasing bytes. */
internal class NearbyRecoveryReadPackets(
    private val owner: NearbyCrashRecovery,
) {
    fun request(
        context: NearbyCrashRecoveryContext,
        person: NearbyPerson,
        message: RecoveryReadRequest,
    ) = with(owner) {
        requireValidDrawingId(message.requestId)
        require(context.selfId == context.leaderProfileId && context.active)
        launchRecovery {
            transitions.withLock {
                replication.read(context, message.requestId, person.profile.id)
                operations.withLock {
                    val row = requireNotNull(context.row)
                    require(context.value?.operationId == message.requestId && context.value?.actorId == person.profile.id)
                    require(context.promisedBallot == context.acceptedBallot && row.acceptedSequence == row.committedSequence)
                    directory.send(
                        person.endpointId,
                        RecoveryReadGrant(
                            context.configuration.groupId,
                            message.requestId,
                            row.acceptedRound,
                            row.acceptedCandidateId,
                            row.acceptedSequence,
                            row.acceptedValueSha256,
                            context.committedVoters.toList(),
                        ),
                    )
                }
            }
        }
    }

    fun grant(
        context: NearbyCrashRecoveryContext,
        person: NearbyPerson,
        message: RecoveryReadGrant,
    ) {
        val pending = context.reads[message.requestId] ?: return
        require(message.candidateId == person.profile.id)
        val ballot = CanvasRecoveryBallot(message.round, message.candidateId)
        if (ballot < requireNotNull(context.promisedBallot)) return
        require(person.profile.id == context.leaderProfileId)
        require(context.configuration.hasQuorum(message.voters) && message.voters.distinct().size == message.voters.size)
        require(message.voters.all { it in context.configuration.profileIds })
        require(ballot == context.promisedBallot)
        pending.grant = message
        learn(context, requireNotNull(context.row))
    }

    fun learn(
        context: NearbyCrashRecoveryContext,
        row: CanvasRecoveryCheckpoint,
    ) {
        if (context.reads.isEmpty() || row.acceptedValueJson.isEmpty()) return
        val value = NearbyCrashRecoveryCodec.value(row.acceptedValueJson)
        context.reads[value.operationId]?.takeIf { value.actorId == context.selfId }?.let { pending ->
            pending.acceptedHash = row.acceptedValueSha256
            pending.sequence = row.acceptedSequence
        }
        context.reads.values.forEach { pending ->
            pending.grant?.let { grant ->
                if (grant.valueSha256 == pending.acceptedHash && grant.sequence == pending.sequence) {
                    pending.complete.complete(
                        NearbyRecoveryReadProof(
                            context.configuration.groupId,
                            CanvasRecoveryBallot(grant.round, grant.candidateId),
                            grant.sequence,
                            value.document.id,
                        ),
                    )
                }
            }
        }
    }
}

internal class NearbyRecoveryReadAwaiter {
    val complete = CompletableDeferred<NearbyRecoveryReadProof>()
    var grant: RecoveryReadGrant? = null
    var acceptedHash: String? = null
    var sequence = -1L
}
