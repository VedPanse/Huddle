package com.kotlinfoundation.koko.presentation.screens.huddleprofile

import androidx.compose.foundation.background
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.kotlinfoundation.koko.generated.resources.Res
import com.kotlinfoundation.koko.generated.resources.huddle_name
import com.kotlinfoundation.koko.generated.resources.huddle_name_placeholder
import com.kotlinfoundation.koko.generated.resources.nearby_profile_caption
import com.kotlinfoundation.koko.generated.resources.nearby_profile_title
import com.kotlinfoundation.koko.generated.resources.orbital_color_hint
import com.kotlinfoundation.koko.presentation.components.huddle.HuddleStyle
import com.kotlinfoundation.koko.presentation.components.huddle.OrbitalConnectionField
import com.kotlinfoundation.koko.presentation.components.huddle.OrbitalProfilePhoto
import io.github.vinceglb.filekit.dialogs.FileKitType
import io.github.vinceglb.filekit.dialogs.compose.rememberFilePickerLauncher
import org.jetbrains.compose.resources.stringResource

/** A dedicated local-profile page; validation, identity and navigation remain with the owner. */
@Composable
fun HuddleProfileScreen(
    uiState: HuddleProfileUiState,
    onUiEvent: (HuddleProfileUiEvent) -> Unit,
    modifier: Modifier = Modifier,
) {
    val gallery =
        rememberFilePickerLauncher(type = FileKitType.Image) { file ->
            if (file != null) onUiEvent(HuddleProfileUiEvent.PhotoSelected(file))
        }
    val focusRequester = remember { FocusRequester() }
    LaunchedEffect(focusRequester) { focusRequester.requestFocus() }
    BoxWithConstraints(
        modifier =
            modifier
                .fillMaxSize()
                .background(Color.Black)
                .testTag("huddle-profile-page")
                .safeDrawingPadding()
                .imePadding()
                .onPreviewKeyEvent { event ->
                    val escapePressed = event.key == Key.Escape && event.type == KeyEventType.KeyDown
                    if (escapePressed && uiState.canDismiss && !uiState.isWorking) {
                        onUiEvent(HuddleProfileUiEvent.Back)
                        true
                    } else {
                        false
                    }
                }.focusRequester(focusRequester)
                .focusable(),
        contentAlignment = Alignment.Center,
    ) {
        HuddleProfileForm(
            uiState = uiState,
            onUiEvent = onUiEvent,
            onChoosePhoto = { gallery.launch() },
            expanded = maxWidth >= 700.dp,
            modifier =
                Modifier
                    .widthIn(max = 560.dp)
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 24.dp, vertical = 24.dp),
        )
    }
}

@Composable
private fun HuddleProfileForm(
    uiState: HuddleProfileUiState,
    onUiEvent: (HuddleProfileUiEvent) -> Unit,
    onChoosePhoto: () -> Unit,
    expanded: Boolean,
    modifier: Modifier = Modifier,
) {
    Column(modifier, horizontalAlignment = Alignment.CenterHorizontally) {
        Text(
            stringResource(Res.string.nearby_profile_title),
            modifier = Modifier.fillMaxWidth().semantics { heading() },
            style = MaterialTheme.typography.headlineLarge,
            color = HuddleStyle.colors.ink,
            textAlign = TextAlign.Center,
        )
        Spacer(Modifier.height(20.dp))
        OrbitalProfilePhoto(
            photo = uiState.photo,
            modifier = Modifier.size(if (expanded) 160.dp else 128.dp),
            color = uiState.orbColor,
        )
        Spacer(Modifier.height(20.dp))
        OrbitalConnectionField(
            label = stringResource(Res.string.huddle_name),
            value = uiState.displayName,
            placeholder = stringResource(Res.string.huddle_name_placeholder),
            enabled = !uiState.isWorking,
            shape = HuddleStyle.actionShape,
            onValue = { onUiEvent(HuddleProfileUiEvent.NameChanged(it)) },
        )
        Text(
            stringResource(Res.string.nearby_profile_caption),
            modifier = Modifier.fillMaxWidth().padding(top = 12.dp),
            style = MaterialTheme.typography.bodySmall,
            color = HuddleStyle.colors.muted,
        )
        Spacer(Modifier.height(24.dp))
        HuddleProfileColorPicker(
            selected = uiState.orbColor,
            enabled = !uiState.isWorking,
            expanded = expanded,
            onColor = { onUiEvent(HuddleProfileUiEvent.ColorSelected(it)) },
        )
        Spacer(Modifier.height(8.dp))
        HuddleProfilePhotoActions(uiState, onUiEvent, onChoosePhoto)
        if (uiState.photo.isNotEmpty()) {
            Text(
                stringResource(Res.string.orbital_color_hint),
                modifier = Modifier.fillMaxWidth().padding(top = 12.dp),
                style = MaterialTheme.typography.bodySmall,
                color = HuddleStyle.colors.muted,
            )
        }
        Spacer(Modifier.height(24.dp))
        HuddleProfileSaveActions(uiState, onUiEvent)
    }
}
