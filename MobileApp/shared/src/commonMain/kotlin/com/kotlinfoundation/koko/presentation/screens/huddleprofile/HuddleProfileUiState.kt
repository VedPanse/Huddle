package com.kotlinfoundation.koko.presentation.screens.huddleprofile

import com.kotlinfoundation.koko.domain.model.OrbColor
import io.github.vinceglb.filekit.PlatformFile

/** Local profile inputs; HuddleViewModel retains persistence, validation and identity ownership. */
data class HuddleProfileUiState(
    val displayName: String = "",
    val photo: List<Byte> = emptyList(),
    val orbColor: OrbColor = OrbColor.EMERALD,
    val isWorking: Boolean = false,
    val canDismiss: Boolean = false,
    val error: String? = null,
)

sealed interface HuddleProfileUiEvent {
    data class NameChanged(
        val value: String,
    ) : HuddleProfileUiEvent

    data class ColorSelected(
        val color: OrbColor,
    ) : HuddleProfileUiEvent

    data class PhotoSelected(
        val file: PlatformFile,
    ) : HuddleProfileUiEvent

    data object RemovePhoto : HuddleProfileUiEvent

    data object Save : HuddleProfileUiEvent

    data object Back : HuddleProfileUiEvent
}
