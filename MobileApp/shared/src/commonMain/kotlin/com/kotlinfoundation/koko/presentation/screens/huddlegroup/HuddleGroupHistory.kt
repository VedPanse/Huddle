package com.kotlinfoundation.koko.presentation.screens.huddlegroup

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.kotlinfoundation.koko.domain.model.CanvasSavedWorkSummary
import com.kotlinfoundation.koko.domain.model.canvas.CanvasDocument
import com.kotlinfoundation.koko.generated.resources.Res
import com.kotlinfoundation.koko.generated.resources.group_empty
import com.kotlinfoundation.koko.generated.resources.group_loading
import com.kotlinfoundation.koko.generated.resources.group_more
import com.kotlinfoundation.koko.generated.resources.group_restart
import com.kotlinfoundation.koko.generated.resources.group_restart_named
import com.kotlinfoundation.koko.generated.resources.group_retry
import com.kotlinfoundation.koko.presentation.components.canvas.CanvasDocumentThumbnail
import com.kotlinfoundation.koko.presentation.components.huddle.HuddleAction
import com.kotlinfoundation.koko.presentation.components.huddle.HuddleStyle
import com.kotlinfoundation.koko.presentation.components.huddle.huddlePointer
import com.kotlinfoundation.koko.util.extensions.asFormattedDate
import org.jetbrains.compose.resources.stringResource

/** Only the supplied bounded preview is rendered; full documents and assets are never fetched here. */
@Composable
internal fun HuddleGroupHistoryCard(
    work: CanvasSavedWorkSummary,
    enabled: Boolean,
    onRestart: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val restartDescription = stringResource(Res.string.group_restart_named, work.title)
    Surface(
        onClick = onRestart,
        enabled = enabled,
        modifier = modifier.huddlePointer(enabled).testTag("group-board-${work.id}"),
        color = HuddleStyle.colors.paper,
        shape = RoundedCornerShape(20.dp),
        border = BorderStroke(1.dp, HuddleStyle.colors.line),
    ) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            CanvasDocumentThumbnail(
                document = work.preview ?: CanvasDocument(),
                modifier =
                    Modifier
                        .fillMaxWidth()
                        .aspectRatio(THUMBNAIL_WIDTH_UNITS / THUMBNAIL_HEIGHT_UNITS)
                        .clip(RoundedCornerShape(12.dp)),
            )
            HuddleGroupCardMetadata(work)
            HuddleAction(
                text = stringResource(Res.string.group_restart),
                onClick = onRestart,
                modifier =
                    Modifier.fillMaxWidth().testTag("group-restart-${work.id}").semantics { contentDescription = restartDescription },
                enabled = enabled,
                primary = false,
            )
        }
    }
}

@Composable
private fun HuddleGroupCardMetadata(work: CanvasSavedWorkSummary) {
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text(
            work.title,
            style = MaterialTheme.typography.bodyLarge,
            color = HuddleStyle.colors.ink,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )
        Text(
            work.participants.joinToString(" · ") { it.name },
            style = MaterialTheme.typography.bodySmall,
            color = HuddleStyle.colors.muted,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )
        Text(
            work.updatedAtEpochMillis.asFormattedDate(),
            style = MaterialTheme.typography.labelSmall,
            color = HuddleStyle.colors.muted,
        )
    }
}

@Composable
internal fun HuddleGroupLoading() {
    Row(
        modifier = Modifier.fillMaxWidth().padding(vertical = 24.dp).semantics { liveRegion = LiveRegionMode.Polite },
        horizontalArrangement = Arrangement.spacedBy(12.dp, Alignment.CenterHorizontally),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        CircularProgressIndicator(Modifier.size(20.dp), color = HuddleStyle.colors.accent, strokeWidth = 2.dp)
        Text(stringResource(Res.string.group_loading), style = MaterialTheme.typography.bodySmall, color = HuddleStyle.colors.muted)
    }
}

@Composable
internal fun HuddleGroupEmpty() {
    Text(
        stringResource(Res.string.group_empty),
        modifier = Modifier.fillMaxWidth().padding(vertical = 36.dp),
        style = MaterialTheme.typography.bodyMedium,
        color = HuddleStyle.colors.muted,
        textAlign = TextAlign.Center,
    )
}

@Composable
internal fun HuddleGroupError(
    error: String,
    enabled: Boolean,
    onRetry: () -> Unit,
) {
    Column(
        modifier = Modifier.fillMaxWidth(),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Text(
            error,
            modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.error,
            textAlign = TextAlign.Center,
        )
        TextButton(
            onClick = onRetry,
            enabled = enabled,
            modifier = Modifier.heightIn(min = 48.dp).huddlePointer(enabled),
        ) { Text(stringResource(Res.string.group_retry)) }
    }
}

@Composable
internal fun HuddleGroupMore(
    loading: Boolean,
    enabled: Boolean,
    onLoadMore: () -> Unit,
) {
    Box(Modifier.fillMaxWidth().padding(vertical = 8.dp), contentAlignment = Alignment.Center) {
        HuddleAction(
            text = stringResource(Res.string.group_more),
            onClick = onLoadMore,
            modifier = Modifier.widthIn(max = 280.dp).fillMaxWidth(),
            enabled = enabled,
            primary = false,
            loading = loading,
        )
    }
}

private const val THUMBNAIL_WIDTH_UNITS = 4f
private const val THUMBNAIL_HEIGHT_UNITS = 3f
