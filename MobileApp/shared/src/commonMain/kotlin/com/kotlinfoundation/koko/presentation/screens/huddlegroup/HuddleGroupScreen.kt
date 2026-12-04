package com.kotlinfoundation.koko.presentation.screens.huddlegroup

import androidx.compose.foundation.background
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Arrangement
import com.kotlinfoundation.koko.presentation.components.huddle.HuddleGlassBackdrop
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyGridScope
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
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
import androidx.compose.ui.unit.dp

/** A group's paged local history; admission, archive loading and navigation stay with the owner. */
@Composable
fun HuddleGroupScreen(
    uiState: HuddleGroupUiState,
    onUiEvent: (HuddleGroupUiEvent) -> Unit,
    modifier: Modifier = Modifier,
) {
    val focusRequester = remember { FocusRequester() }
    LaunchedEffect(focusRequester) { focusRequester.requestFocus() }
    HuddleGlassBackdrop(
        modifier =
            modifier
                .fillMaxSize()
                .testTag("huddle-group-page")
                .safeDrawingPadding()
                .onPreviewKeyEvent { event ->
                    if (event.key == Key.Escape && event.type == KeyEventType.KeyDown && !uiState.isStarting) {
                        onUiEvent(HuddleGroupUiEvent.Back)
                        true
                    } else {
                        false
                    }
                }.focusRequester(focusRequester)
                .focusable(),
        background = Modifier.background(Color.Black),
        alignment = Alignment.TopCenter,
    ) {
        HuddleGroupHistoryGrid(uiState, onUiEvent)
    }
}

@Composable
private fun HuddleGroupHistoryGrid(
    uiState: HuddleGroupUiState,
    onUiEvent: (HuddleGroupUiEvent) -> Unit,
) {
    LazyVerticalGrid(
        columns = GridCells.Adaptive(280.dp),
        modifier = Modifier.widthIn(max = 1100.dp).fillMaxSize(),
        contentPadding = PaddingValues(start = 24.dp, end = 24.dp, top = 16.dp, bottom = 32.dp),
        horizontalArrangement = Arrangement.spacedBy(20.dp),
        verticalArrangement = Arrangement.spacedBy(20.dp),
    ) {
        item(key = "group-header", span = { GridItemSpan(maxLineSpan) }) {
            HuddleGroupHeader(uiState, onUiEvent)
        }
        huddleGroupHistoryStatus(uiState, onUiEvent)
        items(uiState.history, key = { it.id }) { work ->
            HuddleGroupHistoryCard(
                work = work,
                enabled = uiState.canStart && !uiState.isStarting,
                onRestart = { onUiEvent(HuddleGroupUiEvent.Restart(work.id)) },
                modifier = Modifier.fillMaxWidth(),
            )
        }
        if (uiState.canLoadMore || uiState.isLoadingMore) {
            item(key = "group-more", span = { GridItemSpan(maxLineSpan) }) {
                HuddleGroupMore(
                    loading = uiState.isLoadingMore,
                    enabled = uiState.canRequestHistory,
                    onLoadMore = { onUiEvent(HuddleGroupUiEvent.LoadMore) },
                )
            }
        }
    }
}

private fun LazyGridScope.huddleGroupHistoryStatus(
    uiState: HuddleGroupUiState,
    onUiEvent: (HuddleGroupUiEvent) -> Unit,
) {
    uiState.error?.let { error ->
        item(key = "group-error", span = { GridItemSpan(maxLineSpan) }) {
            HuddleGroupError(
                error,
                enabled = uiState.canRequestHistory,
                onRetry = { onUiEvent(HuddleGroupUiEvent.Retry) },
            )
        }
    }
    item(key = "group-history-heading", span = { GridItemSpan(maxLineSpan) }) {
        HuddleGroupHistoryHeading()
    }
    if (uiState.isLoading) {
        item(key = "group-loading", span = { GridItemSpan(maxLineSpan) }) { HuddleGroupLoading() }
    }
    if (uiState.history.isEmpty() && !uiState.isLoading && uiState.error == null) {
        item(key = "group-empty", span = { GridItemSpan(maxLineSpan) }) { HuddleGroupEmpty() }
    }
}
