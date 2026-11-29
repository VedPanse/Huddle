package com.kotlinfoundation.koko.presentation.screens.huddlegroup

import com.kotlinfoundation.koko.domain.model.CanvasSavedWorkSummary
import com.kotlinfoundation.koko.domain.model.PeerProfile

/** Current chosen identities and paged archives; no endpoint or admission credentials are stored. */
data class HuddleGroupUiState(
    val people: List<PeerProfile> = emptyList(),
    val history: List<CanvasSavedWorkSummary> = emptyList(),
    val isLoading: Boolean = false,
    val isLoadingMore: Boolean = false,
    val canLoadMore: Boolean = false,
    val isStarting: Boolean = false,
    val canStart: Boolean = false,
    val error: String? = null,
) {
    internal val isIdle: Boolean get() = !isStarting && !isLoading
    internal val canRequestHistory: Boolean get() = isIdle && !isLoadingMore
    internal val canLoadHistoryPage: Boolean get() = canLoadMore && canRequestHistory
    internal val showUnavailableSelection: Boolean get() = people.size > 1 && !canStart && isIdle && error == null
}

sealed interface HuddleGroupUiEvent {
    data object StartNew : HuddleGroupUiEvent

    data class Restart(
        val id: String,
    ) : HuddleGroupUiEvent

    data object LoadMore : HuddleGroupUiEvent

    data object Retry : HuddleGroupUiEvent

    data object Back : HuddleGroupUiEvent
}
