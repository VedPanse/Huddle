package com.kotlinfoundation.koko.presentation.screens.huddle

import com.kotlinfoundation.koko.data.repository.HuddleHistoryRepository
import com.kotlinfoundation.koko.domain.model.CanvasSavedWorkKind
import com.kotlinfoundation.koko.presentation.canvas.HuddleCanvasRuntime
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update

/** Owns the local history actions while the ViewModel retains the lifecycle and effect scope. */
internal class HuddleHistoryActions(
    private val input: MutableStateFlow<HuddleUiState>,
    private val uiState: StateFlow<HuddleUiState>,
    private val historyRepository: HuddleHistoryRepository?,
    private val canvas: HuddleCanvasRuntime,
    private val historyLimit: MutableStateFlow<Int>,
    private val canvasLimit: MutableStateFlow<Int>,
    private val runAction: (suspend () -> Result<Unit>) -> Unit,
) {
    fun handle(event: HuddleUiEvent): Boolean {
        if (uiState.value.isWaitingStudio) return false
        return when (event) {
            is HuddleUiEvent.SavedCanvasSelected -> {
                openSaved(event.id)
                true
            }

            HuddleUiEvent.LoadMoreCanvases -> {
                if (input.value.hasMoreCanvases) canvasLimit.update { (it + HISTORY_PAGE_SIZE).coerceAtMost(MAX_CANVAS_PAGE_LIMIT) }
                true
            }

            HuddleUiEvent.DuplicateSavedCanvas -> {
                runAction {
                    canvas.duplicateSaved()
                    input.update { it.copy(isPrivateCanvas = true, selectedHistory = null, stage = HuddleStage.CANVAS) }
                    Result.success(Unit)
                }
                true
            }

            HuddleUiEvent.NewPrivateCanvas -> {
                runAction {
                    canvas.newPrivate()
                    input.update { it.copy(isPrivateCanvas = true, selectedHistory = null, stage = HuddleStage.CANVAS) }
                    Result.success(Unit)
                }
                true
            }

            is HuddleUiEvent.HistorySelected -> {
                historyRepository?.let { history ->
                    runAction {
                        val saved =
                            history.get(event.id).getOrElse { return@runAction Result.failure(it) }
                                ?: return@runAction Result.failure(IllegalStateException("This saved huddle is no longer available."))
                        input.update { it.copy(selectedHistory = saved, stage = HuddleStage.HISTORY) }
                        Result.success(Unit)
                    }
                }
                true
            }

            HuddleUiEvent.LoadMoreHistory -> {
                if (input.value.hasMoreHistory && !input.value.isLoadingHistory) {
                    input.update { it.copy(isLoadingHistory = true) }
                    historyLimit.update { it + HISTORY_PAGE_SIZE }
                }
                true
            }

            else -> {
                false
            }
        }
    }

    private fun openSaved(id: String) {
        runAction {
            val saved = canvas.openSaved(id)
            input.update {
                it.copy(
                    isPrivateCanvas = true,
                    selectedHistory = null,
                    stage =
                        if (saved.kind ==
                            CanvasSavedWorkKind.DRAFT
                        ) {
                            HuddleStage.CANVAS
                        } else {
                            HuddleStage.HISTORY
                        },
                )
            }
            Result.success(Unit)
        }
    }
}

private const val HISTORY_PAGE_SIZE = 20
private const val MAX_CANVAS_PAGE_LIMIT = 999
