package com.kotlinfoundation.koko.presentation.screens.huddle

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/** Owns the busy flag and the lifetime of one UI action. */
internal class HuddleActionRunner(
    private val scope: CoroutineScope,
    private val input: MutableStateFlow<HuddleUiState>,
    private val startingGroup: () -> Boolean,
    private val discardDraft: () -> Unit,
    private val showError: (Throwable) -> Unit,
) {
    // Navigation effects cross repository/platform boundaries; always clear busy state and rethrow cancellation.
    @Suppress("TooGenericExceptionCaught")
    fun runAction(action: suspend () -> Result<Unit>) {
        if (input.value.isWorking || startingGroup()) {
            return
        }
        discardDraft()
        input.update { it.copy(isWorking = true, actionError = null) }
        scope.launch {
            try {
                action().onFailure(showError)
            } catch (error: Exception) {
                if (error is CancellationException) throw error
                showError(error)
            } finally {
                input.update { it.copy(isWorking = false) }
            }
        }
    }
}
