package com.kotlinfoundation.koko.data.repository

import com.kotlinfoundation.koko.data.source.nearby.NearbyCrashRecoveryCodec
import com.kotlinfoundation.koko.domain.model.CanvasRecoveryAcceptance
import com.kotlinfoundation.koko.domain.model.CanvasRecoveryAcceptanceKind
import com.kotlinfoundation.koko.domain.model.CanvasRecoveryCheckpoint
import com.kotlinfoundation.koko.domain.model.CanvasRecoveryStatus
import com.kotlinfoundation.koko.util.canvas.canvasSha256

/** Pure durable-state invariants shared by every persistence boundary. */
internal object CanvasRecoveryValidation {
    fun requireCommitStatus(
        previous: CanvasRecoveryCheckpoint,
        status: CanvasRecoveryStatus,
    ) {
        val kind = NearbyCrashRecoveryCodec.value(previous.acceptedValueJson).terminal?.kind
        val expected =
            when (kind) {
                null -> CanvasRecoveryStatus.ACTIVE
                NearbyCrashRecoveryTerminalKind.HANDOFF -> CanvasRecoveryStatus.HANDOFF_COMMITTED
                else -> CanvasRecoveryStatus.TERMINAL
            }
        require(status == expected) { "The durable status does not match the selected authority transition." }
    }

    fun validateProgress(
        previous: CanvasRecoveryCheckpoint,
        proposal: CanvasRecoveryAcceptance,
    ) {
        when (proposal.kind) {
            CanvasRecoveryAcceptanceKind.APPEND -> {
                require(proposal.ballot == previous.acceptedBallot()) { "A newly elected term must first adopt the selected checkpoint." }
                require(previous.acceptedSequence < Long.MAX_VALUE && proposal.sequence == previous.acceptedSequence + 1)
                require(
                    proposal.previousValueSha256 == previous.acceptedValueSha256,
                ) { "Refresh the accepted checkpoint before appending." }
            }

            CanvasRecoveryAcceptanceKind.ADOPT -> {
                require(proposal.ballot > previous.acceptedBallot()) { "A recovery adoption needs a fresh durable ballot." }
                require(proposal.sequence > previous.committedSequence) { "A new authority needs a new checkpoint sequence." }
            }
        }
    }

    fun requireMutable(checkpoint: CanvasRecoveryCheckpoint) {
        require(checkpoint.status !in TERMINAL_RECOVERY_CHECKPOINT_STATUSES) {
            "This recovery group has permanently ended or revoked this participant."
        }
    }

    fun verifyHashes(checkpoint: CanvasRecoveryCheckpoint) {
        require(canvasSha256(checkpoint.configurationJson.encodeToByteArray()) == checkpoint.configurationSha256)
        val configuration = NearbyCrashRecoveryCodec.configuration(checkpoint.configurationJson)
        require(configuration.groupId == checkpoint.id && checkpoint.ownerProfileId in configuration.profileIds)
        require(checkpoint.promisedCandidateId in configuration.profileIds && checkpoint.acceptedCandidateId in configuration.profileIds)
        if (checkpoint.status in TERMINAL_RECOVERY_CHECKPOINT_STATUSES && checkpoint.acceptedValueJson.isEmpty()) return
        require(canvasSha256(checkpoint.acceptedValueJson.encodeToByteArray()) == checkpoint.acceptedValueSha256)
        val accepted = NearbyCrashRecoveryCodec.value(checkpoint.acceptedValueJson)
        require(accepted.leaderProfileId in configuration.profileIds && accepted.documentHostProfileId in configuration.profileIds)
        if (checkpoint.committedSequence >= 0) {
            require(canvasSha256(checkpoint.committedValueJson.encodeToByteArray()) == checkpoint.committedValueSha256)
            require(NearbyCrashRecoveryCodec.value(checkpoint.committedValueJson).leaderProfileId in configuration.profileIds)
        }
    }
}
