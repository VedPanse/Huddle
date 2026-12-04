package com.kotlinfoundation.koko.presentation.screens.huddle

/** One selected failure remains visible; other source errors stay owned by their original state. */
internal data class HuddleCanvasNotice(val message: String, val fromWorkspace: Boolean, val recovering: Boolean = false)

internal fun HuddleUiState.canvasNotice(): HuddleCanvasNotice? {
    val workspaceError = visibleCanvasError(workspace.error)
    val action = visibleCanvasError(actionError)
    val recovery = workspace.shared.recoveryMessage?.takeIf {
        stage == HuddleStage.CANVAS && !isPrivateCanvas && workspace.offline.currentBranch == null &&
            workspace.shared.readOnly && !workspace.shared.isOpening
    }
    if (action != null && action != workspaceError &&
        (recovery == null || huddleProblem(action) == HuddleProblem.EXPLAINED && !action.isRecoveryGuard())
    ) return HuddleCanvasNotice(action, fromWorkspace = false)
    if (workspaceError != null && (recovery == null || !workspaceError.isRecoveryGuard())) {
        return HuddleCanvasNotice(workspaceError, fromWorkspace = true)
    }
    if (recovery != null) return HuddleCanvasNotice(recovery, fromWorkspace = workspaceError != null, recovering = true)
    return listOfNotNull(action, visibleCanvasError(nearby?.error), visibleCanvasError(room.error))
        .firstOrNull()
        ?.let { HuddleCanvasNotice(it, fromWorkspace = false) }
}

private fun String.isRecoveryGuard(): Boolean = contains("recovery quorum", ignoreCase = true)

internal fun HuddleUiState.needsHuddlePermission(needsNetworkPermission: Boolean): Boolean =
    needsNetworkPermission && if (nearby != null) {
        nearby.profile != null && nearby.isSupported
    } else {
        stage == HuddleStage.JOIN || hasRoom
    }

internal fun HuddleUiState.hasCanvasNotice(needsNetworkPermission: Boolean): Boolean =
    needsHuddlePermission(needsNetworkPermission) ||
        listOfNotNull(actionError, nearby?.error, room.error, workspace.error).any { huddleProblem(it).requiresApproval() } ||
        canvasNotice() != null

private fun HuddleUiState.visibleCanvasError(message: String?): String? = message?.takeUnless {
    huddleProblem(it).requiresApproval() ||
        (workspace.shared.isOpening && it == "Wait for the shared canvas to finish opening.")
}

internal fun HuddleProblem.requiresApproval(): Boolean =
    this == HuddleProblem.BLUETOOTH_PERMISSION || this == HuddleProblem.BLUETOOTH_OFF
