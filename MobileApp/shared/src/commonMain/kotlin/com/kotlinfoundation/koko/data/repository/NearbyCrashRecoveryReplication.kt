package com.kotlinfoundation.koko.data.repository

import com.benasher44.uuid.uuid4
import com.kotlinfoundation.koko.data.source.local.canvas.CanvasDocumentCodec
import com.kotlinfoundation.koko.data.source.nearby.NearbyCrashRecoveryCodec
import com.kotlinfoundation.koko.data.source.nearby.RecoveryAccepted
import com.kotlinfoundation.koko.data.source.nearby.RecoveryCommit
import com.kotlinfoundation.koko.data.source.nearby.RecoveryPropose
import com.kotlinfoundation.koko.domain.model.CanvasRecoveryAcceptance
import com.kotlinfoundation.koko.domain.model.CanvasRecoveryAcceptanceKind
import com.kotlinfoundation.koko.domain.model.CanvasRecoveryBallot
import com.kotlinfoundation.koko.domain.model.canvas.CanvasDocument
import com.kotlinfoundation.koko.domain.model.canvas.CanvasReplicatedEdit
import com.kotlinfoundation.koko.domain.model.nearby.NearbyPerson
import com.kotlinfoundation.koko.util.canvas.canvasSha256
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/** One durable quorum round per staged canonical edit; wire deltas never replace the complete acceptor checkpoint. */
internal class NearbyCrashRecoveryReplication(
    private val owner: NearbyCrashRecovery,
) {
    /** A slower voter may accept after the original commit notification; replay only the exact durable decision. */
    fun learnedByPeer(
        context: NearbyCrashRecoveryContext,
        person: NearbyPerson,
        accepted: RecoveryAccepted,
    ) = with(owner) {
        val row = context.row ?: return@with
        val ballot = CanvasRecoveryBallot(accepted.round, accepted.candidateId)
        val currentBallot = ballot == context.acceptedBallot && ballot == context.promisedBallot
        val matchesDecision = row.committedSequence == accepted.sequence && row.committedValueSha256 == accepted.valueSha256
        if (context.retired || accepted.candidateId != context.selfId || !currentBallot) return@with
        if (!matchesDecision || !context.configuration.hasQuorum(context.committedVoters)) {
            return@with
        }
        val decision =
            RecoveryCommit(
                context.configuration.groupId,
                accepted.round,
                accepted.candidateId,
                accepted.sequence,
                accepted.valueSha256,
                context.committedVoters.toList(),
            )
        val ticket =
            captureRecoveryCommitTicket(context, person.profile.id, decision, directory) {
                contexts[context.configuration.groupId]
            } ?: return@with
        scope.launch { notifyCommit(context, ticket) }
    }

    suspend fun edit(edit: CanvasReplicatedEdit) =
        with(owner) {
            val context =
                operations.withLock {
                    requireNotNull(active).also {
                        require(it.active && !it.retired && it.selfId == it.leaderProfileId) { "Only the current quorum host may edit." }
                        require(edit.actorId in it.configuration.profileIds) { "Accept this activity before editing." }
                        require(
                            it.value?.terminal == null && it.value?.document == edit.previous,
                        ) { "Refresh the quorum checkpoint before editing." }
                    }
                }
            val previous = requireNotNull(context.value)
            if (previous.sources.isNotEmpty()) promoteArchives(context, previous)
            val value = previous.copy(document = edit.next, operationId = edit.operationId, actorId = edit.actorId, sources = emptyList())
            acceptAndCommit(context, value, delta(edit.previous, edit.next), emptyAdoption = false)
        }

    suspend fun terminal(
        context: NearbyCrashRecoveryContext,
        terminal: NearbyCrashRecoveryTerminal,
    ): Set<String> =
        with(owner) {
            val current =
                operations.withLock {
                    require(!context.retired && context.selfId == context.leaderProfileId)
                    requireNotNull(context.value)
                }
            if (current.terminal == terminal && context.row?.status in RECOVERY_TERMINAL_STATUSES) {
                require(context.configuration.hasQuorum(context.committedVoters))
                sealTerminal(context)
                return@with context.committedVoters
            }
            val value =
                if (current.terminal == terminal) {
                    current
                } else {
                    require(current.terminal == null) { "This recovery group has already proposed its final authority transition." }
                    if (current.sources.isNotEmpty()) promoteArchives(context, current)
                    current.copy(operationId = uuid4().toString(), actorId = context.selfId, terminal = terminal, sources = emptyList())
                }
            acceptAndCommit(context, value, delta(current.document, value.document), emptyAdoption = false).also {
                sealTerminal(context)
            }
        }

    suspend fun adopt(
        context: NearbyCrashRecoveryContext,
        ballot: CanvasRecoveryBallot,
        sequence: Long,
        source: NearbyCrashRecoveryValue,
        value: NearbyCrashRecoveryValue,
    ): Set<String> = acceptAndCommit(context, value, NearbyCrashRecoveryCodec.value(source), emptyAdoption = true, ballot, sequence)

    suspend fun read(
        context: NearbyCrashRecoveryContext,
        operationId: String,
        actorId: String,
    ) = with(owner) {
        val previous =
            operations.withLock {
                require(context === active && context.active && !context.retired && context.leaderProfileId == context.selfId)
                require(actorId in context.configuration.profileIds)
                requireNotNull(context.value).also { require(it.terminal == null && it.document == binding.document()) }
            }
        if (previous.sources.isNotEmpty()) promoteArchives(context, previous)
        val value = previous.copy(operationId = operationId, actorId = actorId, sources = emptyList())
        acceptAndCommit(context, value, delta(previous.document, value.document), emptyAdoption = false, requiredVoter = actorId)
    }

    private suspend fun acceptAndCommit(
        context: NearbyCrashRecoveryContext,
        value: NearbyCrashRecoveryValue,
        payload: String,
        emptyAdoption: Boolean,
        adoptionBallot: CanvasRecoveryBallot? = null,
        adoptionSequence: Long? = null,
        requiredVoter: String? = null,
    ): Set<String> =
        with(owner) {
            val plan = prepareAcceptance(context, value, emptyAdoption, adoptionBallot, adoptionSequence, requiredVoter)
            val round = plan.round
            operations.withLock {
                require(!context.retired && contexts[context.configuration.groupId] === context)
                context.round?.cancelRecoveryRound()
                context.round = round
            }
            var completed = false
            try {
                val voters = acceptInstalledRound(context, value, payload, emptyAdoption, plan)
                completed = true
                voters
            } finally {
                withContext(NonCancellable) {
                    operations.withLock {
                        if (context.round === round) context.round = null
                        if (!completed && !context.retired) {
                            context.needsRepair = true
                            binding.ready(
                                false,
                                "The other devices haven’t confirmed the last edit. Keep this canvas open while Huddle checks it.",
                            )
                        }
                    }
                }
            }
        }

    private suspend fun prepareAcceptance(
        context: NearbyCrashRecoveryContext,
        value: NearbyCrashRecoveryValue,
        emptyAdoption: Boolean,
        adoptionBallot: CanvasRecoveryBallot?,
        adoptionSequence: Long?,
        requiredVoter: String?,
    ): CanvasAcceptancePlan =
        with(owner) {
            val encoded = NearbyCrashRecoveryCodec.value(value)
            val digest = canvasSha256(encoded.encodeToByteArray())
            val (previous, previousValue) = operations.withLock { requireNotNull(context.row) to requireNotNull(context.value) }
            val ballot = adoptionBallot ?: CanvasRecoveryBallot(previous.acceptedRound, previous.acceptedCandidateId)
            val duplicateTerminal = value.terminal != null && previous.acceptedValueSha256 == digest
            val nextSequence = if (duplicateTerminal) previous.acceptedSequence else MathSafe.next(previous.acceptedSequence)
            val sequence = adoptionSequence ?: nextSequence
            val proposal =
                CanvasRecoveryAcceptance(
                    context.configuration.groupId,
                    context.configurationSha256,
                    ballot,
                    sequence,
                    previous.acceptedValueSha256,
                    encoded,
                    digest,
                    if (emptyAdoption) CanvasRecoveryAcceptanceKind.ADOPT else CanvasRecoveryAcceptanceKind.APPEND,
                )
            val round = NearbyCrashRecoveryRound.Acceptance(uuid4().toString(), ballot, sequence, digest, requiredVoter)
            CanvasAcceptancePlan(previousValue, proposal, round)
        }

    private suspend fun acceptInstalledRound(
        context: NearbyCrashRecoveryContext,
        value: NearbyCrashRecoveryValue,
        payload: String,
        emptyAdoption: Boolean,
        plan: CanvasAcceptancePlan,
    ): Set<String> =
        with(owner) {
            val proposal = plan.proposal
            val previous = plan.previous
            val round = plan.round
            val ballot = proposal.ballot
            val sequence = proposal.sequence
            val digest = proposal.valueSha256
            val persisted = checkpoints.accept(proposal).getOrThrow()
            operations.withLock {
                require(context.round === round && !context.retired)
                context.install(persisted)
                round.voters += context.selfId
                if (round.hasQuorum(context)) round.complete.complete(round.voters.toSet())
            }
            val rawPayload = payload.encodeToByteArray()
            val header =
                RecoveryPropose(
                    context.configuration.groupId,
                    round.requestId,
                    ballot.round,
                    ballot.candidateId,
                    sequence,
                    value.document.id,
                    proposal.previousValueSha256,
                    digest,
                    NearbyCrashRecoveryCodec.metadata(value),
                    if (emptyAdoption) emptyList() else deleted(previous.document, value.document),
                    canvasSha256(rawPayload),
                    rawPayload.size,
                    emptyAdoption,
                    previousVoters = if (!emptyAdoption && previous.sources.isNotEmpty()) context.committedVoters.toList() else emptyList(),
                )
            val targets = operations.withLock { context.bindings.keys.toList() }
            operations.withLock { targets.forEach { id -> peerDelivery.enqueue(context, id, header, payload) } }
            val voters = awaitQuorum(context, round)
            val status = value.recoveryCommitStatus()
            val committed = checkpoints.committed(context.configuration.groupId, sequence, digest, status).getOrThrow()
            val notifications =
                operations.withLock {
                    require(context.round === round && !context.retired)
                    context.install(committed)
                    context.committedVoters = voters
                    context.lastLeaderContact = nowMillis()
                    if (value.terminal != null) context.active = false
                    val decision =
                        RecoveryCommit(context.configuration.groupId, ballot.round, ballot.candidateId, sequence, digest, voters.toList())
                    targets.mapNotNull { id ->
                        captureRecoveryCommitTicket(context, id, decision, directory) {
                            contexts[context.configuration.groupId]
                        }
                    }
                }
            notifications.forEach { ticket -> scope.launch { notifyCommit(context, ticket) } }
            voters
        }

    @Suppress("TooGenericExceptionCaught")
    private suspend fun notifyCommit(
        context: NearbyCrashRecoveryContext,
        ticket: NearbyRecoveryCommitTicket,
    ) = with(owner) {
        try {
            val delivery =
                operations.withLock {
                    if (ticket.guard.current()) directory.enqueue(ticket.endpoint, ticket.message, ticket.guard) else null
                }
            delivery?.await()
        } catch (error: Exception) {
            if (error is CancellationException) throw error
            // The durable majority already accepted; a missed learner notification is repaired by a later election.
            operations.withLock { context.contacts.remove(ticket.recipientId) }
        }
    }

    private fun delta(
        previous: CanvasDocument,
        next: CanvasDocument,
    ): String {
        val old = previous.elements.associateBy { it.id }
        return CanvasDocumentCodec.encode(next.copy(elements = next.elements.filter { old[it.id] != it }))
    }

    private fun deleted(
        previous: CanvasDocument,
        next: CanvasDocument,
    ): List<String> {
        val present = next.elements.map { it.id }.toSet()
        return previous.elements
            .map { it.id }
            .filterNot { it in present }
    }
}

private data class CanvasAcceptancePlan(
    val previous: NearbyCrashRecoveryValue,
    val proposal: CanvasRecoveryAcceptance,
    val round: NearbyCrashRecoveryRound.Acceptance,
)

internal object MathSafe {
    fun next(value: Long): Long {
        check(value < Long.MAX_VALUE) { "This recovery sequence is exhausted; start a new huddle." }
        return value + 1
    }
}
