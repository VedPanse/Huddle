package com.kotlinfoundation.koko.presentation.screens.huddle

/** One selected failure remains visible; other source errors stay owned by their original state. */
internal data class HuddleCanvasNotice(
    val message: String,
    val fromWorkspace: Boolean,
    val recovering: Boolean = false,
)

internal fun HuddleUiState.canvasNotice(): HuddleCanvasNotice? {
    val workspaceError = visibleCanvasError(workspace.error)
    val action = visibleCanvasError(actionError)
    val recovery = visibleRecovery()
    return when {
        action != null && action.hasPriorityOverRecovery(recovery, workspaceError) -> {
            HuddleCanvasNotice(action, fromWorkspace = false)
        }

        workspaceError != null && (recovery == null || !workspaceError.isRecoveryGuard()) -> {
            HuddleCanvasNotice(workspaceError, fromWorkspace = true)
        }

        recovery != null -> {
            HuddleCanvasNotice(recovery, fromWorkspace = workspaceError != null, recovering = true)
        }

        else -> {
            listOfNotNull(action, visibleCanvasError(nearby?.error), visibleCanvasError(room.error))
                .firstOrNull()
                ?.let { HuddleCanvasNotice(it, fromWorkspace = false) }
        }
    }
}

private fun HuddleUiState.visibleRecovery(): String? =
    workspace.shared.recoveryMessage?.takeIf {
        val liveCanvas = stage == HuddleStage.CANVAS && !isPrivateCanvas && workspace.offline.currentBranch == null
        liveCanvas && workspace.shared.readOnly && !workspace.shared.isOpening
    }

private fun String.hasPriorityOverRecovery(
    recovery: String?,
    workspaceError: String?,
): Boolean =
    this != workspaceError &&
        (recovery == null || (huddleProblem(this) == HuddleProblem.EXPLAINED && !isRecoveryGuard()))

private fun String.isRecoveryGuard(): Boolean = contains("recovery quorum", ignoreCase = true)

internal fun HuddleUiState.needsHuddlePermission(needsNetworkPermission: Boolean): Boolean =
    needsNetworkPermission &&
        if (nearby != null) {
            nearby.profile != null && nearby.isSupported
        } else {
            stage == HuddleStage.JOIN || hasRoom
        }

internal fun HuddleUiState.hasCanvasNotice(needsNetworkPermission: Boolean): Boolean =
    needsHuddlePermission(needsNetworkPermission) ||
        listOfNotNull(actionError, nearby?.error, room.error, workspace.error).any { huddleProblem(it).requiresApproval() } ||
        canvasNotice() != null

private fun HuddleUiState.visibleCanvasError(message: String?): String? =
    message?.takeUnless {
        huddleProblem(it).requiresApproval() ||
            (workspace.shared.isOpening && it == "Wait for the shared canvas to finish opening.")
    }

internal fun HuddleProblem.requiresApproval(): Boolean = this == HuddleProblem.BLUETOOTH_PERMISSION || this == HuddleProblem.BLUETOOTH_OFF
