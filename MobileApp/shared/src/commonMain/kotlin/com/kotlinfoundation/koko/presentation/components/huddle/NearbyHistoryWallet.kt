package com.kotlinfoundation.koko.presentation.components.huddle

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyGridScope
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.layout
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.dp
import com.kotlinfoundation.koko.generated.resources.Res
import com.kotlinfoundation.koko.generated.resources.canvas_saved_more
import com.kotlinfoundation.koko.generated.resources.orbital_history_more
import com.kotlinfoundation.koko.presentation.screens.huddle.HuddleUiEvent
import com.kotlinfoundation.koko.presentation.screens.huddle.HuddleUiState
import org.jetbrains.compose.resources.StringResource
import org.jetbrains.compose.resources.stringResource

/** Each lazy row reveals a readable tab; the following cover occludes the rest of its predecessor. */
internal fun LazyGridScope.nearbyHistoryWallet(
    state: HuddleUiState,
    onEvent: (HuddleUiEvent) -> Unit,
    textScale: Float,
) {
    val savedIds = state.savedCanvases.map { it.id }.toSet()
    val legacy = state.history.filterNot { it.id in savedIds }
    val enabled = !state.isWorking && !state.isWaitingStudio
    items(state.savedCanvases, key = { "canvas-${it.id}" }) { work ->
        CanvasSavedWorkCard(
            work,
            onOpen = { onEvent(HuddleUiEvent.SavedCanvasSelected(work.id)) },
            enabled = enabled,
            modifier = Modifier.walletHistoryReveal(legacy.isEmpty() && work.id == state.savedCanvases.last().id, textScale),
            wallet = true,
        )
    }
    items(legacy, key = { "history-${it.id}" }) { history ->
        OrbitalHistoryCard(
            history,
            onOpen = { onEvent(HuddleUiEvent.HistorySelected(history.id)) },
            enabled = enabled,
            modifier = Modifier.walletHistoryReveal(history.id == legacy.last().id, textScale),
            wallet = true,
        )
    }
    if (state.hasMoreCanvases) {
        historyPageAction("canvas-more", Res.string.canvas_saved_more, !state.isWorking) {
            onEvent(HuddleUiEvent.LoadMoreCanvases)
        }
    }
    if (state.hasMoreHistory) {
        historyPageAction("history-more", Res.string.orbital_history_more, !state.isLoadingHistory) {
            onEvent(HuddleUiEvent.LoadMoreHistory)
        }
    }
}

/** Keep lazy scrolling and hit testing tied to the exposed tab, rather than a negative spacer. */
private fun Modifier.walletHistoryReveal(
    last: Boolean,
    textScale: Float,
): Modifier =
    if (last) {
        this
    } else {
        layout { measurable, constraints ->
            val cover = measurable.measure(constraints.copy(minHeight = 0, maxHeight = Constraints.Infinity))
            val reveal = (76.dp * textScale).roundToPx().coerceAtMost(cover.height)
            layout(cover.width, reveal) { cover.placeRelative(0, 0) }
        }
    }

internal fun LazyGridScope.historyPageAction(
    key: String,
    label: StringResource,
    enabled: Boolean,
    onClick: () -> Unit,
) {
    item(key = key, span = { GridItemSpan(maxLineSpan) }) {
        Box {
            TextButton(
                onClick = onClick,
                enabled = enabled,
                modifier = Modifier.huddlePointer(enabled),
                contentPadding = PaddingValues(horizontal = 12.dp),
            ) { Text(stringResource(label)) }
        }
    }
}
