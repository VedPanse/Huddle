package com.kotlinfoundation.koko.data.repository

import com.kotlinfoundation.koko.data.source.nearby.NearbyCrashRecoveryCodec
import com.kotlinfoundation.koko.data.source.nearby.RecoveryParentDecision
import com.kotlinfoundation.koko.domain.model.CanvasRecoveryStatus
import com.kotlinfoundation.koko.domain.model.nearby.NearbyCrashRecoveryStage
import com.kotlinfoundation.koko.domain.model.nearby.NearbyPerson
import com.kotlinfoundation.koko.util.canvas.canvasSha256
import kotlinx.coroutines.sync.withLock

/** Only a learned old-group decision can arm a prepared successor; an accepted-only terminal is insufficient. */
internal class NearbyRecoveryChildren(
    private val owner: NearbyCrashRecovery,
) {
    suspend fun advance(parent: NearbyCrashRecoveryContext): Boolean =
        with(owner) {
            val decision =
                operations.withLock {
                    val row = parent.row ?: return@withLock null
                    val value = parent.value ?: return@withLock null
                    val childId = value.terminal?.configuration?.groupId ?: return@withLock null
                    if (row.status != CanvasRecoveryStatus.TERMINAL || row.acceptedSequence != row.committedSequence) return@withLock null
                    if (!parent.configuration.hasQuorum(parent.committedVoters)) return@withLock null
                    val child = contexts[childId] ?: return@withLock null
                    if (child.active || child.row?.acceptedSequence != 0L) return@withLock null
                    val packet =
                        RecoveryParentDecision(
                            childId,
                            parent.configurationJson,
                            parent.configurationSha256,
                            NearbyCrashRecoveryCodec.metadata(value),
                            row.committedValueSha256,
                            row.acceptedRound,
                            row.acceptedCandidateId,
                            row.acceptedSequence,
                            parent.committedVoters.toList(),
                        )
                    child to packet
                } ?: return@with false
            install(decision.first, decision.second)
            operations.withLock {
                decision.first.bindings.keys.filterNot { it == decision.first.selfId }.forEach { id ->
                    launchRecovery { send(decision.first, id, decision.second) }
                }
            }
            true
        }

    fun receive(
        child: NearbyCrashRecoveryContext,
        person: NearbyPerson,
        decision: RecoveryParentDecision,
    ) = with(owner) {
        if (child.active || child.retired || child.row?.acceptedSequence != 0L) return@with
        val parent = NearbyCrashRecoveryCodec.configuration(decision.parentConfiguration)
        require(person.profile.id in parent.profileIds)
        require(canvasSha256(decision.parentConfiguration.encodeToByteArray()) == decision.parentConfigurationSha256)
        validate(child, decision)
        launchRecovery { install(child, decision) }
    }

    private suspend fun install(
        child: NearbyCrashRecoveryContext,
        decision: RecoveryParentDecision,
    ) = with(owner) {
        val parent = validate(child, decision)
        val current =
            operations.withLock {
                if (child.retired || child.active || child.row?.acceptedSequence != 0L) return@withLock null
                require(child.announced || child.sourceEndpoint == null) { "Finish private successor preflight first." }
                requireNotNull(child.row)
            } ?: return@with
        val members =
            (child.configuration.members + NearbyCrashRecoveryCodec.configuration(decision.parentConfiguration).members)
                .distinctBy { it.id }
        binding.archive(parent.document, members, parent.ancestors, parent.documentHostProfileId)
        val committed =
            checkpoints
                .committed(
                    child.configuration.groupId,
                    current.acceptedSequence,
                    current.acceptedValueSha256,
                ).getOrThrow()
        operations.withLock {
            if (child.retired || contexts[child.configuration.groupId] !== child) return@withLock
            child.install(committed)
            child.active = true
            child.votingReady.complete(Unit)
            child.lastLeaderContact = nowMillis()
            active?.takeIf { it !== child }?.retired = true
            active = child
            mutable.value =
                mutable.value.copy(
                    groupId = child.configuration.groupId,
                    stage = NearbyCrashRecoveryStage.WAITING_FOR_QUORUM,
                    leaderProfileId = child.leaderProfileId,
                    requiredVoters = child.configuration.quorum,
                )
            binding.ready(false, "The prepared successor is choosing its majority host…")
        }
    }

    private fun validate(
        child: NearbyCrashRecoveryContext,
        decision: RecoveryParentDecision,
    ): NearbyCrashRecoveryValue {
        val old = NearbyCrashRecoveryCodec.configuration(decision.parentConfiguration)
        require(old.groupId == child.configuration.parentGroupId && old.hasQuorum(decision.voters))
        require(decision.voters.distinct().size == decision.voters.size && decision.voters.all { it in old.profileIds })
        require(decision.round >= 0 && decision.sequence >= 0 && decision.candidateId in old.profileIds)
        val value = NearbyCrashRecoveryCodec.withDocument(decision.parentMetadata, requireNotNull(child.value).document)
        require(NearbyCrashRecoveryCodec.hash(value) == decision.parentValueSha256)
        val terminal = requireNotNull(value.terminal)
        require(terminal.kind == NearbyCrashRecoveryTerminalKind.RECONFIGURE && terminal.configuration == child.configuration)
        require(terminal.configurationValueSha256 == child.bootstrapSha256)
        require(child.row?.let { it.acceptedSequence == 0L || child.active } == true)
        return value
    }
}
