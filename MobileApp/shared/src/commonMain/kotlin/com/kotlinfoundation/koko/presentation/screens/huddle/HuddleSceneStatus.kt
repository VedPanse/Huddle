package com.kotlinfoundation.koko.presentation.screens.huddle

import androidx.compose.runtime.Composable
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.kotlinfoundation.koko.domain.model.drawing.RoomConnectionStatus
import com.kotlinfoundation.koko.generated.resources.Res
import com.kotlinfoundation.koko.generated.resources.canvas_recovery_title
import com.kotlinfoundation.koko.generated.resources.canvas_recovery_copy
import com.kotlinfoundation.koko.generated.resources.canvas_offline_default_name
import com.kotlinfoundation.koko.generated.resources.huddle_allow
import com.kotlinfoundation.koko.generated.resources.huddle_permission
import com.kotlinfoundation.koko.generated.resources.huddle_reconnect
import com.kotlinfoundation.koko.generated.resources.huddle_settings
import com.kotlinfoundation.koko.generated.resources.nearby_allow
import com.kotlinfoundation.koko.generated.resources.nearby_not_now
import com.kotlinfoundation.koko.generated.resources.nearby_permission
import com.kotlinfoundation.koko.generated.resources.nearby_retry
import com.kotlinfoundation.koko.generated.resources.nearby_retry_now
import com.kotlinfoundation.koko.generated.resources.nearby_resuming_title
import com.kotlinfoundation.koko.generated.resources.nearby_resuming_body
import com.kotlinfoundation.koko.generated.resources.nearby_stopped_title
import com.kotlinfoundation.koko.generated.resources.nearby_reopen_body
import com.kotlinfoundation.koko.generated.resources.problem_bluetooth_off_body
import com.kotlinfoundation.koko.generated.resources.problem_bluetooth_off_title
import com.kotlinfoundation.koko.generated.resources.problem_bluetooth_permission_body
import com.kotlinfoundation.koko.generated.resources.problem_bluetooth_permission_title
import com.kotlinfoundation.koko.generated.resources.problem_generic_body
import com.kotlinfoundation.koko.generated.resources.problem_generic_title
import com.kotlinfoundation.koko.generated.resources.problem_nearby_body
import com.kotlinfoundation.koko.generated.resources.problem_nearby_title
import com.kotlinfoundation.koko.presentation.components.alerts.HuddleBlockingNotice
import com.kotlinfoundation.koko.presentation.components.alerts.HuddleInlineNotice
import com.kotlinfoundation.koko.presentation.components.alerts.HuddleNoticeAction
import com.kotlinfoundation.koko.presentation.components.alerts.HuddleSystemAlert
import com.kotlinfoundation.koko.presentation.components.canvas.CanvasCopy
import com.kotlinfoundation.koko.presentation.components.canvas.canvasText
import com.kotlinfoundation.koko.presentation.screens.canvasworkspace.CanvasOfflineUiEvent
import com.kotlinfoundation.koko.presentation.screens.canvasworkspace.CanvasWorkspaceUiEvent
import org.jetbrains.compose.resources.stringResource

/** Required device approval gets one modal decision; recoverable failures remain quiet inline notices. */
@Composable
internal fun HuddleSceneStatus(
    uiState: HuddleUiState,
    onUiEvent: (HuddleUiEvent) -> Unit,
    workspace: Boolean,
    needsNetworkPermission: Boolean,
    onRequestNetworkPermission: () -> Unit,
    onOpenNetworkSettings: () -> Unit,
    onOpenBluetoothSettings: () -> Unit = onOpenNetworkSettings,
    permissionRequiresSettings: Boolean = false,
) {
    val nearby = uiState.nearby
    val needsPermission = uiState.needsHuddlePermission(needsNetworkPermission)
    val parentErrors = listOfNotNull(uiState.actionError, nearby?.error, uiState.room.error)
    val blockingError = (parentErrors + listOfNotNull(uiState.workspace.error.takeIf { workspace }))
        .firstOrNull { huddleProblem(it).requiresApproval() }
    val blockingProblem = blockingError?.let(::huddleProblem)
    val canvasNotice = uiState.canvasNotice().takeIf { workspace }
    val error = if (workspace) canvasNotice?.message else parentErrors.firstOrNull { !huddleProblem(it).requiresApproval() }
        ?.takeIf { uiState.isConnected || !uiState.hasRoom || uiState.stage == HuddleStage.NEARBY }
    val problem = error?.let(::huddleProblem)
    val confirmedPermission = blockingProblem == HuddleProblem.BLUETOOTH_PERMISSION
    val bluetoothOff = blockingProblem == HuddleProblem.BLUETOOTH_OFF
    val settings = HuddleNoticeAction(stringResource(Res.string.huddle_settings), onOpenNetworkSettings)
    if (needsPermission || confirmedPermission || bluetoothOff) {
        val needsSettings = confirmedPermission || bluetoothOff || permissionRequiresSettings
        val title = stringResource(if (bluetoothOff) Res.string.problem_bluetooth_off_title else Res.string.problem_bluetooth_permission_title)
        val body = when {
            bluetoothOff -> stringResource(Res.string.problem_bluetooth_off_body)
            needsSettings -> stringResource(Res.string.problem_bluetooth_permission_body)
            else -> stringResource(if (nearby != null) Res.string.nearby_permission else Res.string.huddle_permission)
        }
        val action = if (needsSettings) {
            HuddleNoticeAction(settings.label, if (bluetoothOff) onOpenBluetoothSettings else onOpenNetworkSettings)
        } else {
            HuddleNoticeAction(stringResource(if (nearby != null) Res.string.nearby_allow else Res.string.huddle_allow), onRequestNetworkPermission)
        }
        HuddleBlockingNotice(
            alert = HuddleSystemAlert(
                key = when { bluetoothOff -> "bluetooth-off"; needsSettings -> "permission-settings"; else -> "permission-request" },
                title = title,
                message = body,
                primaryLabel = action.label,
                secondaryLabel = stringResource(Res.string.nearby_not_now),
            ),
            onPrimary = action.onClick,
            recoveryActions = if (needsSettings) listOf(action) else listOf(action, settings),
        )
        if (workspace || error == null) return
    }
    if (error != null && problem != null) {
        val restartingSearch = nearby?.isRestartingDiscovery == true && error == nearby.error
        val reopenRequired = nearby?.canRestartDiscovery == false && error == nearby.error
        val (title, body) = when {
            canvasNotice?.recovering == true -> Res.string.canvas_recovery_title to Res.string.problem_generic_body
            reopenRequired -> Res.string.nearby_stopped_title to Res.string.nearby_reopen_body
            restartingSearch -> Res.string.nearby_resuming_title to Res.string.nearby_resuming_body
            else -> when (problem) {
            HuddleProblem.BLUETOOTH_OFF -> Res.string.problem_bluetooth_off_title to Res.string.problem_bluetooth_off_body
            HuddleProblem.BLUETOOTH_PERMISSION -> Res.string.problem_bluetooth_permission_title to Res.string.problem_bluetooth_permission_body
            HuddleProblem.NEARBY -> Res.string.problem_nearby_title to Res.string.problem_nearby_body
            HuddleProblem.EXPLAINED, HuddleProblem.OTHER -> Res.string.problem_generic_title to Res.string.problem_generic_body
            }
        }
        val reconnect = workspace && uiState.room.status == RoomConnectionStatus.DISCONNECTED && uiState.hasRoom
        val retry = nearby?.isSupported == true && nearby.canRestartDiscovery && !nearby.isDiscovering && error == nearby.error &&
            uiState.stage == HuddleStage.NEARBY && !needsPermission
        val actions = buildList {
            if (reconnect) {
                add(HuddleNoticeAction(stringResource(Res.string.huddle_reconnect), { onUiEvent(HuddleUiEvent.Reconnect) }, !uiState.isWorking))
            } else if (retry) {
                add(HuddleNoticeAction(stringResource(if (restartingSearch) Res.string.nearby_retry_now else Res.string.nearby_retry), { onUiEvent(HuddleUiEvent.StartDiscovery) }, !uiState.isWorking))
            }
            val offline = uiState.workspace.offline
            if (canvasNotice?.recovering == true && uiState.needsRecoveryPeers && offline.available && offline.canCreate) {
                val copyTitle = uiState.workspace.shared.document.title.ifEmpty { stringResource(Res.string.canvas_offline_default_name) }
                add(HuddleNoticeAction(stringResource(Res.string.canvas_recovery_copy), {
                    onUiEvent(HuddleUiEvent.Workspace(CanvasOfflineUiEvent.CreateCopy(copyTitle)))
                }, !offline.isWorking))
            } else if (canvasNotice?.fromWorkspace == true) {
                add(HuddleNoticeAction(canvasText(CanvasCopy.ErrorClose), { onUiEvent(HuddleUiEvent.Workspace(CanvasWorkspaceUiEvent.DismissError)) }))
            }
        }
        val message = if (canvasNotice?.recovering == true || canvasNotice?.fromWorkspace == true ||
            (!restartingSearch && !reopenRequired && problem == HuddleProblem.EXPLAINED)) error else stringResource(body)
        HuddleInlineNotice(
            stringResource(title),
            message,
            actions,
            modifier = if (workspace) Modifier.testTag("canvas-error") else Modifier,
            outerPadding = if (workspace) PaddingValues(vertical = 8.dp) else PaddingValues(horizontal = 24.dp, vertical = 8.dp),
        )
    }
}
