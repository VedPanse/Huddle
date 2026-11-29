package com.kotlinfoundation.koko.presentation.screens.huddle

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.kotlinfoundation.koko.domain.model.drawing.RoomConnectionStatus
import com.kotlinfoundation.koko.generated.resources.Res
import com.kotlinfoundation.koko.generated.resources.huddle_allow
import com.kotlinfoundation.koko.generated.resources.huddle_permission
import com.kotlinfoundation.koko.generated.resources.huddle_reconnect
import com.kotlinfoundation.koko.generated.resources.huddle_settings
import com.kotlinfoundation.koko.generated.resources.nearby_allow
import com.kotlinfoundation.koko.generated.resources.nearby_permission
import com.kotlinfoundation.koko.generated.resources.nearby_retry
import com.kotlinfoundation.koko.presentation.components.huddle.huddlePointer
import org.jetbrains.compose.resources.stringResource

@Composable
internal fun HuddleSceneStatus(
    uiState: HuddleUiState,
    onUiEvent: (HuddleUiEvent) -> Unit,
    workspace: Boolean,
    needsNetworkPermission: Boolean,
    onRequestNetworkPermission: () -> Unit,
    onOpenNetworkSettings: () -> Unit,
) {
    val nearby = uiState.nearby
    val needsPermission =
        needsNetworkPermission &&
            if (nearby != null) {
                nearby.profile != null && nearby.isSupported
            } else {
                uiState.stage == HuddleStage.JOIN || uiState.hasRoom
            }
    if (needsPermission) {
        PermissionNotice(onRequestNetworkPermission, onOpenNetworkSettings, native = nearby != null)
    }
    val error = uiState.actionError ?: nearby?.error ?: uiState.room.error
    if (error != null && uiState.showsSceneError(workspace)) {
        HuddleSceneError(uiState, onUiEvent, error, workspace, needsPermission, onOpenNetworkSettings)
    }
}

@Composable
private fun PermissionNotice(
    onRequest: () -> Unit,
    onSettings: () -> Unit,
    native: Boolean,
) {
    Column(Modifier.fillMaxWidth().widthIn(max = 600.dp).padding(horizontal = 24.dp, vertical = 8.dp)) {
        Text(
            stringResource(if (native) Res.string.nearby_permission else Res.string.huddle_permission),
            style = MaterialTheme.typography.bodySmall,
        )
        Row {
            TextButton(onClick = onRequest, modifier = Modifier.huddlePointer()) {
                Text(stringResource(if (native) Res.string.nearby_allow else Res.string.huddle_allow))
            }
            TextButton(onClick = onSettings, modifier = Modifier.huddlePointer()) { Text(stringResource(Res.string.huddle_settings)) }
        }
    }
}

private fun HuddleUiState.showsSceneError(workspace: Boolean): Boolean {
    val outsideAdmittedRoom = !hasRoom || stage == HuddleStage.NEARBY
    return workspace || isConnected || outsideAdmittedRoom
}

@Composable
private fun HuddleSceneError(
    uiState: HuddleUiState,
    onUiEvent: (HuddleUiEvent) -> Unit,
    error: String,
    workspace: Boolean,
    needsPermission: Boolean,
    onOpenNetworkSettings: () -> Unit,
) {
    val nearby = uiState.nearby
    Column(Modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 8.dp)) {
        Text(error, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
        if (workspace && uiState.room.status == RoomConnectionStatus.DISCONNECTED && uiState.hasRoom) {
            TextButton(
                onClick = {
                    onUiEvent(HuddleUiEvent.Reconnect)
                },
                enabled = !uiState.isWorking,
                modifier = Modifier.huddlePointer(!uiState.isWorking),
            ) {
                Text(stringResource(Res.string.huddle_reconnect))
            }
        }
        if (nearby?.isSupported == true && uiState.stage == HuddleStage.NEARBY && !needsPermission) {
            Row {
                TextButton(
                    onClick = {
                        onUiEvent(HuddleUiEvent.StartDiscovery)
                    },
                    enabled = !uiState.isWorking,
                    modifier =
                        Modifier.huddlePointer(
                            !uiState.isWorking,
                        ),
                ) { Text(stringResource(Res.string.nearby_retry)) }
                TextButton(
                    onClick = onOpenNetworkSettings,
                    modifier = Modifier.huddlePointer(),
                ) { Text(stringResource(Res.string.huddle_settings)) }
            }
        }
    }
}
