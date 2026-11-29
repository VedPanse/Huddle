package com.kotlinfoundation.koko.presentation.screens.huddleprofile

import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.kotlinfoundation.koko.domain.model.OrbColor
import com.kotlinfoundation.koko.generated.resources.Res
import com.kotlinfoundation.koko.generated.resources.huddle_cancel
import com.kotlinfoundation.koko.generated.resources.nearby_choose_photo
import com.kotlinfoundation.koko.generated.resources.nearby_remove_photo
import com.kotlinfoundation.koko.generated.resources.nearby_save_profile
import com.kotlinfoundation.koko.generated.resources.orbital_color_amber
import com.kotlinfoundation.koko.generated.resources.orbital_color_emerald
import com.kotlinfoundation.koko.generated.resources.orbital_color_glacier
import com.kotlinfoundation.koko.generated.resources.orbital_color_lava
import com.kotlinfoundation.koko.generated.resources.orbital_color_rose
import com.kotlinfoundation.koko.generated.resources.orbital_color_violet
import com.kotlinfoundation.koko.generated.resources.orbital_profile_color
import com.kotlinfoundation.koko.presentation.components.huddle.HuddleAction
import com.kotlinfoundation.koko.presentation.components.huddle.HuddleStyle
import com.kotlinfoundation.koko.presentation.components.huddle.OrbitalOrb
import com.kotlinfoundation.koko.presentation.components.huddle.huddlePointer
import org.jetbrains.compose.resources.stringResource

@Composable
internal fun HuddleProfilePhotoActions(
    uiState: HuddleProfileUiState,
    onUiEvent: (HuddleProfileUiEvent) -> Unit,
    onChoosePhoto: () -> Unit,
) {
    FlowRow(
        horizontalArrangement = Arrangement.spacedBy(12.dp, Alignment.CenterHorizontally),
        modifier = Modifier.fillMaxWidth(),
    ) {
        TextButton(
            onClick = onChoosePhoto,
            enabled = !uiState.isWorking,
            modifier = Modifier.heightIn(min = 48.dp).huddlePointer(!uiState.isWorking),
        ) { Text(stringResource(Res.string.nearby_choose_photo)) }
        if (uiState.photo.isNotEmpty()) {
            TextButton(
                onClick = { onUiEvent(HuddleProfileUiEvent.RemovePhoto) },
                enabled = !uiState.isWorking,
                modifier = Modifier.heightIn(min = 48.dp).huddlePointer(!uiState.isWorking),
            ) { Text(stringResource(Res.string.nearby_remove_photo)) }
        }
    }
}

/** Wrapped choices keep every planet reachable without a hidden horizontal carousel. */
@Composable
internal fun HuddleProfileColorPicker(
    selected: OrbColor,
    enabled: Boolean,
    expanded: Boolean,
    onColor: (OrbColor) -> Unit,
) {
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(
            stringResource(Res.string.orbital_profile_color),
            style = MaterialTheme.typography.labelMedium,
            color = HuddleStyle.colors.ink,
        )
        FlowRow(
            modifier = Modifier.fillMaxWidth().selectableGroup(),
            horizontalArrangement = Arrangement.spacedBy(12.dp, Alignment.CenterHorizontally),
            verticalArrangement = Arrangement.spacedBy(8.dp),
            maxItemsInEachRow = if (expanded) 6 else 3,
        ) {
            OrbColor.entries.forEach { color ->
                HuddleProfileColorChoice(color, selected = color == selected, enabled = enabled, onClick = { onColor(color) })
            }
        }
    }
}

@Composable
private fun HuddleProfileColorChoice(
    color: OrbColor,
    selected: Boolean,
    enabled: Boolean,
    onClick: () -> Unit,
) {
    val name = color.profileLabel()
    val foreground = if (selected) HuddleStyle.colors.ink else HuddleStyle.colors.muted
    Column(
        modifier =
            Modifier
                .width(72.dp)
                .selectable(selected = selected, enabled = enabled, role = Role.RadioButton, onClick = onClick)
                .huddlePointer(enabled)
                .testTag("profile-color-${color.id}")
                .semantics { contentDescription = name }
                .padding(horizontal = 4.dp, vertical = 4.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        OrbitalOrb(
            modifier = Modifier.size(40.dp).border(1.5.dp, if (selected) foreground else Color.Transparent, CircleShape),
            color = color,
            animated = false,
        )
        Text(name, style = MaterialTheme.typography.labelSmall, color = foreground, textAlign = TextAlign.Center)
    }
}

@Composable
internal fun HuddleProfileSaveActions(
    uiState: HuddleProfileUiState,
    onUiEvent: (HuddleProfileUiEvent) -> Unit,
) {
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        uiState.error?.let { error ->
            Text(
                error,
                modifier = Modifier.fillMaxWidth().semantics { liveRegion = LiveRegionMode.Polite },
                color = MaterialTheme.colorScheme.error,
                style = MaterialTheme.typography.bodySmall,
            )
        }
        HuddleAction(
            text = stringResource(Res.string.nearby_save_profile),
            onClick = { onUiEvent(HuddleProfileUiEvent.Save) },
            modifier = Modifier.fillMaxWidth(),
            enabled = uiState.displayName.isNotBlank() && !uiState.isWorking,
            loading = uiState.isWorking,
        )
        if (uiState.canDismiss) {
            TextButton(
                onClick = { onUiEvent(HuddleProfileUiEvent.Back) },
                modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp).huddlePointer(!uiState.isWorking),
                enabled = !uiState.isWorking,
            ) { Text(stringResource(Res.string.huddle_cancel)) }
        }
    }
}

@Composable
private fun OrbColor.profileLabel(): String =
    stringResource(
        when (this) {
            OrbColor.EMERALD -> Res.string.orbital_color_emerald
            OrbColor.LAVA -> Res.string.orbital_color_lava
            OrbColor.AMBER -> Res.string.orbital_color_amber
            OrbColor.ROSE -> Res.string.orbital_color_rose
            OrbColor.GLACIER -> Res.string.orbital_color_glacier
            OrbColor.VIOLET -> Res.string.orbital_color_violet
        },
    )
