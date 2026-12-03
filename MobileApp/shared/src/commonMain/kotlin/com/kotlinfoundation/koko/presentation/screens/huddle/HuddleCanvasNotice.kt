package com.kotlinfoundation.koko.presentation.screens.huddle

/** One selected failure remains visible; other source errors stay owned by their original state. */
internal data class HuddleCanvasNotice(val message: String, val fromWorkspace: Boolean)

internal fun HuddleUiState.canvasNotice(): HuddleCanvasNotice? {
    val workspaceError = visibleCanvasError(workspace.error)
    val action = visibleCanvasError(actionError)
    if (action != null && action != workspaceError) return HuddleCanvasNotice(action, fromWorkspace = false)
    if (workspaceError != null) {
        val message = workspace.shared.recoveryMessage
            ?.takeIf { workspace.shared.readOnly && workspaceError.contains("recovery quorum", ignoreCase = true) }
            ?: workspaceError
        return HuddleCanvasNotice(message, fromWorkspace = true)
    }
    return listOfNotNull(action, visibleCanvasError(nearby?.error), visibleCanvasError(room.error))
        .firstOrNull()
        ?.let { HuddleCanvasNotice(it, fromWorkspace = false) }
}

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
