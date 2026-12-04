package com.kotlinfoundation.koko.presentation.screens.huddle

import com.kotlinfoundation.koko.data.repository.CanvasStorageRepository
import com.kotlinfoundation.koko.data.repository.HuddleHistoryRepository
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/** Collects the requested page of local work without coupling navigation to storage flows. */
internal class HuddleSavedWorkObserver(
    private val scope: CoroutineScope,
    private val input: MutableStateFlow<HuddleUiState>,
    private val historyLimit: MutableStateFlow<Int>,
    private val canvasLimit: MutableStateFlow<Int>,
    private val showError: (Throwable) -> Unit,
) {
    @OptIn(ExperimentalCoroutinesApi::class)
    fun observeSavedHuddles(history: HuddleHistoryRepository) {
        input.update { it.copy(isLoadingHistory = true) }
        scope.launch {
            historyLimit
                .flatMapLatest { limit ->
                    history.observeHistory(limit + 1).map { saved -> saved to limit }
                }.catch { error ->
                    showError(error)
                    input.update { it.copy(isLoadingHistory = false) }
                }.collect { (saved, limit) ->
                    input.update { it.copy(history = saved.take(limit), hasMoreHistory = saved.size > limit, isLoadingHistory = false) }
                }
        }
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    fun observeCanvases(storage: CanvasStorageRepository) {
        scope.launch {
            canvasLimit
                .flatMapLatest { limit -> storage.observeSaved(limit + 1).map { saved -> saved to limit } }
                .catch { showError(it) }
                .collect { (saved, limit) ->
                    input.update { it.copy(savedCanvases = saved.take(limit), hasMoreCanvases = saved.size > limit) }
                }
        }
    }
}
