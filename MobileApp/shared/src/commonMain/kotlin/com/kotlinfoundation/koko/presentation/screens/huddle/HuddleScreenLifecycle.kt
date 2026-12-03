package com.kotlinfoundation.koko.presentation.screens.huddle

import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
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

