package com.kotlinfoundation.koko.presentation.components.canvas

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.kotlinfoundation.koko.domain.model.SavedWorkLimits
import com.kotlinfoundation.koko.presentation.components.huddle.HuddlePalette
import com.kotlinfoundation.koko.presentation.components.huddle.HuddleStyle
import com.kotlinfoundation.koko.presentation.components.huddle.huddlePointer
import com.kotlinfoundation.koko.presentation.screens.canvasworkspace.CanvasOfflineUiEvent
import com.kotlinfoundation.koko.presentation.screens.canvasworkspace.CanvasOfflineUiState

/** Private-copy controls emit typed intents; lineage, persistence and host acceptance stay in the runtime. */
@Composable
internal fun CanvasOfflinePanel(
    state: CanvasOfflineUiState,
    onEvent: (CanvasOfflineUiEvent) -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(modifier.fillMaxWidth().testTag("canvas-offline-panel"), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        if (state.error != null) {
            Text(
                state.error,
                color = HuddlePalette.coral,
                style = MaterialTheme.typography.bodySmall,
                modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite }.testTag("canvas-offline-error"),
            )
            if (state.review == null) {
                CanvasButton(
                    offlineText(CanvasOfflineCopy.Refresh),
                    { onEvent(CanvasOfflineUiEvent.Refresh) },
                    Modifier.fillMaxWidth().testTag("canvas-offline-refresh"),
                    enabled = state.available && !state.isWorking,
                )
            }
        }
        if (state.isWorking || state.review?.isApplying == true) {
            LinearProgressIndicator(Modifier.fillMaxWidth(), color = HuddleStyle.colors.accent, trackColor = HuddleStyle.colors.line)
            OfflineCaption(offlineText(if (state.review?.isApplying == true) CanvasOfflineCopy.Applying else CanvasOfflineCopy.Working))
        }
        if (state.review != null) {
            CanvasOfflineReviewContent(state, onEvent)
        } else {
            OfflineCaption(offlineText(CanvasOfflineCopy.Intro))
            CanvasOfflineCurrentCopy(state, onEvent)
            if (state.currentBranch == null) CanvasOfflineCreateCopy(state, onEvent)
            CanvasOfflinePendingCopies(state, onEvent)
        }
    }
}

@Composable
private fun CanvasOfflineCreateCopy(
    state: CanvasOfflineUiState,
    onEvent: (CanvasOfflineUiEvent) -> Unit,
) {
    val defaultTitle = offlineText(CanvasOfflineCopy.DefaultName)
    var title by remember(defaultTitle) { mutableStateOf(defaultTitle) }
    val trimmed = title.trim()
    val valid = trimmed.isNotEmpty() && trimmed.length <= SavedWorkLimits.MAX_TITLE_LENGTH && trimmed.none { it < ' ' }
    val enabled = state.available && state.canCreate && !state.isWorking
    OutlinedTextField(
        value = title,
        onValueChange = { title = it },
        label = { Text(offlineText(CanvasOfflineCopy.CopyName)) },
        modifier = Modifier.fillMaxWidth().huddlePointer(enabled).testTag("canvas-offline-copy-title"),
        enabled = enabled,
        singleLine = true,
        shape = HuddleStyle.actionShape,
        textStyle = MaterialTheme.typography.bodyMedium,
        colors =
            OutlinedTextFieldDefaults.colors(
                focusedTextColor = HuddleStyle.colors.ink,
                unfocusedTextColor = HuddleStyle.colors.ink,
                cursorColor = HuddleStyle.colors.accent,
                focusedBorderColor = HuddleStyle.colors.accent,
                unfocusedBorderColor = HuddleStyle.colors.line,
                focusedLabelColor = HuddleStyle.colors.accent,
                unfocusedLabelColor = HuddleStyle.colors.muted,
            ),
    )
    CanvasButton(
        offlineText(CanvasOfflineCopy.Create),
        { onEvent(CanvasOfflineUiEvent.CreateCopy(trimmed)) },
        Modifier.fillMaxWidth().testTag("canvas-offline-create"),
        enabled = enabled && valid,
        strong = enabled && valid,
    )
}

@Composable
private fun CanvasOfflineCurrentCopy(
    state: CanvasOfflineUiState,
    onEvent: (CanvasOfflineUiEvent) -> Unit,
) {
    val branch = state.currentBranch ?: return
    CanvasCard(Modifier.fillMaxWidth().testTag("canvas-offline-current")) {
        OfflineCaption(offlineText(CanvasOfflineCopy.Current))
        Text(branch.title, color = HuddleStyle.colors.ink, style = MaterialTheme.typography.titleSmall)
        OfflineCaption(offlineText(CanvasOfflineCopy.CurrentHint))
        CanvasButton(
            offlineText(CanvasOfflineCopy.Return),
            { onEvent(CanvasOfflineUiEvent.ReturnToShared) },
            Modifier.fillMaxWidth().testTag("canvas-offline-return"),
            enabled = state.available && state.canReturnToShared && !state.isWorking,
        )
    }
}

@Composable
private fun CanvasOfflinePendingCopies(
    state: CanvasOfflineUiState,
    onEvent: (CanvasOfflineUiEvent) -> Unit,
) {
    Text(offlineText(CanvasOfflineCopy.Pending), color = HuddleStyle.colors.ink, style = MaterialTheme.typography.titleSmall)
    if (state.pending.isEmpty()) {
        OfflineCaption(offlineText(CanvasOfflineCopy.Empty))
    } else {
        if (!state.canReview) OfflineCaption(offlineText(CanvasOfflineCopy.Rejoin))
        state.pending.forEach { branch ->
            CanvasCard(Modifier.fillMaxWidth()) {
                Text(
                    branch.title,
                    color = HuddleStyle.colors.ink,
                    style = MaterialTheme.typography.labelLarge,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                CanvasButton(
                    offlineText(CanvasOfflineCopy.Review),
                    { onEvent(CanvasOfflineUiEvent.Review(branch.id)) },
                    Modifier.fillMaxWidth().testTag("canvas-offline-review-${branch.id}"),
                    enabled = state.available && state.canReview && !state.isWorking,
                )
            }
        }
    }
}

@Composable
internal fun OfflineCaption(
    text: String,
    modifier: Modifier = Modifier,
) {
    Text(text, modifier, color = HuddleStyle.colors.muted, style = MaterialTheme.typography.bodySmall)
}
