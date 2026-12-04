package com.kotlinfoundation.koko.presentation.screens.huddle

import com.kotlinfoundation.koko.presentation.screens.canvasworkspace.CanvasWorkspaceUiEvent
import com.kotlinfoundation.koko.domain.model.nearby.NearbyActivityPhase
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.AnnotatedString
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.kotlinfoundation.koko.presentation.components.huddle.HuddleTheme
import com.kotlinfoundation.koko.presentation.components.alerts.LocalHuddleSystemAlertPresenter
import com.kotlinfoundation.koko.presentation.components.alerts.rememberHuddleSystemAlertPresenter
import com.kotlinfoundation.koko.presentation.components.huddle.OrbitalPeerInvitation
import com.kotlinfoundation.koko.presentation.screens.huddlegroup.HuddleGroupScreen
import com.kotlinfoundation.koko.presentation.screens.huddleprofile.HuddleProfileScreen
import com.kotlinfoundation.koko.util.permissions.rememberLocalNetworkPermissionState
import com.kotlinfoundation.koko.util.permissions.rememberNearbyPermissionState

/** Lifecycle and runtime-permission adapter; the pure overload never starts a native radio. */
@Composable
fun HuddleScreen(
    viewModel: HuddleViewModel,
    modifier: Modifier = Modifier,
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val native = state.nearby != null
    var pendingAction by remember { mutableStateOf<HuddleUiEvent?>(null) }
    val nearbyPermission =
        rememberNearbyPermissionState { granted ->
            if (granted) pendingAction?.let(viewModel::onUiEvent)
            pendingAction = null
        }
    val localPermission =
        rememberLocalNetworkPermissionState { granted ->
            if (granted) pendingAction?.let(viewModel::onUiEvent)
            pendingAction = null
        }
    val permission = if (native) nearbyPermission else localPermission
    val foreground = rememberHuddleForeground()
    HuddleDiscoveryLifecycle(state, foreground, permission, viewModel)
    HuddleBackHandler(state, viewModel::onUiEvent)
    val alerts = rememberHuddleSystemAlertPresenter()
    CompositionLocalProvider(LocalHuddleSystemAlertPresenter provides alerts) {
    HuddleScreen(
        uiState = state,
        onUiEvent = { event ->
            val connects = event.needsConnectionPermission()
            if (connects && !permission.isGranted) {
                pendingAction = event
                permission.request()
            } else {
                viewModel.onUiEvent(event)
            }
        },
        modifier = modifier,
        needsNetworkPermission = !permission.isGranted,
        onRequestNetworkPermission = permission::request,
        onOpenNetworkSettings = permission::openSettings,
        onOpenBluetoothSettings = permission::openBluetoothSettings,
        permissionRequiresSettings = permission.shouldShowRationale,
    )
    }
}

/** Visibility follows START/STOP; pausing discovery preserves the admitted activity channels. */
@Composable
private fun rememberHuddleForeground(): Boolean {
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    var foreground by remember(lifecycle) { mutableStateOf(lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)) }
    DisposableEffect(lifecycle) {
        val observer =
            LifecycleEventObserver { _, event ->
                when (event) {
                    Lifecycle.Event.ON_START -> foreground = true
                    Lifecycle.Event.ON_STOP -> foreground = false
                    else -> Unit
                }
            }
        lifecycle.addObserver(observer)
        onDispose { lifecycle.removeObserver(observer) }
    }
    return foreground
}

/** Pure Orbital presentation. Dialog visibility and clipboard feedback are transient UI state. */
@Suppress("DEPRECATION") // The common ClipEntry replacement still requires platform adaptation.
@Composable
fun HuddleScreen(
    uiState: HuddleUiState,
    onUiEvent: (HuddleUiEvent) -> Unit,
    modifier: Modifier = Modifier,
    needsNetworkPermission: Boolean = false,
    onRequestNetworkPermission: () -> Unit = {},
    onOpenNetworkSettings: () -> Unit = {},
    onOpenBluetoothSettings: () -> Unit = onOpenNetworkSettings,
    permissionRequiresSettings: Boolean = false,
) {
    var confirmClear by remember { mutableStateOf(false) }
    var showInvite by remember { mutableStateOf(false) }
    var showCreate by remember { mutableStateOf(false) }
    val clipboard = androidx.compose.ui.platform.LocalClipboardManager.current
    val nearby = uiState.nearby
    val activity = nearby?.activity
    var departure by remember(activity?.id, uiState.stage) { mutableStateOf<SessionDeparture?>(null) }
    val route: (HuddleUiEvent) -> Unit = { event ->
        val target = if (event is HuddleUiEvent.PeerSelected) nearby?.people?.singleOrNull { it.endpointId == event.endpointId } else null
        val live = activity?.phase == NearbyActivityPhase.CANVAS && !uiState.isPrivateCanvas
        when {
            live && (event == HuddleUiEvent.Leave || event == HuddleUiEvent.Workspace(
                CanvasWorkspaceUiEvent.Leave,
            )) -> departure = SessionDeparture()
            live && target != null -> {
                val canAdd = uiState.isStudioHost && uiState.room.participants.none { it.id == target.profile.id }
                departure = SessionDeparture(target.profile, canAdd)
            }
            else -> onUiEvent(event)
        }
    }
    val showProfile =
        uiState.showsProfile()
    val invite: () -> Unit = {
        if (nearby != null) onUiEvent(HuddleUiEvent.OpenNearby) else showInvite = true
    }
    HuddleTheme {
        if (showProfile) {
            HuddleProfileScreen(
                uiState = uiState.profileUiState(),
                onUiEvent = { onUiEvent(it.huddleEvent()) },
                modifier = modifier,
            )
            return@HuddleTheme
        }
        if (uiState.stage == HuddleStage.GROUP) {
            HuddleGroupScreen(
                uiState = uiState.group,
                onUiEvent = { onUiEvent(HuddleUiEvent.Group(it)) },
                modifier = modifier,
            )
            return@HuddleTheme
        }
        if (nearby?.invitation != null && departure == null && !uiState.isLeavingHuddle) {
            OrbitalPeerInvitation(uiState, onUiEvent, modifier)
            return@HuddleTheme
        }
        HuddleScene(
            uiState,
            route,
            modifier,
            needsNetworkPermission,
            onRequestNetworkPermission,
            onOpenNetworkSettings,
            onOpenBluetoothSettings,
            permissionRequiresSettings,
            onCreate = { showCreate = true },
            onClear = { confirmClear = true },
            onInvite = invite,
        )
        if (uiState.isLeavingHuddle || uiState.isBrowsingCanvas) {
            HuddleDepartureProgress(uiState.isLeavingHuddle)
        } else if (activity != null) {
            departure?.let { choice ->
                HuddleDepartureDialog(
                    choice,
                    onDismiss = { departure = null },
                    onAdd = {
                        departure = null
                        val current = nearby.people.singleOrNull { it.profile.id == choice.person?.id }
                        if (current != null) onUiEvent(HuddleUiEvent.PeerSelected(current.endpointId))
                    },
                    onConfirm = {
                        departure = null
                        onUiEvent(choice.person?.let { HuddleUiEvent.LeaveAndInvite(activity.id, it.id) } ?: HuddleUiEvent.Leave)
                    },
                )
            }
        }
        if (showInvite && nearby == null) {
            HuddleInviteDialog(uiState, { showInvite = false }, { clipboard.setText(AnnotatedString(it)) })
        }
        if (showCreate && nearby == null) {
            HuddleCreateDialog(uiState, onUiEvent) { showCreate = false }
        }
        if (confirmClear) {
            HuddleClearDialog(onUiEvent) { confirmClear = false }
        }
    }
}
