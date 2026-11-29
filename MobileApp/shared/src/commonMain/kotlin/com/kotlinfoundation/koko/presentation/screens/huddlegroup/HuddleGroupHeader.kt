package com.kotlinfoundation.koko.presentation.screens.huddlegroup

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.kotlinfoundation.koko.domain.model.PeerProfile
import com.kotlinfoundation.koko.generated.resources.Res
import com.kotlinfoundation.koko.generated.resources.group_back
import com.kotlinfoundation.koko.generated.resources.group_caption
import com.kotlinfoundation.koko.generated.resources.group_heading
import com.kotlinfoundation.koko.generated.resources.group_history
import com.kotlinfoundation.koko.generated.resources.group_new
import com.kotlinfoundation.koko.generated.resources.group_restart_caption
import com.kotlinfoundation.koko.generated.resources.group_starting
import com.kotlinfoundation.koko.generated.resources.group_unavailable
import com.kotlinfoundation.koko.presentation.components.huddle.HuddleAction
import com.kotlinfoundation.koko.presentation.components.huddle.HuddleStyle
import com.kotlinfoundation.koko.presentation.components.huddle.OrbitalProfilePhoto
import com.kotlinfoundation.koko.presentation.components.huddle.huddlePointer
import org.jetbrains.compose.resources.stringResource

@Composable
internal fun HuddleGroupHeader(
    uiState: HuddleGroupUiState,
    onUiEvent: (HuddleGroupUiEvent) -> Unit,
) {
    Column(
        modifier = Modifier.fillMaxWidth(),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(20.dp),
    ) {
        TextButton(
            onClick = { onUiEvent(HuddleGroupUiEvent.Back) },
            enabled = !uiState.isStarting,
            modifier = Modifier.align(Alignment.Start).heightIn(min = 48.dp).huddlePointer(!uiState.isStarting),
        ) { Text(stringResource(Res.string.group_back)) }
        Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(
                stringResource(Res.string.group_heading),
                modifier = Modifier.semantics { heading() },
                style = MaterialTheme.typography.headlineLarge,
                color = HuddleStyle.colors.ink,
                textAlign = TextAlign.Center,
            )
            Text(
                stringResource(Res.string.group_caption),
                style = MaterialTheme.typography.bodyMedium,
                color = HuddleStyle.colors.muted,
                textAlign = TextAlign.Center,
            )
        }
        HuddleGroupPeople(uiState.people)
        HuddleAction(
            text = stringResource(Res.string.group_new),
            onClick = { onUiEvent(HuddleGroupUiEvent.StartNew) },
            modifier = Modifier.widthIn(max = 320.dp).fillMaxWidth().testTag("group-new-huddle"),
            enabled = uiState.canStart && !uiState.isStarting,
            loading = uiState.isStarting,
        )
        if (uiState.showUnavailableSelection) {
            Text(
                stringResource(Res.string.group_unavailable),
                modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                style = MaterialTheme.typography.bodySmall,
                color = HuddleStyle.colors.muted,
                textAlign = TextAlign.Center,
            )
        }
        if (uiState.isStarting) {
            Text(
                stringResource(Res.string.group_starting),
                modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                style = MaterialTheme.typography.bodySmall,
                color = HuddleStyle.colors.accent,
                textAlign = TextAlign.Center,
            )
        }
    }
}

/** This rail contains only the chosen identities, with no surrounding card or connection status. */
@Composable
private fun HuddleGroupPeople(people: List<PeerProfile>) {
    LazyRow(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(20.dp, Alignment.CenterHorizontally),
    ) {
        items(people, key = { it.id }) { person ->
            Column(
                modifier = Modifier.width(88.dp).semantics(mergeDescendants = true) {},
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                OrbitalProfilePhoto(person.photoBytes, Modifier.size(64.dp), color = person.orbColor)
                Text(
                    person.displayName,
                    modifier = Modifier.fillMaxWidth(),
                    style = MaterialTheme.typography.bodySmall,
                    color = HuddleStyle.colors.ink,
                    textAlign = TextAlign.Center,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

@Composable
internal fun HuddleGroupHistoryHeading() {
    Column(Modifier.fillMaxWidth().padding(top = 16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(
            stringResource(Res.string.group_history),
            modifier = Modifier.semantics { heading() },
            style = MaterialTheme.typography.titleLarge,
            color = HuddleStyle.colors.ink,
        )
        Text(
            stringResource(Res.string.group_restart_caption),
            modifier = Modifier.widthIn(max = 680.dp),
            style = MaterialTheme.typography.bodySmall,
            color = HuddleStyle.colors.muted,
        )
    }
}
