package com.kotlinfoundation.koko.presentation.screens.huddle

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.movableContentOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.unit.dp
import com.kotlinfoundation.koko.presentation.components.huddle.OrbitalEntryScene
import com.kotlinfoundation.koko.presentation.components.huddle.OrbitalHeader
import com.kotlinfoundation.koko.presentation.components.huddle.OrbitalJoinScene
import com.kotlinfoundation.koko.presentation.components.huddle.OrbitalNearbyScene
import com.kotlinfoundation.koko.presentation.components.huddle.OrbitalRoomScene
import com.kotlinfoundation.koko.presentation.components.huddle.OrbitalToolsScene
import com.kotlinfoundation.koko.presentation.components.huddle.orbitalAtmosphere
import com.kotlinfoundation.koko.presentation.screens.canvasworkspace.CanvasWorkspaceNotice

@Composable
internal fun HuddleScene(
    uiState: HuddleUiState,
    onUiEvent: (HuddleUiEvent) -> Unit,
    modifier: Modifier,
    needsNetworkPermission: Boolean,
    onRequestNetworkPermission: () -> Unit,
    onOpenNetworkSettings: () -> Unit,
    onOpenBluetoothSettings: () -> Unit,
    permissionRequiresSettings: Boolean,
    onCreate: () -> Unit,
    onClear: () -> Unit,
    onInvite: () -> Unit,
) {
    val workspace = uiState.showsWorkspace()
    val currentStatus =
        rememberUpdatedState<@Composable () -> Unit> {
            HuddleSceneStatus(
                uiState,
                onUiEvent,
                workspace,
                needsNetworkPermission,
                onRequestNetworkPermission,
                onOpenNetworkSettings,
                onOpenBluetoothSettings,
                permissionRequiresSettings,
            )
        }
    // Retain the permission episode when the same status moves into or out of the canvas overlay.
    val status = remember { movableContentOf { currentStatus.value() } }
    val notice = if (workspace) CanvasWorkspaceNotice(uiState.hasCanvasNotice(needsNetworkPermission), status) else null
    BoxWithConstraints(
        modifier
            .fillMaxSize()
            .background(Color.Black)
            .onPreviewKeyEvent { event ->
                if (event.isHuddleBackKey(uiState, workspace)) {
                    onUiEvent(HuddleUiEvent.Back)
                    true
                } else {
                    false
                }
            },
    ) {
        val expanded = maxWidth >= 900.dp
        Box(Modifier.fillMaxSize().then(if (workspace) Modifier else Modifier.orbitalAtmosphere(uiState.stage))) {
            Column(Modifier.fillMaxSize().then(if (workspace) Modifier else Modifier.safeDrawingPadding())) {
                if (!workspace) {
                    OrbitalHeader(
                        uiState,
                        onUiEvent,
                        Modifier.fillMaxWidth().padding(horizontal = if (expanded) 40.dp else 16.dp, vertical = 12.dp),
                    )
                }
                if (!workspace) status()
                val scene = Modifier.weight(1f).fillMaxWidth()
                HuddleStageScene(uiState, onUiEvent, expanded, workspace, scene, onCreate, onClear, onInvite, notice)
            }
        }
    }
}

@Composable
private fun HuddleStageScene(
    uiState: HuddleUiState,
    onUiEvent: (HuddleUiEvent) -> Unit,
    expanded: Boolean,
    workspace: Boolean,
    scene: Modifier,
    onCreate: () -> Unit,
    onClear: () -> Unit,
    onInvite: () -> Unit,
    notice: CanvasWorkspaceNotice?,
) {
    when (uiState.stage) {
        HuddleStage.ENTRY -> {
            OrbitalEntryScene(uiState, onUiEvent, expanded, onCreate = onCreate, modifier = scene)
        }

        HuddleStage.JOIN -> {
            OrbitalJoinScene(uiState, onUiEvent, expanded, scene)
        }

        HuddleStage.NEARBY -> {
            OrbitalNearbyScene(uiState, onUiEvent, scene)
        }

        HuddleStage.GROUP -> {
            // The dedicated group page is rendered above.
        }

        HuddleStage.ROOM -> {
            OrbitalRoomScene(uiState, onUiEvent, expanded, onInvite = onInvite, modifier = scene)
        }

        HuddleStage.CANVAS -> {
            HuddleCanvasScene(uiState, onUiEvent, expanded, workspace, scene, onClear, onInvite, notice)
        }

        HuddleStage.TOOLS -> {
            OrbitalToolsScene(uiState, onUiEvent, scene)
        }

        HuddleStage.HISTORY -> {
            HuddleHistoryScene(uiState, onUiEvent, scene, notice)
        }
    }
}
