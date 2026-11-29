package com.kotlinfoundation.koko.presentation.screens.huddle

import com.kotlinfoundation.koko.presentation.screens.huddleprofile.HuddleProfileUiEvent
import com.kotlinfoundation.koko.presentation.screens.huddleprofile.HuddleProfileUiState

/** Profile presentation shares the existing state owner, repositories and stable local identity. */
internal fun HuddleUiState.profileUiState(): HuddleProfileUiState =
    HuddleProfileUiState(
        displayName = displayName,
        photo = profilePhoto,
        orbColor = profileOrbColor,
        isWorking = isWorking,
        canDismiss = nearby?.profile != null,
        error = actionError ?: nearby?.error,
    )

internal fun HuddleProfileUiEvent.huddleEvent(): HuddleUiEvent =
    when (this) {
        is HuddleProfileUiEvent.NameChanged -> HuddleUiEvent.NameChanged(value)
        is HuddleProfileUiEvent.ColorSelected -> HuddleUiEvent.ProfileOrbColorSelected(color)
        is HuddleProfileUiEvent.PhotoSelected -> HuddleUiEvent.ProfilePhotoSelected(file)
        HuddleProfileUiEvent.RemovePhoto -> HuddleUiEvent.RemoveProfilePhoto
        HuddleProfileUiEvent.Save -> HuddleUiEvent.SaveProfile
        HuddleProfileUiEvent.Back -> HuddleUiEvent.DismissProfile
    }
