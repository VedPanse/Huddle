package com.kotlinfoundation.koko.data.repository

import com.kotlinfoundation.koko.data.source.nearby.RecoveryHeartbeat
import com.kotlinfoundation.koko.domain.model.CanvasRecoveryBallot
import com.kotlinfoundation.koko.domain.model.CanvasRecoveryCheckpoint
import com.kotlinfoundation.koko.domain.model.nearby.NearbyCrashRecoveryStage
import com.kotlinfoundation.koko.domain.model.nearby.NearbyCrashRecoveryState
import com.kotlinfoundation.koko.domain.model.nearby.NearbyPerson
import kotlinx.coroutines.sync.withLock

/** Timers request safe progress; no heartbeat or connectivity count can replace a durable quorum. */
internal class NearbyRecoveryLiveness(
    private val owner: NearbyCrashRecovery,
) {
    private val children = NearbyRecoveryChildren(owner)
    private val publication = NearbyCrashRecoveryPublication(owner)

    suspend fun tick() =
        with(owner) {
            contexts.values.filter { it.retired }.forEach(peerDelivery::close)
            contexts.values.filterNot { it.retired }.forEach { context ->
                if (!context.announced && context.sourceEndpoint != null) bootstrap.hello(context)
            }
            val context = active
            if (context == null) {
                if (binding.host() != null) membershipChanged()
            } else if (!context.retired) {
                context.row?.let { classify(context, it) }
            }
        }

    private suspend fun classify(
        context: NearbyCrashRecoveryContext,
        row: CanvasRecoveryCheckpoint,
    ) {
        when {
            row.status in RECOVERY_TERMINAL_STATUSES -> terminal(context)
            !context.active -> retryPublication(context)
            owner.ambiguousLeader(context, row) -> repair(context)
            else -> monitor(context)
        }
    }

    private suspend fun repair(context: NearbyCrashRecoveryContext) =
        with(owner) {
            binding.ready(false, RECOVERING_EDITS_MESSAGE)
            start(context, retainActivity = true)
        }

    private suspend fun monitor(context: NearbyCrashRecoveryContext) =
        with(owner) {
            if (context.leaderProfileId == context.selfId) leader(context)
            if (leaderExpired(context)) start(context, retainActivity = false)
        }

    private suspend fun leader(context: NearbyCrashRecoveryContext) =
        with(owner) {
            val available = 1 + context.contacts.values.count { nowMillis() - it <= RECOVERY_LEADER_TIMEOUT_MILLIS }
            if (context.round == null) {
                val currentTerm = context.acceptedBallot == context.promisedBallot
                val ready = available >= context.configuration.quorum && currentTerm
                val message =
                    when {
                        ready -> null
                        available < context.configuration.quorum -> missingVotersMessage(context.configuration.quorum - available)
                        else -> "The devices are checking which canvas edits they last confirmed. Keep this huddle open."
                    }
                binding.ready(ready, message)
                mutable.value =
                    NearbyCrashRecoveryState(
                        context.configuration.groupId,
                        if (ready) NearbyCrashRecoveryStage.ACTIVE else NearbyCrashRecoveryStage.WAITING_FOR_QUORUM,
                        context.leaderProfileId,
                        available,
                        context.configuration.quorum,
                    )
                if (ready) context.lastLeaderContact = nowMillis()
            }
            broadcast(context)
            publication.retryGrants(context)
        }

    private suspend fun start(
        context: NearbyCrashRecoveryContext,
        retainActivity: Boolean,
    ) = with(owner) {
        if (context.election?.isActive == true || context.round != null || context.awaitingCandidate(nowMillis())) return@with
        // Followers do not ping one another. Their current private links bound the voters they could reach;
        // a majority of links permits a campaign, while only a majority of durable votes can win it.
        val reachable = 1 + context.liveBindings.size
        val required = context.configuration.quorum
        if (reachable < required) {
            binding.ready(false, missingVotersMessage(required - reachable))
            mutable.value =
                NearbyCrashRecoveryState(
                    context.configuration.groupId,
                    NearbyCrashRecoveryStage.WAITING_FOR_QUORUM,
                    context.leaderProfileId,
                    reachable,
                    required,
                )
            return@with
        }
        context.election =
            launchRecovery {
                try {
                    binding.pauseAndDrain()
                    transitions.withLock {
                        val necessary =
                            operations.withLock {
                                !context.retired && active === context && context.row?.let {
                                    it.status !in RECOVERY_TERMINAL_STATUSES &&
                                        if (retainActivity) ambiguousLeader(context, it) else leaderExpired(context)
                                } == true
                            }
                        if (necessary) {
                            election.campaign(context, retainActivity)
                        } else {
                            operations.withLock {
                                resumeIfStable(context) { leaderExpired(context) }
                            }
                        }
                    }
                } finally {
                    operations.withLock {
                        context.lastLeaderContact = nowMillis()
                        context.election = null
                    }
                }
            }
    }

    private fun leaderExpired(context: NearbyCrashRecoveryContext): Boolean {
        val successors =
            context.configuration.profileIds
                .sorted()
                .filterNot { it == context.leaderProfileId } + context.leaderProfileId
        val rank = successors.indexOf(context.selfId).coerceAtLeast(0)
        val deadline = RECOVERY_LEADER_TIMEOUT_MILLIS + rank * RECOVERY_SUCCESSOR_DELAY_MILLIS
        return owner.nowMillis() - context.lastLeaderContact > deadline
    }

    private fun terminal(context: NearbyCrashRecoveryContext) =
        with(owner) {
            val successor = context.value?.terminal?.kind == NearbyCrashRecoveryTerminalKind.RECONFIGURE
            if (successor && context.election?.isActive != true) {
                context.election =
                    launchRecovery {
                        try {
                            children.advance(context)
                        } finally {
                            context.election = null
                        }
                    }
            }
        }

    private fun retryPublication(context: NearbyCrashRecoveryContext) =
        with(owner) {
            val source = context.adoptedSource
            val adopted = context.value
            val ownAdoption = adopted?.leaderProfileId == context.selfId && adopted.terminal == null
            if (source != null && ownAdoption && context.election?.isActive != true) {
                context.election =
                    launchRecovery {
                        try {
                            publication.activate(context, source, adopted)
                        } finally {
                            context.election = null
                        }
                    }
            }
        }

    suspend fun heartbeat(
        context: NearbyCrashRecoveryContext,
        person: NearbyPerson,
        packet: RecoveryHeartbeat,
    ) = with(owner) {
        val ballot = CanvasRecoveryBallot(packet.round, packet.candidateId)
        if (ballot != context.promisedBallot || packet.candidateId != context.leaderProfileId) return@with
        if (packet.response) {
            require(context.selfId == packet.candidateId)
            context.contacts[person.profile.id] = nowMillis()
        } else {
            require(person.profile.id == packet.candidateId)
            context.lastLeaderContact = nowMillis()
            publication.queueHeartbeat(context, person.profile.id, packet.copy(response = true))
        }
    }

    private fun broadcast(context: NearbyCrashRecoveryContext) =
        with(owner) {
            val row = requireNotNull(context.row)
            if (context.promisedBallot != context.acceptedBallot) return@with
            val packet =
                RecoveryHeartbeat(
                    context.configuration.groupId,
                    row.acceptedRound,
                    row.acceptedCandidateId,
                    row.acceptedSequence,
                    row.acceptedValueSha256,
                )
            context.bindings.keys
                .toList()
                .forEach { id -> publication.queueHeartbeat(context, id, packet) }
        }
}

private fun missingVotersMessage(missing: Int): String =
    if (missing == 1) {
        "Reopen this huddle on one more participant’s device to resume drawing."
    } else {
        "Reopen this huddle on $missing more participants’ devices to resume drawing."
    }

private const val RECOVERY_SUCCESSOR_DELAY_MILLIS = 1_500L

private fun NearbyCrashRecovery.ambiguousLeader(
    context: NearbyCrashRecoveryContext,
    row: CanvasRecoveryCheckpoint,
): Boolean {
    val ownLeader = context.leaderProfileId == context.selfId
    val idleLeader = ownLeader && context.round == null && !context.publishing
    val missingCommit = idleLeader && row.acceptedSequence != row.committedSequence
    val missingPublication = idleLeader && context.value?.document != binding.document()
    return context.needsRepair || missingCommit || missingPublication
}

private suspend fun NearbyCrashRecovery.resumeIfStable(
    context: NearbyCrashRecoveryContext,
    expired: () -> Boolean,
) {
    val current = context.active && !context.retired && active === context
    val stable = !context.needsRepair && context.promisedBallot == context.acceptedBallot
    val published = context.value?.document == binding.document()
    val connected = 1 + context.contacts.values.count { nowMillis() - it <= RECOVERY_LEADER_TIMEOUT_MILLIS }
    val liveLeader = context.leaderProfileId != context.selfId || connected >= context.configuration.quorum
    val canResume = current && stable && published
    if (canResume && liveLeader && !expired()) binding.resume()
}
