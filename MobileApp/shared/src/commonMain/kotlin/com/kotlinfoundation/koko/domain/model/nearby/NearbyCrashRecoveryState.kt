package com.kotlinfoundation.koko.domain.model.nearby

/** Public recovery projection; no votes, credentials, endpoints or unfinished canvas payloads enter UI state. */
data class NearbyCrashRecoveryState(
    val groupId: String? = null,
    val stage: NearbyCrashRecoveryStage = NearbyCrashRecoveryStage.DISABLED,
    val leaderProfileId: String? = null,
    val availableVoters: Int = 0,
    val requiredVoters: Int = 0,
    val error: String? = null,
)

enum class NearbyCrashRecoveryStage { DISABLED, FORMING, ACTIVE, WAITING_FOR_QUORUM, CAMPAIGNING, ADOPTING, FENCED }
