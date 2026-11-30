package com.kotlinfoundation.koko.presentation.components.canvas

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.kotlinfoundation.koko.domain.model.canvas.CanvasConnectFour
import com.kotlinfoundation.koko.domain.model.canvas.CanvasContent
import com.kotlinfoundation.koko.domain.model.canvas.CanvasElement
import com.kotlinfoundation.koko.domain.model.canvas.CanvasMergeChange
import com.kotlinfoundation.koko.domain.model.canvas.CanvasMergeChoice
import com.kotlinfoundation.koko.domain.model.canvas.CanvasMergeConflict
import com.kotlinfoundation.koko.domain.model.canvas.CanvasMergeConflictKind
import com.kotlinfoundation.koko.domain.model.canvas.CanvasMergeDocumentConflictKind
import com.kotlinfoundation.koko.domain.model.canvas.CanvasWidget
import com.kotlinfoundation.koko.presentation.components.huddle.HuddleStyle
import com.kotlinfoundation.koko.presentation.screens.canvasworkspace.CanvasOfflineReview
import com.kotlinfoundation.koko.presentation.screens.canvasworkspace.CanvasOfflineUiEvent
import com.kotlinfoundation.koko.presentation.screens.canvasworkspace.CanvasOfflineUiState

/** Review choices remain local. Only an explicit Apply can request an authoritative atomic merge. */
@Composable
internal fun CanvasOfflineReviewContent(
    state: CanvasOfflineUiState,
    onEvent: (CanvasOfflineUiEvent) -> Unit,
) {
    val review = state.review ?: return
    val busy = state.isWorking || review.isApplying
    val enabled = state.available && state.canReview && !busy && !review.isStale
    Text(
        offlineText(CanvasOfflineCopy.ReviewTitle, review.branch.title),
        color = HuddleStyle.colors.ink,
        style = MaterialTheme.typography.titleSmall,
        maxLines = 2,
        overflow = TextOverflow.Ellipsis,
    )
    Text(
        offlineText(CanvasOfflineCopy.Selected, review.resolution.changes.size),
        color = HuddleStyle.colors.accent,
        style = MaterialTheme.typography.labelLarge,
    )
    OfflineCaption(offlineText(CanvasOfflineCopy.Unresolved, review.resolution.unresolvedConflicts.size))
    if (review.isStale) OfflineCaption(offlineText(CanvasOfflineCopy.Stale), Modifier.testTag("canvas-offline-stale"))
    if (!state.canReview) OfflineCaption(offlineText(CanvasOfflineCopy.Rejoin))
    val documentConflict = review.resolution.documentConflict
    if (documentConflict != null) {
        OfflineCaption(
            offlineText(
                when (documentConflict.kind) {
                    CanvasMergeDocumentConflictKind.GENERATION_CHANGED -> CanvasOfflineCopy.Cleared
                    CanvasMergeDocumentConflictKind.RESOURCE_LIMIT -> CanvasOfflineCopy.Limit
                },
            ),
        )
    }
    CanvasOfflineReviewItems(review, enabled && review.plan.documentConflict == null, onEvent)
    CanvasOfflineReviewActions(state, onEvent)
}

@Composable
private fun CanvasOfflineReviewActions(
    state: CanvasOfflineUiState,
    onEvent: (CanvasOfflineUiEvent) -> Unit,
) {
    val review = state.review ?: return
    val busy = state.isWorking || review.isApplying
    val canApply = state.available && state.canReview && !busy && !review.isStale && review.resolution.canApply
    if (review.resolution.canApply && !review.resolution.hasChanges) OfflineCaption(offlineText(CanvasOfflineCopy.NoChanges))
    CanvasButton(
        offlineText(if (review.resolution.hasChanges) CanvasOfflineCopy.Apply else CanvasOfflineCopy.FinishReview),
        { onEvent(CanvasOfflineUiEvent.Apply) },
        Modifier.fillMaxWidth().testTag("canvas-offline-apply"),
        enabled = canApply,
        strong = canApply,
    )
    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        CanvasButton(
            offlineText(CanvasOfflineCopy.Refresh),
            { onEvent(CanvasOfflineUiEvent.Refresh) },
            Modifier.testTag("canvas-offline-refresh"),
            enabled = state.available && state.canReview && !busy,
        )
        CanvasButton(
            offlineText(CanvasOfflineCopy.Dismiss),
            { onEvent(CanvasOfflineUiEvent.DismissReview) },
            Modifier.testTag("canvas-offline-dismiss"),
            enabled = !busy,
        )
    }
}

private data class OfflineReviewItem(
    val elementId: String,
    val change: CanvasMergeChange?,
    val conflict: CanvasMergeConflict?,
)

private data class OfflineReviewSnapshots(
    val shared: CanvasElement?,
    val local: CanvasElement?,
    val base: CanvasElement?,
)

@Composable
private fun CanvasOfflineReviewItems(
    review: CanvasOfflineReview,
    enabled: Boolean,
    onEvent: (CanvasOfflineUiEvent) -> Unit,
) {
    val items =
        remember(review.plan) {
            review.plan.conflicts.map { OfflineReviewItem(it.elementId, it.localChange, it) } +
                review.plan.automaticChanges.map { OfflineReviewItem(it.elementId, it, null) }
        }
    val shared =
        remember(review.plan) {
            review.plan.remote.elements
                .associateBy { it.id }
        }
    val local =
        remember(review.plan) {
            review.plan.local.elements
                .associateBy { it.id }
        }
    val base =
        remember(review.plan) {
            review.plan.base.elements
                .associateBy { it.id }
        }
    var page by remember(review.plan) { mutableIntStateOf(0) }
    if (items.isEmpty()) return
    val lastPage = (items.lastIndex / OFFLINE_REVIEW_PAGE_SIZE).coerceAtLeast(0)
    val currentPage = page.coerceIn(0, lastPage)
    val start = currentPage * OFFLINE_REVIEW_PAGE_SIZE
    val end = (start + OFFLINE_REVIEW_PAGE_SIZE).coerceAtMost(items.size)
    OfflineCaption(offlineText(CanvasOfflineCopy.Page, start + 1, end, items.size))
    items.subList(start, end).forEach { item ->
        key(item.elementId) {
            val snapshots = OfflineReviewSnapshots(shared[item.elementId], local[item.elementId], base[item.elementId])
            CanvasOfflineReviewItem(item, snapshots, review, enabled, onEvent)
        }
    }
    if (lastPage > 0) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            CanvasButton(
                offlineText(CanvasOfflineCopy.Previous),
                { page-- },
                Modifier.testTag("canvas-offline-previous"),
                enabled = currentPage > 0,
            )
            CanvasButton(
                offlineText(CanvasOfflineCopy.Next),
                { page++ },
                Modifier.testTag("canvas-offline-next"),
                enabled = currentPage < lastPage,
            )
        }
    }
}

@Composable
private fun CanvasOfflineReviewItem(
    item: OfflineReviewItem,
    snapshots: OfflineReviewSnapshots,
    review: CanvasOfflineReview,
    enabled: Boolean,
    onEvent: (CanvasOfflineUiEvent) -> Unit,
) {
    val title = offlineElementTitle(snapshots.local ?: snapshots.shared ?: snapshots.base)
    CanvasCard(Modifier.fillMaxWidth().testTag("canvas-offline-change-${item.elementId}")) {
        Text(title, color = HuddleStyle.colors.ink, style = MaterialTheme.typography.labelLarge, maxLines = 2)
        OfflineCaption(offlineText(item.conflict?.kind?.copy() ?: requireNotNull(item.change).copy()))
        if (item.conflict != null) {
            OfflineCaption(offlineText(CanvasOfflineCopy.SharedValue, offlineElementValue(snapshots.shared)))
            OfflineCaption(offlineText(CanvasOfflineCopy.LocalValue, offlineElementValue(snapshots.local)))
            if (review.choices[item.elementId] == null) OfflineCaption(offlineText(CanvasOfflineCopy.ChooseHint))
        }
        CanvasOfflineChoiceRow(item, review, enabled, onEvent)
    }
}

@Composable
private fun CanvasOfflineChoiceRow(
    item: OfflineReviewItem,
    review: CanvasOfflineReview,
    enabled: Boolean,
    onEvent: (CanvasOfflineUiEvent) -> Unit,
) {
    val choice = review.choices[item.elementId] ?: if (item.conflict == null) CanvasMergeChoice.USE_LOCAL else null
    FlowRow(horizontalArrangement = Arrangement.spacedBy(4.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        CanvasButton(
            offlineText(CanvasOfflineCopy.KeepShared),
            { onEvent(CanvasOfflineUiEvent.Choose(item.elementId, CanvasMergeChoice.KEEP_REMOTE)) },
            Modifier.testTag("canvas-offline-keep-${item.elementId}"),
            enabled = enabled,
            selected = choice == CanvasMergeChoice.KEEP_REMOTE,
        )
        CanvasButton(
            offlineText(CanvasOfflineCopy.UseCopy),
            { onEvent(CanvasOfflineUiEvent.Choose(item.elementId, CanvasMergeChoice.USE_LOCAL)) },
            Modifier.testTag("canvas-offline-use-${item.elementId}"),
            enabled = enabled && item.conflict?.canUseLocal != false,
            selected = choice == CanvasMergeChoice.USE_LOCAL,
        )
    }
}

@Composable
private fun offlineElementTitle(element: CanvasElement?): String =
    when (val content = element?.content) {
        is CanvasContent.Note -> {
            canvasText(CanvasCopy.Note)
        }

        is CanvasContent.Text -> {
            canvasText(CanvasCopy.Text)
        }

        is CanvasContent.Ink -> {
            canvasText(CanvasCopy.Draw)
        }

        is CanvasContent.Photo -> {
            canvasText(CanvasCopy.Photo)
        }

        is CanvasContent.FileCard -> {
            content.name
        }

        is CanvasContent.Shape -> {
            canvasText(CanvasCopy.Shapes)
        }

        is CanvasContent.Frame -> {
            content.title.ifBlank { canvasText(CanvasCopy.Frame) }
        }

        is CanvasContent.Widget -> {
            canvasText(content.widget.copy())
        }

        is CanvasContent.Activity -> {
            canvasText(CanvasCopy.DrawGuess)
        }

        null -> {
            offlineText(CanvasOfflineCopy.NewObject)
        }
    }

private fun CanvasWidget.copy(): CanvasCopy =
    when (this) {
        is CanvasWidget.Vote -> CanvasCopy.Vote
        is CanvasWidget.Timer -> CanvasCopy.Timer
        is CanvasWidget.Dice -> CanvasCopy.Dice
        is CanvasWidget.Sticker -> CanvasCopy.Sticker
        is CanvasConnectFour -> CanvasCopy.ConnectFour
    }

@Composable
private fun offlineElementValue(element: CanvasElement?): String {
    val text =
        when (val content = element?.content) {
            is CanvasContent.Note -> content.text
            is CanvasContent.Text -> content.text
            is CanvasContent.Frame -> content.title
            null -> offlineText(CanvasOfflineCopy.Removed)
            else -> offlineElementTitle(element)
        }
    return text.ifBlank { offlineElementTitle(element) }.take(OFFLINE_VALUE_LIMIT)
}

private fun CanvasMergeChange.copy(): CanvasOfflineCopy =
    when (this) {
        is CanvasMergeChange.Add -> CanvasOfflineCopy.AddChange
        is CanvasMergeChange.Update -> CanvasOfflineCopy.EditChange
        is CanvasMergeChange.Delete -> CanvasOfflineCopy.DeleteChange
        is CanvasMergeChange.Restore -> CanvasOfflineCopy.RestoreChange
    }

private fun CanvasMergeConflictKind.copy(): CanvasOfflineCopy =
    when (this) {
        CanvasMergeConflictKind.ADD_ADD -> CanvasOfflineCopy.ConflictAdd
        CanvasMergeConflictKind.EDIT_EDIT -> CanvasOfflineCopy.ConflictEdit
        CanvasMergeConflictKind.EDIT_DELETE -> CanvasOfflineCopy.ConflictDeleted
        CanvasMergeConflictKind.DELETE_EDIT -> CanvasOfflineCopy.ConflictDeleteEdit
        CanvasMergeConflictKind.REMOTE_REVISION -> CanvasOfflineCopy.ConflictRevision
        CanvasMergeConflictKind.UNSUPPORTED_CONTENT -> CanvasOfflineCopy.ConflictProtected
    }

private const val OFFLINE_REVIEW_PAGE_SIZE = 4
private const val OFFLINE_VALUE_LIMIT = 120
