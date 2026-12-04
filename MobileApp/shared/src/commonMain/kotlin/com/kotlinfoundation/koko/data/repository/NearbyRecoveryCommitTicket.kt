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
    val voters = commit.voters.toSet()
    if (context.retired || currentContext() !== context || recipientId !in context.liveBindings) return null
    return if (context.canSendCommit(commit, recipientId, ballot, voters)) {
        context.commitBinding(recipientId, directory)?.let { binding ->
            bindCommitTicket(context, recipientId, commit, directory, currentContext, binding)
        }
    } else {
        null
    }
}

private fun bindCommitTicket(
    context: NearbyCrashRecoveryContext,
    recipientId: String,
    commit: RecoveryCommit,
    directory: NearbyPeerDirectory,
    currentContext: () -> NearbyCrashRecoveryContext?,
    binding: CommitBinding,
): NearbyRecoveryCommitTicket {
    val ballot = CanvasRecoveryBallot(commit.round, commit.candidateId)
    val sequence = commit.sequence
    val digest = commit.valueSha256
    val voters = commit.voters.toSet()
    val endpoint = binding.endpoint
    val connectionId = binding.connectionId
    val incomingProof = binding.incomingProof
    val outgoingProof = binding.outgoingProof
    val terminal = context.value?.terminal
    val message = commit.copy(voters = commit.voters.toList())
    val guard =
        NearbyOutboundGuard {
            val current = currentContext()
            val contextCurrent = if (terminal == null) !context.retired && current === context else current == null || current === context
            contextCurrent && context.value?.terminal == terminal && context.matchesCommit(ballot, sequence, digest) &&
                context.committedVoters == voters && recipientId in context.liveBindings && context.bindings[recipientId] == endpoint &&
                context.incomingProofs[recipientId] == incomingProof && context.outgoingProofs[recipientId] == outgoingProof &&
                directory.connectionCurrent(endpoint, connectionId) && directory[endpoint]?.profile?.id == recipientId
        }
    return NearbyRecoveryCommitTicket(recipientId, endpoint, connectionId, message, guard)
}

private fun NearbyCrashRecoveryContext.canSendCommit(
    commit: RecoveryCommit,
    recipientId: String,
    ballot: CanvasRecoveryBallot,
    voters: Set<String>,
): Boolean {
    val groupMatches = commit.groupId == configuration.groupId && recipientId in configuration.profileIds
    val votersMatch = voters.size == commit.voters.size && committedVoters == voters
    val authorizedVoters = configuration.hasQuorum(voters) && configuration.profileIds.containsAll(voters)
    val decisionMatches = selfId == ballot.candidateId && matchesCommit(ballot, commit.sequence, commit.valueSha256)
    return (groupMatches && votersMatch) && (authorizedVoters && decisionMatches)
}

private data class CommitBinding(
    val endpoint: String,
    val connectionId: Long,
    val incomingProof: String,
    val outgoingProof: String,
)

private fun NearbyCrashRecoveryContext.commitBinding(
    recipientId: String,
    directory: NearbyPeerDirectory,
): CommitBinding? {
    val endpoint = bindings[recipientId] ?: return null
    val connectionId = directory.connectionId(endpoint)
    val incomingProof = incomingProofs[recipientId]
    val outgoingProof = outgoingProofs[recipientId]
    val identifiedRecipient = directory[endpoint]?.profile?.id == recipientId
    val connectionMatches = identifiedRecipient && connectionId != null
    return if (connectionMatches && incomingProof != null && outgoingProof != null) {
        CommitBinding(endpoint, requireNotNull(connectionId), incomingProof, outgoingProof)
    } else {
        null
    }
}

private fun NearbyCrashRecoveryContext.matchesCommit(
    ballot: CanvasRecoveryBallot,
    sequence: Long,
    digest: String,
): Boolean =
    row?.let {
        it.id == configuration.groupId && it.ownerProfileId == selfId && acceptedBallot == ballot &&
            it.acceptedSequence == sequence && it.acceptedValueSha256 == digest &&
            it.committedSequence == sequence && it.committedValueSha256 == digest && it.configurationSha256 == configurationSha256
    } == true
