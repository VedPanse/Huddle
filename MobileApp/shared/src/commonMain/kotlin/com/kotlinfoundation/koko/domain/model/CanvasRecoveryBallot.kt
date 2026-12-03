package com.kotlinfoundation.koko.domain.model

import com.kotlinfoundation.koko.domain.model.drawing.requireValidDrawingId

/** Totally ordered public proposal identity; a process never reuses it for a different election. */
data class CanvasRecoveryBallot(
    val round: Long,
    val candidateId: String,
) : Comparable<CanvasRecoveryBallot> {
    init {
        require(round >= 0)
        requireValidDrawingId(candidateId)
    }

    override fun compareTo(other: CanvasRecoveryBallot): Int =
        compareValuesBy(this, other, CanvasRecoveryBallot::round, CanvasRecoveryBallot::candidateId)
}

/** A compact-wire proposal is materialized into this complete public checkpoint before durable acceptance. */
data class CanvasRecoveryAcceptance(
    val groupId: String,
    val configurationSha256: String,
    val ballot: CanvasRecoveryBallot,
    val sequence: Long,
    val previousValueSha256: String,
    val valueJson: String,
    val valueSha256: String,
    val kind: CanvasRecoveryAcceptanceKind,
)

enum class CanvasRecoveryAcceptanceKind { APPEND, ADOPT }
