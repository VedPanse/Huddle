package com.kotlinfoundation.koko.presentation.screens.huddle

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import com.kotlinfoundation.koko.presentation.components.huddle.OrbitalCanvasScene
import com.kotlinfoundation.koko.presentation.screens.canvasworkspace.CanvasWorkspaceNotice
import com.kotlinfoundation.koko.presentation.screens.canvasworkspace.CanvasWorkspaceScreen

@Composable
internal fun HuddleCanvasScene(
    uiState: HuddleUiState,
    onUiEvent: (HuddleUiEvent) -> Unit,
    expanded: Boolean,
    workspace: Boolean,
    scene: Modifier,
    onClear: () -> Unit,
    onInvite: () -> Unit,
    notice: CanvasWorkspaceNotice? = null,
) {
    if (workspace) {
        val workspaceError = uiState.workspace.error
        val permissionHandledAbove =
            workspaceError?.let(::huddleProblem) in
                setOf(HuddleProblem.BLUETOOTH_PERMISSION, HuddleProblem.BLUETOOTH_OFF)
        CanvasWorkspaceScreen(
            uiState = if (permissionHandledAbove) uiState.workspace.copy(error = null) else uiState.workspace,
            onUiEvent = { onUiEvent(HuddleUiEvent.Workspace(it)) },
            modifier = scene,
            notice = notice,
        )
    } else {
        OrbitalCanvasScene(
            uiState,
            onUiEvent,
            expanded,
            onClear = onClear,
            onInvite = onInvite,
            modifier = scene,
        )
    }
}
