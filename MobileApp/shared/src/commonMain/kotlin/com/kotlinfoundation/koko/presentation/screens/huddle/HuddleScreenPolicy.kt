package com.kotlinfoundation.koko.presentation.screens.huddle

import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEvent
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.type

internal fun HuddleUiState.showsProfile(): Boolean {
    val people = nearby ?: return false
    val needsInitialProfile = people.isSupported && people.profile == null
    return !people.isLoadingProfile && (isEditingProfile || needsInitialProfile)
}

internal fun HuddleUiState.showsWorkspace(): Boolean {
    val canvas = stage == HuddleStage.CANVAS && (isPrivateCanvas || nearby != null)
    val archive = stage == HuddleStage.HISTORY && selectedHistory == null
    return canvas || archive
}

internal fun KeyEvent.isHuddleBackKey(
    state: HuddleUiState,
    workspace: Boolean,
): Boolean {
    val escapeReleased = key == Key.Escape && type == KeyEventType.KeyUp
    val canNavigate = state.canGoBack && !state.isWorking
    return !workspace && escapeReleased && canNavigate
}

internal fun HuddleUiEvent.needsConnectionPermission(): Boolean =
    when (this) {
        HuddleUiEvent.Join, HuddleUiEvent.Host, HuddleUiEvent.Reconnect -> true

        is HuddleUiEvent.LeaveAndInvite, is HuddleUiEvent.PeerSelected, is HuddleUiEvent.PeerInvitationAccepted,
        is HuddleUiEvent.RetryPeerInvitation,
        -> true

        is HuddleUiEvent.Group -> event.isStartAction()

        else -> false
    }
