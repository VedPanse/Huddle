package com.kotlinfoundation.koko.presentation.canvas

import com.kotlinfoundation.koko.presentation.components.canvas.CanvasEditorController

/** Independent workflows release only their own pause; recovery cannot unfreeze an outstanding handoff or review. */
internal class CanvasInputGate(
    private val editor: CanvasEditorController,
    private val onHandoffStarted: () -> Unit,
) {
    private var offlinePaused = false
    private var handoffPaused = false
    private var recoveryPaused = false

    fun recovery(paused: Boolean) {
        recoveryPaused = paused
        update()
    }

    fun offline(paused: Boolean) {
        offlinePaused = paused
        update()
    }

    fun handoff(paused: Boolean) {
        if (paused && !handoffPaused) onHandoffStarted()
        handoffPaused = paused
        update()
    }

    private fun update() {
        val paused = offlinePaused || handoffPaused || recoveryPaused
        if (editor.uiState.value.inputPaused != paused) editor.pauseInput(paused)
    }
}
