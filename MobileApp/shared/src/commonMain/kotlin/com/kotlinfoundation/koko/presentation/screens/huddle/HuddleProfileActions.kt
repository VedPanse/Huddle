package com.kotlinfoundation.koko.presentation.screens.huddle

import com.kotlinfoundation.koko.data.repository.NearbyRoomRepository
import com.kotlinfoundation.koko.data.repository.ProfilePhotoLoader
import com.kotlinfoundation.koko.domain.model.OrbColor
import com.kotlinfoundation.koko.domain.model.drawing.DrawingLimits
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update

/** Owns the local profile actions while the ViewModel retains the lifecycle and effect scope. */
internal class HuddleProfileActions(
    private val input: MutableStateFlow<HuddleUiState>,
    private val nearby: NearbyRoomRepository?,
    private val photoLoader: ProfilePhotoLoader?,
    private val runAction: (suspend () -> Result<Unit>) -> Unit,
) {
    fun handle(event: HuddleUiEvent): Boolean =
        when (event) {
            is HuddleUiEvent.NameChanged -> {
                input.update { it.copy(displayName = event.value.take(DrawingLimits.MAX_NAME_LENGTH)) }
                true
            }

            is HuddleUiEvent.ProfilePhotoSelected -> {
                if (photoLoader != null) {
                    runAction {
                        photoLoader.load(event.file).map { bytes -> input.update { it.copy(profilePhoto = bytes) } }
                    }
                }
                true
            }

            is HuddleUiEvent.ProfileOrbColorSelected -> {
                input.update { it.copy(profileOrbColor = event.color) }
                true
            }

            HuddleUiEvent.EditProfile -> {
                val profile = nearby?.peopleState?.value?.profile
                input.update {
                    it.copy(
                        isEditingProfile = true,
                        displayName = profile?.displayName.orEmpty(),
                        profilePhoto = profile?.photoBytes.orEmpty(),
                        profileOrbColor = profile?.orbColor ?: OrbColor.EMERALD,
                    )
                }
                true
            }

            HuddleUiEvent.DismissProfile -> {
                input.update { it.copy(isEditingProfile = false) }
                true
            }

            HuddleUiEvent.SaveProfile -> {
                nearby?.let { people ->
                    runAction {
                        people
                            .saveProfile(
                                input.value.displayName.trim(),
                                input.value.profilePhoto,
                                input.value.profileOrbColor,
                            ).onSuccess { input.update { it.copy(isEditingProfile = false) } }
                    }
                }
                true
            }

            HuddleUiEvent.RemoveProfilePhoto -> {
                input.update { it.copy(profilePhoto = emptyList()) }
                true
            }

            else -> {
                false
            }
        }
}
