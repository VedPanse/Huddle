package com.kotlinfoundation.koko.presentation.components.huddle

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import com.kotlinfoundation.koko.domain.model.OrbColor
import com.kotlinfoundation.koko.generated.resources.Res
import com.kotlinfoundation.koko.generated.resources.canvas_new_draft
import com.kotlinfoundation.koko.generated.resources.canvas_saved_more
import com.kotlinfoundation.koko.generated.resources.canvas_start_private
import com.kotlinfoundation.koko.generated.resources.huddle_cancel
import com.kotlinfoundation.koko.generated.resources.huddle_name
import com.kotlinfoundation.koko.generated.resources.huddle_name_placeholder
import com.kotlinfoundation.koko.generated.resources.nearby_choose_photo
import com.kotlinfoundation.koko.generated.resources.nearby_create_huddle
import com.kotlinfoundation.koko.generated.resources.nearby_empty_caption
import com.kotlinfoundation.koko.generated.resources.nearby_empty_title
import com.kotlinfoundation.koko.generated.resources.nearby_invitation_caption
import com.kotlinfoundation.koko.generated.resources.nearby_invitation_title
import com.kotlinfoundation.koko.generated.resources.nearby_join_activity
import com.kotlinfoundation.koko.generated.resources.nearby_not_now
import com.kotlinfoundation.koko.generated.resources.nearby_people_caption
import com.kotlinfoundation.koko.generated.resources.nearby_profile_caption
import com.kotlinfoundation.koko.generated.resources.nearby_profile_title
import com.kotlinfoundation.koko.generated.resources.nearby_remove_photo
import com.kotlinfoundation.koko.generated.resources.nearby_save_profile
import com.kotlinfoundation.koko.generated.resources.nearby_unavailable
import com.kotlinfoundation.koko.generated.resources.orbital_color_amber
import com.kotlinfoundation.koko.generated.resources.orbital_color_emerald
import com.kotlinfoundation.koko.generated.resources.orbital_color_glacier
import com.kotlinfoundation.koko.generated.resources.orbital_color_hint
import com.kotlinfoundation.koko.generated.resources.orbital_color_lava
import com.kotlinfoundation.koko.generated.resources.orbital_color_rose
import com.kotlinfoundation.koko.generated.resources.orbital_color_violet
import com.kotlinfoundation.koko.generated.resources.orbital_history_empty
import com.kotlinfoundation.koko.generated.resources.orbital_history_empty_caption
import com.kotlinfoundation.koko.generated.resources.orbital_history_more
import com.kotlinfoundation.koko.generated.resources.orbital_history_scroll
import com.kotlinfoundation.koko.generated.resources.orbital_past_huddles
import com.kotlinfoundation.koko.generated.resources.orbital_profile_color
import com.kotlinfoundation.koko.presentation.screens.huddle.HuddleUiEvent
import com.kotlinfoundation.koko.presentation.screens.huddle.HuddleUiState
import io.github.vinceglb.filekit.dialogs.FileKitType
import io.github.vinceglb.filekit.dialogs.compose.rememberFilePickerLauncher
import kotlinx.coroutines.launch
import org.jetbrains.compose.resources.stringResource

/** Actual discovered profiles are the home screen. No sample peers or address entry are inserted. */
@Composable
internal fun OrbitalNearbyScene(
    state: HuddleUiState,
    onEvent: (HuddleUiEvent) -> Unit,
    modifier: Modifier = Modifier,
    grid: LazyGridState = rememberLazyGridState(),
) {
    val nearby = state.nearby ?: return
    val scope = rememberCoroutineScope()
    BoxWithConstraints(modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
        LazyVerticalGrid(
            state = grid,
            columns = GridCells.Adaptive(if (maxWidth >= 900.dp) 200.dp else 152.dp),
            modifier = Modifier.widthIn(max = 1120.dp).fillMaxSize().padding(horizontal = 24.dp),
            verticalArrangement = Arrangement.spacedBy(24.dp),
            horizontalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            item(key = "nearby-hero", span = { GridItemSpan(maxLineSpan) }) {
                val hasPeople = nearby.people.isNotEmpty()
                Column(
                    Modifier.fillMaxWidth().height(maxHeight.coerceAtLeast(if (hasPeople) 720.dp else 460.dp)).padding(vertical = 24.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    if (hasPeople) {
                        OrbitalPeopleRail(state, onEvent)
                        Spacer(Modifier.height(12.dp))
                    }
                    Spacer(Modifier.weight(1f))
                    OrbitalPeopleOrbit(state, Modifier.fillMaxWidth().height(if (hasPeople) 340.dp else 176.dp))
                    Spacer(Modifier.height(32.dp))
                    if (state.canCreateHuddle) {
                        HuddleAction(
                            text = stringResource(Res.string.nearby_create_huddle),
                            onClick = { onEvent(HuddleUiEvent.CreateHuddle) },
                            modifier = Modifier.widthIn(max = 280.dp).fillMaxWidth().testTag("nearby-create-huddle"),
                            enabled = !state.isWorking,
                            loading = state.isWorking,
                        )
                    } else {
                        Text(
                            stringResource(if (nearby.isSupported) Res.string.nearby_empty_title else Res.string.nearby_unavailable),
                            style = MaterialTheme.typography.titleLarge,
                            textAlign = TextAlign.Center,
                        )
                    }
                    if (nearby.isSupported) {
                        Spacer(Modifier.height(16.dp))
                        Text(
                            stringResource(if (hasPeople) Res.string.nearby_people_caption else Res.string.nearby_empty_caption),
                            style = MaterialTheme.typography.bodySmall,
                            color = HuddleStyle.colors.muted,
                            textAlign = TextAlign.Center,
                            modifier = Modifier.widthIn(max = 520.dp),
                        )
                    }
                    if (!state.canCreateHuddle) {
                        Spacer(Modifier.height(16.dp))
                        TextButton(
                            onClick = {
                                onEvent(HuddleUiEvent.NewPrivateCanvas)
                            },
                            enabled = !state.isWorking,
                            modifier =
                                Modifier
                                    .huddlePointer(
                                        !state.isWorking,
                                    ).testTag("nearby-private-canvas"),
                        ) {
                            Text(stringResource(Res.string.canvas_start_private), color = HuddleStyle.colors.ink)
                        }
                    }
                    Spacer(Modifier.weight(1f))
                    TextButton(onClick = { scope.launch { grid.animateScrollToItem(1) } }, modifier = Modifier.huddlePointer()) {
                        Text(
                            stringResource(Res.string.orbital_history_scroll),
                            style = MaterialTheme.typography.labelMedium,
                            color = HuddleStyle.colors.muted,
                        )
                    }
                }
            }
            item(key = "history-heading", span = { GridItemSpan(maxLineSpan) }) {
                Column(Modifier.fillMaxWidth().padding(top = 36.dp, bottom = 8.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text(stringResource(Res.string.orbital_past_huddles), style = MaterialTheme.typography.titleLarge)
                    TextButton(
                        onClick = {
                            onEvent(HuddleUiEvent.NewPrivateCanvas)
                        },
                        enabled = !state.isWorking,
                        modifier =
                            Modifier.huddlePointer(
                                !state.isWorking,
                            ),
                    ) { Text(stringResource(Res.string.canvas_new_draft)) }
                    if (state.history.isEmpty() && state.savedCanvases.isEmpty()) {
                        Text(stringResource(Res.string.orbital_history_empty), style = MaterialTheme.typography.bodyMedium)
                        Text(
                            stringResource(Res.string.orbital_history_empty_caption),
                            style = MaterialTheme.typography.bodySmall,
                            color = HuddleStyle.colors.muted,
                        )
                    }
                }
            }
            items(state.savedCanvases, key = { "canvas-${it.id}" }) { saved ->
                CanvasSavedWorkCard(saved, onOpen = { onEvent(HuddleUiEvent.SavedCanvasSelected(saved.id)) }, enabled = !state.isWorking)
            }
            if (state.hasMoreCanvases) {
                item(key = "canvas-more", span = { GridItemSpan(maxLineSpan) }) {
                    TextButton(
                        onClick = {
                            onEvent(HuddleUiEvent.LoadMoreCanvases)
                        },
                        enabled = !state.isWorking,
                        modifier =
                            Modifier.huddlePointer(
                                !state.isWorking,
                            ),
                    ) { Text(stringResource(Res.string.canvas_saved_more)) }
                }
            }
            items(
                state.history.filterNot { legacy ->
                    state.savedCanvases.any { it.id == legacy.id }
                },
                key = { "history-${it.id}" },
            ) { history ->
                OrbitalHistoryCard(history, onOpen = { onEvent(HuddleUiEvent.HistorySelected(history.id)) }, enabled = !state.isWorking)
            }
            if (state.hasMoreHistory) {
                item(key = "history-more", span = { GridItemSpan(maxLineSpan) }) {
                    TextButton(onClick = {
                        onEvent(HuddleUiEvent.LoadMoreHistory)
                    }, enabled = !state.isLoadingHistory, modifier = Modifier.huddlePointer(!state.isLoadingHistory)) {
                        Text(stringResource(Res.string.orbital_history_more))
                    }
                }
            }
            item(key = "history-footer", span = { GridItemSpan(maxLineSpan) }) { Spacer(Modifier.height(48.dp)) }
        }
    }
}

/** Photos remain local byte models; Coil never receives a remote profile URL. */
@Composable
internal fun OrbitalProfilePhoto(
    photo: List<Byte>,
    modifier: Modifier = Modifier,
    color: OrbColor = OrbColor.EMERALD,
    animated: Boolean = true,
) {
    Box(modifier.clip(CircleShape).background(HuddleStyle.colors.paper), contentAlignment = Alignment.Center) {
        if (photo.isEmpty()) {
            OrbitalOrb(Modifier.fillMaxSize(), color = color, animated = animated)
        } else {
            val bytes = remember(photo) { photo.toByteArray() }
            AsyncImage(model = bytes, contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
        }
    }
}

/** First-use profile setup and later editing share the same local settings, without an account. */
@Composable
internal fun OrbitalProfileDialog(
    state: HuddleUiState,
    onEvent: (HuddleUiEvent) -> Unit,
) {
    val gallery =
        rememberFilePickerLauncher(type = FileKitType.Image) { file ->
            if (file != null) onEvent(HuddleUiEvent.ProfilePhotoSelected(file))
        }
    val existing = state.nearby?.profile != null
    AlertDialog(
        onDismissRequest = { if (existing) onEvent(HuddleUiEvent.DismissProfile) },
        title = { Text(stringResource(Res.string.nearby_profile_title), style = MaterialTheme.typography.titleLarge) },
        text = {
            Column(
                Modifier.verticalScroll(rememberScrollState()),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                OrbitalProfilePhoto(state.profilePhoto, Modifier.size(104.dp), color = state.profileOrbColor)
                OrbitalColorPicker(state.profileOrbColor, !state.isWorking) { onEvent(HuddleUiEvent.ProfileOrbColorSelected(it)) }
                if (state.profilePhoto.isNotEmpty()) {
                    Text(
                        stringResource(Res.string.orbital_color_hint),
                        style = MaterialTheme.typography.labelSmall,
                        color = HuddleStyle.colors.muted,
                    )
                }
                TextButton(
                    onClick = {
                        gallery.launch()
                    },
                    enabled = !state.isWorking,
                    modifier =
                        Modifier.huddlePointer(
                            !state.isWorking,
                        ),
                ) { Text(stringResource(Res.string.nearby_choose_photo)) }
                if (state.profilePhoto.isNotEmpty()) {
                    TextButton(
                        onClick = {
                            onEvent(HuddleUiEvent.RemoveProfilePhoto)
                        },
                        enabled = !state.isWorking,
                        modifier =
                            Modifier.huddlePointer(
                                !state.isWorking,
                            ),
                    ) { Text(stringResource(Res.string.nearby_remove_photo)) }
                }
                OrbitalConnectionField(
                    stringResource(Res.string.huddle_name),
                    state.displayName,
                    stringResource(Res.string.huddle_name_placeholder),
                    !state.isWorking,
                ) { onEvent(HuddleUiEvent.NameChanged(it)) }
                Text(
                    stringResource(Res.string.nearby_profile_caption),
                    style = MaterialTheme.typography.bodySmall,
                    color = HuddleStyle.colors.muted,
                )
                state.actionError?.let { Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall) }
            }
        },
        confirmButton = {
            HuddleAction(
                stringResource(Res.string.nearby_save_profile),
                { onEvent(HuddleUiEvent.SaveProfile) },
                enabled =
                    state.displayName.isNotBlank() && !state.isWorking,
                loading = state.isWorking,
            )
        },
        dismissButton =
            if (existing) {
                {
                    TextButton(onClick = {
                        onEvent(HuddleUiEvent.DismissProfile)
                    }, modifier = Modifier.huddlePointer()) { Text(stringResource(Res.string.huddle_cancel)) }
                }
            } else {
                null
            },
        containerColor = HuddleStyle.colors.paper,
    )
}

/** A radio/profile connection never silently grants access to the shared activity. */
@Composable
internal fun OrbitalPeerInvitation(
    state: HuddleUiState,
    onEvent: (HuddleUiEvent) -> Unit,
) {
    val invitation = state.nearby?.invitation ?: return
    AlertDialog(
        onDismissRequest = { onEvent(HuddleUiEvent.PeerInvitationDeclined(invitation.id)) },
        title = {
            Text(
                stringResource(Res.string.nearby_invitation_title, invitation.from.profile.displayName),
                style = MaterialTheme.typography.titleLarge,
            )
        },
        text = {
            Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(20.dp)) {
                OrbitalProfilePhoto(invitation.from.profile.photoBytes, Modifier.size(104.dp), color = invitation.from.profile.orbColor)
                Text(
                    stringResource(Res.string.nearby_invitation_caption),
                    style = MaterialTheme.typography.bodySmall,
                    color = HuddleStyle.colors.muted,
                )
            }
        },
        confirmButton = {
            HuddleAction(stringResource(Res.string.nearby_join_activity), {
                onEvent(HuddleUiEvent.PeerInvitationAccepted(invitation.id))
            }, enabled = !state.isWorking)
        },
        dismissButton = {
            TextButton(onClick = {
                onEvent(HuddleUiEvent.PeerInvitationDeclined(invitation.id))
            }, modifier = Modifier.huddlePointer()) { Text(stringResource(Res.string.nearby_not_now)) }
        },
        containerColor = HuddleStyle.colors.paper,
    )
}

@Composable
private fun OrbitalColorPicker(
    selected: OrbColor,
    enabled: Boolean,
    onColor: (OrbColor) -> Unit,
) {
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text(stringResource(Res.string.orbital_profile_color), style = MaterialTheme.typography.labelMedium)
        LazyRow(Modifier.fillMaxWidth().selectableGroup(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            items(OrbColor.entries, key = { it.id }) { color ->
                val name =
                    stringResource(
                        when (color) {
                            OrbColor.EMERALD -> Res.string.orbital_color_emerald
                            OrbColor.LAVA -> Res.string.orbital_color_lava
                            OrbColor.AMBER -> Res.string.orbital_color_amber
                            OrbColor.ROSE -> Res.string.orbital_color_rose
                            OrbColor.GLACIER -> Res.string.orbital_color_glacier
                            OrbColor.VIOLET -> Res.string.orbital_color_violet
                        },
                    )
                Column(
                    Modifier
                        .selectable(selected = color == selected, enabled = enabled, role = Role.RadioButton, onClick = { onColor(color) })
                        .huddlePointer(enabled)
                        .semantics { contentDescription = name }
                        .padding(4.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    OrbitalOrb(
                        Modifier.size(48.dp).border(
                            if (color ==
                                selected
                            ) {
                                1.dp
                            } else {
                                0.dp
                            },
                            if (color ==
                                selected
                            ) {
                                HuddleStyle.colors.ink
                            } else {
                                Color.Transparent
                            },
                            CircleShape,
                        ),
                        color = color,
                        animated = false,
                    )
                    Text(
                        name,
                        style = MaterialTheme.typography.labelSmall,
                        color =
                            if (color ==
                                selected
                            ) {
                                HuddleStyle.colors.ink
                            } else {
                                HuddleStyle.colors.muted
                            },
                    )
                }
            }
        }
    }
}
