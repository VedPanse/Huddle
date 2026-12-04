package com.kotlinfoundation.koko.data.repository

import com.kotlinfoundation.koko.data.source.nearby.RecoveryArm
import com.kotlinfoundation.koko.data.source.nearby.RecoveryCommit
import com.kotlinfoundation.koko.domain.model.CanvasRecoveryBallot
import com.kotlinfoundation.koko.domain.model.CanvasRecoveryStatus
import com.kotlinfoundation.koko.domain.model.drawing.RoomConnectionStatus
import com.kotlinfoundation.koko.domain.model.nearby.NearbyActivityPhase
import com.kotlinfoundation.koko.domain.model.nearby.NearbyCrashRecoveryStage
import com.kotlinfoundation.koko.domain.model.nearby.NearbyCrashRecoveryState
import com.kotlinfoundation.koko.domain.model.nearby.NearbyPerson
import kotlinx.coroutines.sync.withLock

/** Learning never overwrites a later accepted checkpoint, nor turns a bare heartbeat into a durable decision. */
internal class NearbyCrashRecoveryLearner(
    private val owner: NearbyCrashRecovery,
) {
    private val reads = NearbyRecoveryReadPackets(owner)
    private val children = NearbyRecoveryChildren(owner)

    fun arm(
        context: NearbyCrashRecoveryContext,
        person: NearbyPerson,
        message: RecoveryArm,
    ) = with(owner) {
        require(person.endpointId == context.sourceEndpoint && context.configuration.hasQuorum(message.voters))
        require(message.voters.distinct().size == message.voters.size && message.voters.all { it in context.configuration.profileIds })
        val row = requireNotNull(context.row)
        if (row.acceptedSequence > 0 || context.promisedBallot != context.acceptedBallot) return@with
        require(row.acceptedValueSha256 == message.valueSha256 && context.announced)
        val parent = context.configuration.parentGroupId?.let { contexts[it] }
        if (parent != null) validateParent(context, parent, message)
        launchRecovery {
            if (parent != null) {
                val old = requireNotNull(parent.row)
                checkpoints
                    .committed(
                        parent.configuration.groupId,
                        old.acceptedSequence,
                        old.acceptedValueSha256,
                        CanvasRecoveryStatus.TERMINAL,
                    ).getOrThrow()
                sealTerminal(parent)
            }
            val committed = checkpoints.committed(context.configuration.groupId, row.acceptedSequence, row.acceptedValueSha256).getOrThrow()
            operations.withLock {
                if (context.retired || contexts[context.configuration.groupId] !== context) return@withLock
                context.install(committed)
                reads.learn(context, committed)
                context.active = true
                context.votingReady.complete(Unit)
                context.lastLeaderContact = nowMillis()
                active?.takeIf { it !== context }?.retired = true
                active = context
                mutable.value =
                    NearbyCrashRecoveryState(
                        context.configuration.groupId,
                        NearbyCrashRecoveryStage.ACTIVE,
                        context.leaderProfileId,
                        message.voters.size,
                        context.configuration.quorum,
                    )
                binding.resume()
            }
        }
    }

    fun commit(
        context: NearbyCrashRecoveryContext,
        person: NearbyPerson,
        message: RecoveryCommit,
    ) = with(owner) {
        require(person.profile.id == message.candidateId)
        require(context.configuration.hasQuorum(message.voters) && message.voters.distinct().size == message.voters.size)
        require(message.voters.all { it in context.configuration.profileIds })
        val row = requireNotNull(context.row)
        val ballot = CanvasRecoveryBallot(message.round, message.candidateId)
        if (ballot != context.acceptedBallot || row.acceptedSequence != message.sequence ||
            row.acceptedValueSha256 != message.valueSha256
        ) {
            return@with
        }
        val value = requireNotNull(context.value)
        val status = value.recoveryCommitStatus()
        launchRecovery {
            val committed = checkpoints.committed(context.configuration.groupId, message.sequence, message.valueSha256, status).getOrThrow()
            if (value.sources.isNotEmpty()) promoteArchives(context, value, committed)
            operations.withLock {
                if (context.retired) return@withLock
                context.install(committed)
                if (context.promisedBallot == ballot && context.acceptedBallot == ballot &&
                    context.row?.committedValueSha256 == message.valueSha256
                ) {
                    context.needsRepair = false
                }
                context.lastLeaderContact = nowMillis()
                context.committedVoters = message.voters.toSet()
                reads.learn(context, committed)
                if (value.terminal != null) {
                    context.active = false
                    mutable.value = mutable.value.copy(stage = NearbyCrashRecoveryStage.FENCED)
                    binding.ready(false, "This shared session has ended. Open Past huddles to return to a saved canvas.")
                } else {
                    resumeAdmittedClient(context, value, ballot)
                }
            }
            finishTransition(context, value)
        }
    }

    /** A learnt current-term decision may replace a lost Arm, while an ungranted new host remains fenced. */
    private suspend fun resumeAdmittedClient(
        context: NearbyCrashRecoveryContext,
        value: NearbyCrashRecoveryValue,
        ballot: CanvasRecoveryBallot,
    ) = with(owner) {
        val client = binding.client() ?: return@with
        val admitted = hasClientAdmission(client, context, value)
        val currentTerm = context.active && active === context && context.promisedBallot == ballot
        val open = context.value?.terminal == null && binding.room().status == RoomConnectionStatus.CONNECTED
        if (admitted && currentTerm && open) {
            mutable.value =
                NearbyCrashRecoveryState(
                    context.configuration.groupId,
                    NearbyCrashRecoveryStage.ACTIVE,
                    value.leaderProfileId,
                    context.committedVoters.size,
                    context.configuration.quorum,
                )
            binding.resume()
        }
    }

    private fun hasClientAdmission(
        client: NearbyClientActivity,
        context: NearbyCrashRecoveryContext,
        value: NearbyCrashRecoveryValue,
    ): Boolean {
        val sameActivity = client.id == value.document.id && client.hostProfileId == value.leaderProfileId
        val currentLink = client.hostEndpoint == context.bindings[value.leaderProfileId] && value.leaderProfileId in context.liveBindings
        val joined = client.credential.isNotEmpty() && !client.awaitingSnapshot && client.phase == NearbyActivityPhase.CANVAS
        return sameActivity && currentLink && joined
    }

    /** Archives/advances first; explicit END and learned exclusion then retire native activity and download consent. */
    private suspend fun finishTransition(
        context: NearbyCrashRecoveryContext,
        value: NearbyCrashRecoveryValue,
    ) = with(owner) {
        if (value.terminal != null) sealTerminal(context)
        if (value.terminal?.kind == NearbyCrashRecoveryTerminalKind.RECONFIGURE) children.advance(context)
        val excluded =
            value.terminal
                ?.configuration
                ?.profileIds
                ?.contains(context.selfId) == false
        if (excluded || value.terminal?.kind == NearbyCrashRecoveryTerminalKind.ENDED) {
            operations.withLock { binding.ended(value.document.id) }
        }
    }

    private fun validateParent(
        context: NearbyCrashRecoveryContext,
        parent: NearbyCrashRecoveryContext,
        message: RecoveryArm,
    ) {
        require(parent.configuration.hasQuorum(message.parentVoters))
        require(message.parentVoters.distinct().size == message.parentVoters.size)
        val terminal = requireNotNull(parent.value?.terminal) { "The former voting group has not accepted this transition." }
        require(terminal.kind == NearbyCrashRecoveryTerminalKind.RECONFIGURE && terminal.configuration == context.configuration)
        require(terminal.configurationValueSha256 == context.bootstrapSha256)
        require(parent.row?.acceptedValueSha256 == message.parentTerminalSha256)
        require(parent.configuration.groupId == context.configuration.parentGroupId)
    }
}
