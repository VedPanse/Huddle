package com.kotlinfoundation.koko.presentation.screens.huddle

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import com.kotlinfoundation.koko.presentation.components.huddle.OrbitalCanvasScene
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
) {
    if (workspace) {
        CanvasWorkspaceScreen(
            uiState = uiState.workspace,
            onUiEvent = { onUiEvent(HuddleUiEvent.Workspace(it)) },
            modifier = scene,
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
