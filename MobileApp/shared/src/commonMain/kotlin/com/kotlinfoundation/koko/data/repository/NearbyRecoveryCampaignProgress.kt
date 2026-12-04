package com.kotlinfoundation.koko.data.repository

import com.kotlinfoundation.koko.domain.model.CanvasRecoveryBallot

/** Gives the candidate we durably promised time to fetch and propose its checkpoint on a slow link. */
internal class NearbyRecoveryCampaignProgress {
    private var candidate: CanvasRecoveryBallot? = null
    private var startedAt = 0L
    private var progressedAt = 0L

    fun promised(
        ballot: CanvasRecoveryBallot,
        now: Long,
    ) {
        if (candidate == ballot) return
        candidate = ballot
        startedAt = now
        progressedAt = now
    }

    fun progress(
        ballot: CanvasRecoveryBallot,
        now: Long,
    ) {
        if (candidate == ballot) progressedAt = now
    }

    fun pending(
        ballot: CanvasRecoveryBallot,
        now: Long,
    ): Boolean =
        candidate == ballot && now - progressedAt < RECOVERY_ROUND_TIMEOUT_MILLIS &&
            now - startedAt < RECOVERY_TRANSFER_TIMEOUT_MILLIS
}

internal fun NearbyCrashRecoveryContext.awaitingCandidate(now: Long): Boolean {
    val ballot = promisedBallot?.takeIf { it.candidateId in liveBindings && it.candidateId != selfId } ?: return false
    val acceptedAndCommitted = ballot == acceptedBallot && row?.acceptedSequence == row?.committedSequence
    return !acceptedAndCommitted && remoteCampaign.pending(ballot, now)
}
