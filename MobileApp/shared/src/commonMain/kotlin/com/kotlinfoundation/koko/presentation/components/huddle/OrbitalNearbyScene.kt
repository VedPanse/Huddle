package com.kotlinfoundation.koko.presentation.components.huddle

import com.kotlinfoundation.koko.domain.model.nearby.NearbyActivityPhase
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyGridScope
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import com.kotlinfoundation.koko.domain.model.OrbColor
import com.kotlinfoundation.koko.generated.resources.Res
import com.kotlinfoundation.koko.generated.resources.canvas_saved_more
import com.kotlinfoundation.koko.generated.resources.canvas_start_private
import com.kotlinfoundation.koko.generated.resources.session_return
import com.kotlinfoundation.koko.generated.resources.canvas_leave
import com.kotlinfoundation.koko.generated.resources.nearby_cancel_huddle
import com.kotlinfoundation.koko.generated.resources.nearby_create_huddle
import com.kotlinfoundation.koko.generated.resources.nearby_empty_caption
import com.kotlinfoundation.koko.generated.resources.nearby_invitation_caption
import com.kotlinfoundation.koko.generated.resources.nearby_invitation_title
import com.kotlinfoundation.koko.generated.resources.nearby_join_activity
import com.kotlinfoundation.koko.generated.resources.nearby_not_now
import com.kotlinfoundation.koko.generated.resources.nearby_people_caption
import com.kotlinfoundation.koko.generated.resources.nearby_searching
import com.kotlinfoundation.koko.generated.resources.nearby_discovery_paused
import com.kotlinfoundation.koko.generated.resources.nearby_start_searching
import com.kotlinfoundation.koko.generated.resources.nearby_unavailable
import com.kotlinfoundation.koko.generated.resources.orbital_history_empty
import com.kotlinfoundation.koko.generated.resources.orbital_history_empty_caption
import com.kotlinfoundation.koko.generated.resources.orbital_history_more
import com.kotlinfoundation.koko.generated.resources.orbital_history_scroll
import com.kotlinfoundation.koko.generated.resources.orbital_past_huddles
import com.kotlinfoundation.koko.presentation.screens.huddle.HuddleUiEvent
import com.kotlinfoundation.koko.presentation.screens.huddle.HuddleUiState
import com.kotlinfoundation.koko.presentation.screens.huddle.NearbyDiscoveryStatus
import com.kotlinfoundation.koko.presentation.screens.huddle.discoveryStatus
import com.kotlinfoundation.koko.util.isDesktopPlatform
import kotlinx.coroutines.launch
import org.jetbrains.compose.resources.stringResource

/** Actual discovered profiles are the home screen. No sample peers or address entry are inserted. */
@Composable
internal fun OrbitalNearbyScene(
    state: HuddleUiState,
    onEvent: (HuddleUiEvent) -> Unit,
    modifier: Modifier = Modifier,
    grid: LazyGridState = rememberLazyGridState(),
    walletHistory: Boolean? = null,
) {
    if (state.nearby == null) return
    val scope = rememberCoroutineScope()
    val textScale = LocalDensity.current.fontScale.coerceAtLeast(1f)
    BoxWithConstraints(modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
        val wallet = walletHistory ?: (!isDesktopPlatform && minOf(maxWidth, maxHeight) < 600.dp)
        LazyVerticalGrid(
            state = grid,
            columns = if (wallet) GridCells.Fixed(1) else GridCells.Adaptive((if (maxWidth >= 900.dp) 200.dp else 152.dp) * textScale),
            modifier =
                Modifier
                    .widthIn(max = 1120.dp)
                    .fillMaxSize()
                    .padding(horizontal = 24.dp)
                    .testTag("nearby-history-grid"),
            verticalArrangement = Arrangement.spacedBy(if (wallet) 0.dp else 24.dp),
            horizontalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            item(key = "nearby-hero", span = { GridItemSpan(maxLineSpan) }) {
                NearbyHomeHero(state, onEvent, maxHeight, onHistory = { scope.launch { grid.animateScrollToItem(1) } })
            }
            nearbyHistory(state, onEvent, wallet, textScale)
        }
    }
}

@Composable
private fun NearbyHomeHero(
    state: HuddleUiState,
    onEvent: (HuddleUiEvent) -> Unit,
    availableHeight: Dp,
    onHistory: () -> Unit,
) {
    if (state.nearby == null) return
    val hasPeople = nearbyIdentities(state).isNotEmpty()
    val minimumHeight =
        when {
            state.isWaitingStudio && state.isStudioHost -> 860.dp
            hasPeople -> 720.dp
            else -> 460.dp
        }
    Column(
        Modifier.fillMaxWidth().height(availableHeight.coerceAtLeast(minimumHeight)).padding(vertical = 24.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        if (hasPeople) {
            OrbitalPeopleRail(state, onEvent)
            Spacer(Modifier.height(12.dp))
        }
        Spacer(Modifier.weight(1f))
        OrbitalPeopleOrbit(state, Modifier.fillMaxWidth().height(if (hasPeople) 340.dp else 176.dp))
        Spacer(Modifier.height(32.dp))
        NearbyStartActions(state, onEvent, hasPeople)
        Spacer(Modifier.weight(1f))
        TextButton(onClick = onHistory, modifier = Modifier.huddlePointer()) {
            Text(
                stringResource(Res.string.orbital_history_scroll),
                style = MaterialTheme.typography.labelMedium,
                color = HuddleStyle.colors.muted,
            )
        }
    }
}

@Composable
private fun NearbyStartActions(
    state: HuddleUiState,
    onEvent: (HuddleUiEvent) -> Unit,
    hasPeople: Boolean,
) {
    val nearby = state.nearby ?: return
    if (state.nearby.activity?.phase == NearbyActivityPhase.CANVAS) {
        HuddleAction(
            text = stringResource(Res.string.session_return),
            onClick = { onEvent(HuddleUiEvent.OpenCanvas) },
            modifier = Modifier.widthIn(max = 280.dp).fillMaxWidth().testTag("nearby-return-huddle"),
            enabled = !state.isWorking,
        )
        TextButton(
            onClick = { onEvent(HuddleUiEvent.Leave) },
            enabled = !state.isWorking,
            modifier = Modifier.huddlePointer(!state.isWorking).testTag("nearby-leave-huddle"),
        ) { Text(stringResource(Res.string.canvas_leave), color = HuddleStyle.colors.muted) }
        return
    }
    if (state.canCreateHuddle) {
        HuddleAction(
            text = stringResource(Res.string.nearby_create_huddle),
            onClick = { onEvent(HuddleUiEvent.CreateHuddle) },
            modifier = Modifier.widthIn(max = 280.dp).fillMaxWidth().testTag("nearby-create-huddle"),
            enabled = !state.isWorking,
            loading = state.isWorking,
        )
    } else if (!nearby.isSupported) {
        Text(
            stringResource(Res.string.nearby_unavailable),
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
    NearbyDiscoveryIndicator(nearby.discoveryStatus(), onEvent, !state.isWorking)
    NearbySecondaryActions(state, onEvent)
}

/** Quiet activity feedback stays beside the home invitation rather than becoming a connection badge. */
@Composable
internal fun NearbyDiscoveryIndicator(
    status: NearbyDiscoveryStatus,
    onEvent: (HuddleUiEvent) -> Unit,
    enabled: Boolean,
    modifier: Modifier = Modifier,
) {
    val label =
        when (status) {
            NearbyDiscoveryStatus.SEARCHING -> Res.string.nearby_searching
            NearbyDiscoveryStatus.PAUSED -> Res.string.nearby_discovery_paused
            NearbyDiscoveryStatus.HIDDEN -> return
        }
    Row(
        modifier.padding(top = 16.dp).testTag("nearby-discovery-status").semantics { liveRegion = LiveRegionMode.Polite },
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (status == NearbyDiscoveryStatus.SEARCHING) {
            CircularProgressIndicator(
                modifier = Modifier.size(14.dp).testTag("nearby-searching-indicator"),
                color = HuddleStyle.colors.muted,
                strokeWidth = 1.5.dp,
            )
        }
        Text(stringResource(label), color = HuddleStyle.colors.muted, style = MaterialTheme.typography.labelMedium)
        if (status == NearbyDiscoveryStatus.PAUSED) {
            TextButton(
                onClick = { onEvent(HuddleUiEvent.StartDiscovery) },
                enabled = enabled,
                modifier = Modifier.huddlePointer(enabled).testTag("nearby-start-searching"),
            ) {
                Text(
                    stringResource(Res.string.nearby_start_searching),
                    color = HuddleStyle.colors.ink,
                )
            }
        }
    }
}

@Composable
private fun NearbySecondaryActions(
    state: HuddleUiState,
    onEvent: (HuddleUiEvent) -> Unit,
) {
    if (state.isWaitingStudio && state.isStudioHost) {
        TextButton(
            onClick = { onEvent(HuddleUiEvent.CancelWaitingHuddle) },
            enabled = !state.isWorking,
            modifier = Modifier.huddlePointer(!state.isWorking).testTag("nearby-cancel-huddle"),
        ) {
            Text(stringResource(Res.string.nearby_cancel_huddle), color = HuddleStyle.colors.muted)
        }
    }
    if (!state.canCreateHuddle && !state.isWaitingStudio) {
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
}

private fun LazyGridScope.nearbyHistory(
    state: HuddleUiState,
    onEvent: (HuddleUiEvent) -> Unit,
    wallet: Boolean,
    textScale: Float,
) {
    item(key = "history-heading", span = { GridItemSpan(maxLineSpan) }) {
        NearbyHistoryHeading(state)
    }
    if (wallet) {
        nearbyHistoryWallet(state, onEvent, textScale)
    } else {
        nearbySavedCanvases(state, onEvent)
        nearbyLegacyHistory(state, onEvent)
    }
    item(key = "history-footer", span = { GridItemSpan(maxLineSpan) }) { Spacer(Modifier.height(48.dp)) }
}

private fun LazyGridScope.nearbySavedCanvases(
    state: HuddleUiState,
    onEvent: (HuddleUiEvent) -> Unit,
) {
    items(state.savedCanvases, key = { "canvas-${it.id}" }) { saved ->
        CanvasSavedWorkCard(
            saved,
            onOpen = { onEvent(HuddleUiEvent.SavedCanvasSelected(saved.id)) },
            enabled = !state.isWorking && !state.isWaitingStudio,
        )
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
}

private fun LazyGridScope.nearbyLegacyHistory(
    state: HuddleUiState,
    onEvent: (HuddleUiEvent) -> Unit,
) {
    items(
        state.history.filterNot { legacy ->
            state.savedCanvases.any { it.id == legacy.id }
        },
        key = { "history-${it.id}" },
    ) { history ->
        OrbitalHistoryCard(
            history,
            onOpen = { onEvent(HuddleUiEvent.HistorySelected(history.id)) },
            enabled = !state.isWorking && !state.isWaitingStudio,
        )
    }
    if (state.hasMoreHistory) {
        item(key = "history-more", span = { GridItemSpan(maxLineSpan) }) {
            TextButton(
                onClick = {
                    onEvent(HuddleUiEvent.LoadMoreHistory)
                },
                enabled = !state.isLoadingHistory,
                modifier = Modifier.huddlePointer(!state.isLoadingHistory),
            ) {
                Text(stringResource(Res.string.orbital_history_more))
            }
        }
    }
}

@Composable
private fun NearbyHistoryHeading(
    state: HuddleUiState,
) {
    Column(Modifier.fillMaxWidth().padding(top = 36.dp, bottom = 8.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text(stringResource(Res.string.orbital_past_huddles), style = MaterialTheme.typography.titleLarge)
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

/** A radio/profile connection never silently grants access to the shared activity. */
@Composable
internal fun OrbitalPeerInvitation(
    state: HuddleUiState,
    onEvent: (HuddleUiEvent) -> Unit,
) {
    val invitation = state.nearby?.invitation ?: return
    androidx.compose.runtime.LaunchedEffect(invitation.id) {
        com.kotlinfoundation.koko.data.repository.NearbySessionTrace.invitation("dialog_composed", invitation.id)
    }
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
            HuddleAction(
                stringResource(Res.string.nearby_join_activity),
                {
                    onEvent(HuddleUiEvent.PeerInvitationAccepted(invitation.id))
                },
                enabled = !state.isWorking,
            )
        },
        dismissButton = {
            TextButton(
                onClick = {
                    onEvent(HuddleUiEvent.PeerInvitationDeclined(invitation.id))
                },
                modifier = Modifier.huddlePointer(),
            ) { Text(stringResource(Res.string.nearby_not_now)) }
        },
        containerColor = HuddleStyle.colors.paper,
    )
}
