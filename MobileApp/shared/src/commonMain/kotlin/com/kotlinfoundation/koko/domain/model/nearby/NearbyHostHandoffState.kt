package com.kotlinfoundation.koko.domain.model.nearby

/** Foreground-only hosting transfer. Credentials, private words and staged bytes never reach UI state. */
data class NearbyHostHandoffState(
    val proposalId: String,
    val sourceActivityId: String,
    val targetActivityId: String,
    val sourceHostProfileId: String,
    val successorProfileId: String,
    val stage: NearbyHostHandoffStage,
    val isSourceHost: Boolean,
    val isSuccessor: Boolean,
    val needsQuiesce: Boolean = false,
    val needsCommit: Boolean = false,
    val error: String? = null,
) {
    val canAccept: Boolean get() = isSuccessor && stage == NearbyHostHandoffStage.OFFERED
    val canCancel: Boolean get() = stage != NearbyHostHandoffStage.COMMITTING
    val blocksEditing: Boolean get() = isSourceHost || stage != NearbyHostHandoffStage.OFFERED
}

enum class NearbyHostHandoffStage { OFFERED, QUIESCING, PREPARING, READY, COMMITTING }
