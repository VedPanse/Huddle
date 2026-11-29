package com.kotlinfoundation.koko.presentation.screens.huddlegroup

import com.kotlinfoundation.koko.domain.model.CanvasSavedWorkCursor
import com.kotlinfoundation.koko.domain.model.CanvasSavedWorkPage
import com.kotlinfoundation.koko.domain.model.nearby.NearbyPeopleState
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch

/** Owns archive pagination and rejects completions from an obsolete group or request generation. */
internal class HuddleGroupHistoryPager(
    private val scope: CoroutineScope,
    private val people: StateFlow<NearbyPeopleState>,
    private val loadPage: suspend (Set<String>, CanvasSavedWorkCursor?) -> Result<CanvasSavedWorkPage>,
    private val isOpened: () -> Boolean,
    private val isStarting: () -> Boolean,
    private val memberIds: () -> Set<String>,
    private val publish: ((HuddleGroupUiState) -> HuddleGroupUiState) -> Unit,
) {
    private var cursor: CanvasSavedWorkCursor? = null
    private var request: Job? = null
    private var requestEpoch = 0L
    var loadedMembers: Set<String> = emptySet()
        private set
    val hasCursor: Boolean get() = cursor != null

    fun reset() {
        cursor = null
        loadedMembers = emptySet()
    }

    fun requestPage(reset: Boolean) {
        if (!isOpened() || isStarting()) return
        cancelRequest()
        val members = memberIds()
        if (people.value.profile == null || members.size < 2) {
            cursor = null
            loadedMembers = members
            publish { it.copy(history = emptyList(), canLoadMore = false) }
            return
        }
        val after = if (reset) null else cursor
        if (reset) cursor = null
        loadedMembers = members
        val epoch = requestEpoch
        publish {
            it.copy(
                history = if (reset) emptyList() else it.history,
                isLoading = reset,
                isLoadingMore = !reset,
                canLoadMore = !reset && it.canLoadMore,
                error = null,
            )
        }
        request = scope.launch { loadRequestedPage(members, after, epoch, reset) }
    }

    // Storage page failures are UI state; explicit cancellation is rethrown before generic error handling.
    @Suppress("TooGenericExceptionCaught")
    private suspend fun loadRequestedPage(
        members: Set<String>,
        after: CanvasSavedWorkCursor?,
        epoch: Long,
        reset: Boolean,
    ) {
        try {
            val page = loadPage(members, after).getOrThrow()
            if (epoch != requestEpoch || !isOpened() || members != memberIds()) return
            cursor = page.nextCursor
            publish {
                it.copy(
                    history = (if (reset) page.works else it.history + page.works).distinctBy { work -> work.id },
                    canLoadMore = cursor != null,
                )
            }
        } catch (error: Exception) {
            if (error is CancellationException) throw error
            if (epoch == requestEpoch && isOpened()) publish { it.copy(error = error.message ?: "Saved huddles could not be loaded.") }
        } finally {
            if (epoch == requestEpoch) publish { it.copy(isLoading = false, isLoadingMore = false) }
        }
    }

    fun cancelRequest() {
        requestEpoch++
        request?.cancel()
        request = null
        publish { it.copy(isLoading = false, isLoadingMore = false) }
    }
}
