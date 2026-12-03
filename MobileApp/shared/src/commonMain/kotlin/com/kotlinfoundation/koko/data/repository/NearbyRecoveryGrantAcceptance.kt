package com.kotlinfoundation.koko.data.repository

import com.kotlinfoundation.koko.data.source.nearby.RecoveryGrant
import com.kotlinfoundation.koko.data.source.nearby.RecoveryGrantAck
import com.kotlinfoundation.koko.domain.model.CanvasRecoveryBallot
import com.kotlinfoundation.koko.domain.model.nearby.NearbyCrashRecoveryStage
import com.kotlinfoundation.koko.domain.model.nearby.NearbyCrashRecoveryState
import com.kotlinfoundation.koko.domain.model.nearby.NearbyPerson
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeout
import kotlin.time.Duration.Companion.milliseconds

/** A delivery-order race cannot consume a successor credential before its durable decision has been learnt. */
internal class NearbyRecoveryGrantAcceptance(
    private val owner: NearbyCrashRecovery,
) {
    suspend fun receive(
        context: NearbyCrashRecoveryContext,
        person: NearbyPerson,
        message: RecoveryGrant,
    ) = with(owner) {
        require(message.candidateId == person.profile.id && message.sequence >= 0)
        requireHandoffCredential(message.credential)
        val ballot = CanvasRecoveryBallot(message.round, message.candidateId)
        val exactActivity = context.value?.document?.id == message.activityId && context.leaderProfileId == person.profile.id
        if (context.acceptedBallot != ballot || !exactActivity) return@with
        if (context.grantedActivityId == message.activityId) {
            directory.send(person.endpointId, message.ack())
        } else if (context.grantJob?.isActive != true) {
            context.grantJob =
                launchRecovery {
                    try {
                        withTimeout(RECOVERY_ROUND_TIMEOUT_MILLIS.milliseconds) {
                            context.durability.filterNotNull().first { row ->
                                val sameTerm = row.acceptedRound == ballot.round && row.acceptedCandidateId == ballot.candidateId
                                sameTerm && row.committedSequence >= message.sequence
                            }
                        }
                        binding.beforeReplacement()
                        operations.withLock {
                            require(!context.retired && context.promisedBallot == ballot)
                            require(context.value?.document?.id == message.activityId && context.value?.terminal == null)
                            binding.rebind(
                                NearbyCrashRecoveryRebind(message.activityId, person.profile.id, person.endpointId, message.credential),
                            )
                            context.grantedActivityId = message.activityId
                            context.active = true
                            active = context
                            context.lastLeaderContact = nowMillis()
                            mutable.value =
                                NearbyCrashRecoveryState(
                                    context.configuration.groupId,
                                    NearbyCrashRecoveryStage.ACTIVE,
                                    person.profile.id,
                                    context.committedVoters.size,
                                    context.configuration.quorum,
                                )
                            binding.resume()
                            directory.send(person.endpointId, message.ack())
                        }
                    } finally {
                        operations.withLock { context.grantJob = null }
                    }
                }
        }
    }
}

private fun RecoveryGrant.ack() = RecoveryGrantAck(groupId, activityId, round, candidateId)
