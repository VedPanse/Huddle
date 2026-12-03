package com.kotlinfoundation.koko.data.repository

import com.kotlinfoundation.koko.domain.model.CanvasRecoveryStatus

internal fun NearbyCrashRecoveryRound.Acceptance.hasQuorum(context: NearbyCrashRecoveryContext): Boolean =
    context.configuration.hasQuorum(voters) && (requiredVoter == null || requiredVoter in voters)

internal fun NearbyCrashRecoveryValue.recoveryCommitStatus(): CanvasRecoveryStatus =
    when (terminal?.kind) {
        null -> CanvasRecoveryStatus.ACTIVE
        NearbyCrashRecoveryTerminalKind.HANDOFF -> CanvasRecoveryStatus.HANDOFF_COMMITTED
        else -> CanvasRecoveryStatus.TERMINAL
    }
