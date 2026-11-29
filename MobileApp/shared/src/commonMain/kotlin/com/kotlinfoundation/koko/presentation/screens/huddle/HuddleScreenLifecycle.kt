package com.kotlinfoundation.koko.presentation.screens.huddle

import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.navigationevent.NavigationEventInfo
import androidx.navigationevent.compose.LocalNavigationEventDispatcherOwner
import androidx.navigationevent.compose.NavigationBackHandler
import androidx.navigationevent.compose.rememberNavigationEventState
import com.kotlinfoundation.koko.util.permissions.AppPermissionState

@Composable
internal fun HuddleDiscoveryLifecycle(
    state: HuddleUiState,
    foreground: Boolean,
    permission: AppPermissionState,
    viewModel: HuddleViewModel,
) {
    HuddlePermissionAfterProfile(state, foreground, permission)
    val profile = state.nearby?.profile
    val discoveryAvailable = profile != null && state.nearby.isSupported
    val foregroundReady = foreground && !state.isEditingProfile
    val canDiscover = foregroundReady && permission.isGranted && discoveryAvailable
    DisposableEffect(viewModel, profile?.id, canDiscover) {
        if (canDiscover) viewModel.onUiEvent(HuddleUiEvent.StartDiscovery)
        onDispose {
            if (canDiscover) viewModel.onUiEvent(HuddleUiEvent.StopDiscovery)
        }
    }
}

@Composable
internal fun HuddleBackHandler(
    state: HuddleUiState,
    onUiEvent: (HuddleUiEvent) -> Unit,
) {
    val profile = state.nearby?.profile
    val navigationState = rememberNavigationEventState(NavigationEventInfo.None)
    val profileCanGoBack = state.isEditingProfile && profile != null
    if (LocalNavigationEventDispatcherOwner.current != null) {
        NavigationBackHandler(
            state = navigationState,
            isBackEnabled = (profileCanGoBack || state.canGoBack) && !state.isWorking,
            onBackCompleted = {
                onUiEvent(if (profileCanGoBack) HuddleUiEvent.DismissProfile else HuddleUiEvent.Back)
            },
        )
    }
}

@Composable
private fun HuddlePermissionAfterProfile(
    state: HuddleUiState,
    foreground: Boolean,
    permission: AppPermissionState,
) {
    val native = state.nearby != null
    val profile = state.nearby?.profile
    var profileWasMissing by remember { mutableStateOf(false) }
    var requestedAfterProfileSave by remember { mutableStateOf(false) }
    LaunchedEffect(state.nearby?.isLoadingProfile, profile?.id) {
        if (native && !state.nearby.isLoadingProfile && profile == null) profileWasMissing = true
    }
    LaunchedEffect(profile?.id, foreground, state.isWorking, state.isEditingProfile, permission.isGranted) {
        val profileReady = profileWasMissing && profile != null && !requestedAfterProfileSave
        val canPrompt = foreground && !state.isWorking && !state.isEditingProfile
        if (profileReady && canPrompt && state.nearby.isSupported) {
            requestedAfterProfileSave = true
            if (!permission.isGranted) permission.request()
        }
    }
}
