package com.kotlinfoundation.koko.data.repository

import com.kotlinfoundation.koko.data.source.nearby.RecoveryCommit
import com.kotlinfoundation.koko.domain.model.CanvasRecoveryBallot

/** An already durable decision, bound before retirement to one privately proven native incarnation. */
internal class NearbyRecoveryCommitTicket(
    val recipientId: String,
    val endpoint: String,
    val connectionId: Long,
    val message: RecoveryCommit,
    val guard: NearbyOutboundGuard,
)

/**
 * Called in the same operation lock that installs the committed row. A terminal ticket may finish
 * after local retirement, but cannot acquire a new recipient, connection, proof or committed value.
 */
internal fun captureRecoveryCommitTicket(
    context: NearbyCrashRecoveryContext,
    recipientId: String,
    commit: RecoveryCommit,
    directory: NearbyPeerDirectory,
    currentContext: () -> NearbyCrashRecoveryContext?,
): NearbyRecoveryCommitTicket? {
    val ballot = CanvasRecoveryBallot(commit.round, commit.candidateId)
    val sequence = commit.sequence
    val digest = commit.valueSha256
    val voters = commit.voters.toSet()
    if (context.retired || currentContext() !== context || recipientId !in context.liveBindings ||
        commit.groupId != context.configuration.groupId || voters.size != commit.voters.size ||
        recipientId !in context.configuration.profileIds || !context.configuration.hasQuorum(voters) ||
        voters.any { it !in context.configuration.profileIds } || context.selfId != ballot.candidateId ||
        context.committedVoters != voters || !context.matchesCommit(ballot, sequence, digest)
    ) return null
    val endpoint = context.bindings[recipientId] ?: return null
    if (directory[endpoint]?.profile?.id != recipientId) return null
    val connectionId = directory.connectionId(endpoint) ?: return null
    val incomingProof = context.incomingProofs[recipientId] ?: return null
    val outgoingProof = context.outgoingProofs[recipientId] ?: return null
    val terminal = context.value?.terminal
    val message = commit.copy(voters = commit.voters.toList())
    val guard = NearbyOutboundGuard {
        val current = currentContext()
        val contextCurrent = if (terminal == null) !context.retired && current === context else current == null || current === context
        contextCurrent && context.value?.terminal == terminal && context.matchesCommit(ballot, sequence, digest) &&
            context.committedVoters == voters && recipientId in context.liveBindings && context.bindings[recipientId] == endpoint &&
            context.incomingProofs[recipientId] == incomingProof && context.outgoingProofs[recipientId] == outgoingProof &&
            directory.connectionCurrent(endpoint, connectionId) && directory[endpoint]?.profile?.id == recipientId
    }
    return NearbyRecoveryCommitTicket(recipientId, endpoint, connectionId, message, guard)
}

private fun NearbyCrashRecoveryContext.matchesCommit(ballot: CanvasRecoveryBallot, sequence: Long, digest: String): Boolean =
    row?.let {
        it.id == configuration.groupId && it.ownerProfileId == selfId && acceptedBallot == ballot &&
            it.acceptedSequence == sequence && it.acceptedValueSha256 == digest &&
            it.committedSequence == sequence && it.committedValueSha256 == digest && it.configurationSha256 == configurationSha256
    } == true
