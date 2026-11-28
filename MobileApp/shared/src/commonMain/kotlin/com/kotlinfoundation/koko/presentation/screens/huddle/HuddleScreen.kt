package com.kotlinfoundation.koko.presentation.screens.huddle

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigationevent.NavigationEventInfo
import androidx.navigationevent.compose.LocalNavigationEventDispatcherOwner
import androidx.navigationevent.compose.NavigationBackHandler
import androidx.navigationevent.compose.rememberNavigationEventState
import com.kotlinfoundation.koko.designsystem.theme.AppTheme
import com.kotlinfoundation.koko.domain.model.PeerProfile
import com.kotlinfoundation.koko.domain.model.drawing.RoomConnectionStatus
import com.kotlinfoundation.koko.domain.model.nearby.NearbyPeopleState
import com.kotlinfoundation.koko.domain.model.nearby.NearbyPerson
import com.kotlinfoundation.koko.generated.resources.Res
import com.kotlinfoundation.koko.generated.resources.canvas_archive_back
import com.kotlinfoundation.koko.generated.resources.canvas_edit_copy
import com.kotlinfoundation.koko.generated.resources.huddle_allow
import com.kotlinfoundation.koko.generated.resources.huddle_cancel
import com.kotlinfoundation.koko.generated.resources.huddle_clear
import com.kotlinfoundation.koko.generated.resources.huddle_clear_message
import com.kotlinfoundation.koko.generated.resources.huddle_clear_title
import com.kotlinfoundation.koko.generated.resources.huddle_close
import com.kotlinfoundation.koko.generated.resources.huddle_host
import com.kotlinfoundation.koko.generated.resources.huddle_name
import com.kotlinfoundation.koko.generated.resources.huddle_name_placeholder
import com.kotlinfoundation.koko.generated.resources.huddle_permission
import com.kotlinfoundation.koko.generated.resources.huddle_prototype_hint
import com.kotlinfoundation.koko.generated.resources.huddle_reconnect
import com.kotlinfoundation.koko.generated.resources.huddle_settings
import com.kotlinfoundation.koko.generated.resources.nearby_allow
import com.kotlinfoundation.koko.generated.resources.nearby_permission
import com.kotlinfoundation.koko.generated.resources.nearby_retry
import com.kotlinfoundation.koko.presentation.components.huddle.HuddleAction
import com.kotlinfoundation.koko.presentation.components.huddle.HuddleInvitePanel
import com.kotlinfoundation.koko.presentation.components.huddle.HuddlePreviewData
import com.kotlinfoundation.koko.presentation.components.huddle.HuddleStyle
import com.kotlinfoundation.koko.presentation.components.huddle.HuddleTheme
import com.kotlinfoundation.koko.presentation.components.huddle.OrbitalCanvasScene
import com.kotlinfoundation.koko.presentation.components.huddle.OrbitalConnectionField
import com.kotlinfoundation.koko.presentation.components.huddle.OrbitalEntryScene
import com.kotlinfoundation.koko.presentation.components.huddle.OrbitalHeader
import com.kotlinfoundation.koko.presentation.components.huddle.OrbitalHistoryScene
import com.kotlinfoundation.koko.presentation.components.huddle.OrbitalJoinScene
import com.kotlinfoundation.koko.presentation.components.huddle.OrbitalNearbyScene
import com.kotlinfoundation.koko.presentation.components.huddle.OrbitalPeerInvitation
import com.kotlinfoundation.koko.presentation.components.huddle.OrbitalProfileDialog
import com.kotlinfoundation.koko.presentation.components.huddle.OrbitalRoomScene
import com.kotlinfoundation.koko.presentation.components.huddle.OrbitalToolsScene
import com.kotlinfoundation.koko.presentation.components.huddle.huddlePointer
import com.kotlinfoundation.koko.presentation.components.huddle.orbitalAtmosphere
import com.kotlinfoundation.koko.presentation.screens.canvasworkspace.CanvasWorkspaceScreen
import com.kotlinfoundation.koko.util.permissions.rememberLocalNetworkPermissionState
import com.kotlinfoundation.koko.util.permissions.rememberNearbyPermissionState
import org.jetbrains.compose.resources.stringResource

/** Lifecycle and runtime-permission adapter; the pure overload never starts a native radio. */
@Composable
fun HuddleScreen(viewModel: HuddleViewModel, modifier: Modifier = Modifier) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val native = state.nearby != null
    var pendingAction by remember { mutableStateOf<HuddleUiEvent?>(null) }
    val nearbyPermission = rememberNearbyPermissionState { granted ->
        if (granted) pendingAction?.let(viewModel::onUiEvent)
        pendingAction = null
    }
    val localPermission = rememberLocalNetworkPermissionState { granted ->
        if (granted) pendingAction?.let(viewModel::onUiEvent)
        pendingAction = null
    }
    val permission = if (native) nearbyPermission else localPermission
    val foreground = rememberHuddleForeground()
    val profile = state.nearby?.profile
    var profileWasMissing by remember { mutableStateOf(false) }
    var requestedAfterProfileSave by remember { mutableStateOf(false) }
    LaunchedEffect(state.nearby?.isLoadingProfile, profile?.id) {
        if (native && state.nearby?.isLoadingProfile == false && profile == null) profileWasMissing = true
    }
    LaunchedEffect(profile?.id, foreground, state.isWorking, state.isEditingProfile, permission.isGranted) {
        if (profileWasMissing && profile != null && foreground && !state.isWorking && !state.isEditingProfile && !requestedAfterProfileSave && state.nearby?.isSupported == true) {
            requestedAfterProfileSave = true
            if (!permission.isGranted) permission.request()
        }
    }
    val canDiscover = foreground && !state.isEditingProfile && permission.isGranted && profile != null && state.nearby?.isSupported == true
    DisposableEffect(viewModel, profile?.id, canDiscover) {
        if (canDiscover) viewModel.onUiEvent(HuddleUiEvent.StartDiscovery)
        onDispose {
            if (canDiscover) viewModel.onUiEvent(HuddleUiEvent.StopDiscovery)
        }
    }
    val navigationState = rememberNavigationEventState(NavigationEventInfo.None)
    if (LocalNavigationEventDispatcherOwner.current != null) {
        NavigationBackHandler(
            state = navigationState,
            isBackEnabled = state.canGoBack && !state.isWorking,
            onBackCompleted = { viewModel.onUiEvent(HuddleUiEvent.Back) },
        )
    }
    HuddleScreen(
        uiState = state,
        onUiEvent = { event ->
            val connects = event == HuddleUiEvent.Join || event == HuddleUiEvent.Host || event == HuddleUiEvent.Reconnect || event is HuddleUiEvent.PeerSelected || event is HuddleUiEvent.PeerInvitationAccepted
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
    )
}

/** Visibility follows START/STOP; pausing discovery preserves the admitted activity channels. */
@Composable
private fun rememberHuddleForeground(): Boolean {
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    var foreground by remember(lifecycle) { mutableStateOf(lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)) }
    DisposableEffect(lifecycle) {
        val observer = LifecycleEventObserver { _, event ->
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
) {
    var confirmClear by remember { mutableStateOf(false) }
    var showInvite by remember { mutableStateOf(false) }
    var showCreate by remember { mutableStateOf(false) }
    val clipboard = LocalClipboardManager.current
    val nearby = uiState.nearby
    val showProfile = nearby != null && !nearby.isLoadingProfile && (uiState.isEditingProfile || (nearby.isSupported && nearby.profile == null))
    val invite: () -> Unit = {
        if (nearby != null) onUiEvent(HuddleUiEvent.OpenNearby) else showInvite = true
    }
    HuddleTheme {
        val workspace = (uiState.stage == HuddleStage.CANVAS && (uiState.isPrivateCanvas || nearby != null)) || (uiState.stage == HuddleStage.HISTORY && uiState.selectedHistory == null)
        BoxWithConstraints(
            modifier.fillMaxSize().background(Color.Black)
                .onPreviewKeyEvent { event ->
                    if (!workspace && event.key == Key.Escape && event.type == KeyEventType.KeyUp && uiState.canGoBack && !uiState.isWorking) {
                        onUiEvent(HuddleUiEvent.Back)
                        true
                    } else {
                        false
                    }
                },
        ) {
            val expanded = maxWidth >= 900.dp
            Box(Modifier.fillMaxSize().orbitalAtmosphere(uiState.stage)) {
                Column(Modifier.fillMaxSize().safeDrawingPadding()) {
                    if (!workspace) OrbitalHeader(uiState, onUiEvent, Modifier.fillMaxWidth().padding(horizontal = if (expanded) 40.dp else 16.dp, vertical = 12.dp))
                    val needsPermission = needsNetworkPermission && if (nearby != null) {
                        nearby.profile != null && nearby.isSupported
                    } else {
                        uiState.stage == HuddleStage.JOIN || uiState.hasRoom
                    }
                    if (needsPermission) {
                        PermissionNotice(onRequestNetworkPermission, onOpenNetworkSettings, native = nearby != null)
                    }
                    val error = uiState.actionError ?: nearby?.error ?: uiState.room.error
                    if (error != null && !showProfile && (workspace || uiState.isConnected || !uiState.hasRoom || uiState.stage == HuddleStage.NEARBY)) {
                        Column(Modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 8.dp)) {
                            Text(error, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
                            if (workspace && uiState.room.status == RoomConnectionStatus.DISCONNECTED && uiState.hasRoom) {
                                TextButton(onClick = { onUiEvent(HuddleUiEvent.Reconnect) }, enabled = !uiState.isWorking, modifier = Modifier.huddlePointer(!uiState.isWorking)) { Text(stringResource(Res.string.huddle_reconnect)) }
                            }
                            if (nearby?.isSupported == true && uiState.stage == HuddleStage.NEARBY && !needsPermission) {
                                Row {
                                    TextButton(onClick = { onUiEvent(HuddleUiEvent.StartDiscovery) }, enabled = !uiState.isWorking, modifier = Modifier.huddlePointer(!uiState.isWorking)) { Text(stringResource(Res.string.nearby_retry)) }
                                    TextButton(onClick = onOpenNetworkSettings, modifier = Modifier.huddlePointer()) { Text(stringResource(Res.string.huddle_settings)) }
                                }
                            }
                        }
                    }
                    val scene = Modifier.weight(1f).fillMaxWidth()
                    when (uiState.stage) {
                        HuddleStage.ENTRY -> OrbitalEntryScene(uiState, onUiEvent, expanded, onCreate = { showCreate = true }, modifier = scene)

                        HuddleStage.JOIN -> OrbitalJoinScene(uiState, onUiEvent, expanded, scene)

                        HuddleStage.NEARBY -> OrbitalNearbyScene(uiState, onUiEvent, scene)

                        HuddleStage.ROOM -> OrbitalRoomScene(uiState, onUiEvent, expanded, onInvite = invite, modifier = scene)

                        HuddleStage.CANVAS -> if (workspace) {
                            CanvasWorkspaceScreen(uiState = uiState.workspace, onUiEvent = { onUiEvent(HuddleUiEvent.Workspace(it)) }, modifier = scene)
                        } else {
                            OrbitalCanvasScene(uiState, onUiEvent, expanded, onClear = { confirmClear = true }, onInvite = invite, modifier = scene)
                        }

                        HuddleStage.TOOLS -> OrbitalToolsScene(uiState, onUiEvent, scene)

                        HuddleStage.HISTORY -> if (uiState.selectedHistory == null) {
                            Column(scene) {
                                Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically) {
                                    TextButton(onClick = { onUiEvent(HuddleUiEvent.Back) }, modifier = Modifier.huddlePointer()) { Text(stringResource(Res.string.canvas_archive_back)) }
                                    Spacer(Modifier.weight(1f))
                                    TextButton(onClick = { onUiEvent(HuddleUiEvent.DuplicateSavedCanvas) }, modifier = Modifier.huddlePointer()) { Text(stringResource(Res.string.canvas_edit_copy)) }
                                }
                                CanvasWorkspaceScreen(uiState = uiState.workspace, onUiEvent = { onUiEvent(HuddleUiEvent.Workspace(it)) }, modifier = Modifier.weight(1f))
                            }
                        } else {
                            OrbitalHistoryScene(uiState, scene)
                        }
                    }
                }
            }
        }
        if (showProfile) {
            OrbitalProfileDialog(uiState.copy(actionError = uiState.actionError ?: nearby.error), onUiEvent)
        } else if (nearby?.invitation != null) {
            OrbitalPeerInvitation(uiState, onUiEvent)
        }
        if (showInvite && nearby == null) {
            AlertDialog(
                onDismissRequest = { showInvite = false },
                text = { HuddleInvitePanel(uiState.room.inviteLinks, onCopy = { clipboard.setText(AnnotatedString(it)) }) },
                confirmButton = { TextButton(onClick = { showInvite = false }, modifier = Modifier.huddlePointer()) { Text(stringResource(Res.string.huddle_close)) } },
                containerColor = HuddleStyle.colors.paper,
            )
        }
        if (showCreate && nearby == null) {
            AlertDialog(
                onDismissRequest = { showCreate = false },
                title = { Text(stringResource(Res.string.huddle_host), style = MaterialTheme.typography.titleLarge) },
                text = {
                    Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
                        OrbitalConnectionField(
                            label = stringResource(Res.string.huddle_name),
                            value = uiState.displayName,
                            placeholder = stringResource(Res.string.huddle_name_placeholder),
                            enabled = !uiState.isWorking,
                            onValue = { onUiEvent(HuddleUiEvent.NameChanged(it)) },
                        )
                        Text(stringResource(Res.string.huddle_prototype_hint), color = HuddleStyle.colors.muted, style = MaterialTheme.typography.labelSmall)
                    }
                },
                confirmButton = {
                    HuddleAction(stringResource(Res.string.huddle_host), enabled = uiState.canCreate, onClick = {
                        showCreate = false
                        onUiEvent(HuddleUiEvent.Host)
                    })
                },
                dismissButton = { TextButton(onClick = { showCreate = false }, modifier = Modifier.huddlePointer()) { Text(stringResource(Res.string.huddle_cancel)) } },
                containerColor = HuddleStyle.colors.paper,
            )
        }
        if (confirmClear) {
            AlertDialog(
                onDismissRequest = { confirmClear = false },
                title = { Text(stringResource(Res.string.huddle_clear_title)) },
                text = { Text(stringResource(Res.string.huddle_clear_message)) },
                confirmButton = {
                    TextButton(onClick = {
                        confirmClear = false
                        onUiEvent(HuddleUiEvent.ClearBoard)
                    }, modifier = Modifier.huddlePointer()) { Text(stringResource(Res.string.huddle_clear)) }
                },
                dismissButton = { TextButton(onClick = { confirmClear = false }, modifier = Modifier.huddlePointer()) { Text(stringResource(Res.string.huddle_cancel)) } },
                containerColor = HuddleStyle.colors.paper,
            )
        }
    }
}

@Composable
private fun PermissionNotice(onRequest: () -> Unit, onSettings: () -> Unit, native: Boolean) {
    Column(Modifier.fillMaxWidth().widthIn(max = 600.dp).padding(horizontal = 24.dp, vertical = 8.dp)) {
        Text(stringResource(if (native) Res.string.nearby_permission else Res.string.huddle_permission), style = MaterialTheme.typography.bodySmall)
        Row {
            TextButton(onClick = onRequest, modifier = Modifier.huddlePointer()) { Text(stringResource(if (native) Res.string.nearby_allow else Res.string.huddle_allow)) }
            TextButton(onClick = onSettings, modifier = Modifier.huddlePointer()) { Text(stringResource(Res.string.huddle_settings)) }
        }
    }
}

@Preview(device = "spec:width=390dp,height=844dp,dpi=420")
@Composable
private fun HuddleWelcomePreview() {
    AppTheme { HuddleScreen(HuddleUiState(canHost = false), {}) }
}

@Preview(device = "spec:width=1280dp,height=900dp,dpi=160")
@Composable
private fun HuddleWelcomeDesktopPreview() {
    AppTheme { HuddleScreen(HuddleUiState(canHost = true), {}) }
}

@Preview(device = "spec:width=390dp,height=844dp,dpi=420")
@Composable
private fun HuddleJoinPreview() {
    AppTheme { HuddleScreen(HuddleUiState(stage = HuddleStage.JOIN), {}) }
}

@Preview(device = "spec:width=390dp,height=600dp,dpi=420", fontScale = 1.3f)
@Composable
private fun HuddleJoinLargeTextPreview() {
    val density = LocalDensity.current
    // The local recorder applies device dimensions; make this font scale explicit as well.
    CompositionLocalProvider(LocalDensity provides Density(density.density, fontScale = 1.3f)) {
        AppTheme { HuddleScreen(HuddleUiState(stage = HuddleStage.JOIN), {}) }
    }
}

@Preview(device = "spec:width=900dp,height=650dp,dpi=160")
@Composable
private fun HuddleCompactDesktopPreview() {
    AppTheme { HuddleScreen(HuddleUiState(canHost = true), {}) }
}

@Preview(device = "spec:width=390dp,height=844dp,dpi=420")
@Composable
private fun HuddleConnectedPreview() {
    AppTheme { HuddleScreen(HuddlePreviewData.connected().copy(stage = HuddleStage.ROOM), {}) }
}

@Preview(device = "spec:width=390dp,height=844dp,dpi=420")
@Composable
private fun HuddleCanvasDarkPreview() {
    AppTheme { HuddleScreen(HuddlePreviewData.connected().copy(stage = HuddleStage.CANVAS), {}) }
}

@Preview(device = "spec:width=1280dp,height=900dp,dpi=160")
@Composable
private fun HuddleCanvasDesktopPreview() {
    AppTheme { HuddleScreen(HuddlePreviewData.connected(isHost = true).copy(stage = HuddleStage.CANVAS), {}) }
}

@Preview(device = "spec:width=390dp,height=844dp,dpi=420")
@Composable
private fun HuddleToolsPreview() {
    AppTheme { HuddleScreen(HuddlePreviewData.connected().copy(stage = HuddleStage.TOOLS), {}) }
}

@Preview(device = "spec:width=390dp,height=844dp,dpi=420")
@Composable
private fun HuddleDisconnectedPreview() {
    AppTheme { HuddleScreen(HuddlePreviewData.disconnected().copy(stage = HuddleStage.CANVAS), {}) }
}

@Preview(device = "spec:width=390dp,height=844dp,dpi=420")
@Composable
private fun HuddleNearbyEmptyPreview() {
    AppTheme { HuddleScreen(nearbyPreviewState(), {}) }
}

@Preview(device = "spec:width=390dp,height=844dp,dpi=420")
@Composable
private fun HuddleNearbyPeoplePreview() {
    AppTheme { HuddleScreen(nearbyPreviewState(people = true), {}) }
}

@Preview(device = "spec:width=1280dp,height=900dp,dpi=160")
@Composable
private fun HuddleNearbyDesktopPreview() {
    AppTheme { HuddleScreen(nearbyPreviewState(people = true), {}) }
}

@Preview(device = "spec:width=390dp,height=844dp,dpi=420")
@Composable
private fun HuddleProfilePreview() {
    AppTheme { HuddleScreen(nearbyPreviewState().copy(isEditingProfile = true, displayName = "Ved"), {}) }
}

/** Named fixtures exist only in design previews and never populate the production discovery list. */
private fun nearbyPreviewState(people: Boolean = false): HuddleUiState = HuddleUiState(
    stage = HuddleStage.NEARBY,
    nearby = NearbyPeopleState(
        profile = PeerProfile("preview-ved", "Ved"),
        isLoadingProfile = false,
        people = if (people) {
            listOf("Alex", "Mia", "Sam").mapIndexed { index, name ->
                NearbyPerson("preview-endpoint-$index", PeerProfile("preview-person-$index", name))
            }
        } else {
            emptyList()
        },
    ),
)
