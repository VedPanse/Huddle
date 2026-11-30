package com.kotlinfoundation.koko.presentation.canvas

import com.kotlinfoundation.koko.presentation.components.canvas.CanvasEditorController

/** Independent workflows release only their own pause; neither can unfreeze a committed handoff. */
internal class CanvasInputGate(
    private val editor: CanvasEditorController,
    private val onHandoffStarted: () -> Unit,
) {
    private var offlinePaused = false
    private var handoffPaused = false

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
        val paused = offlinePaused || handoffPaused
        if (editor.uiState.value.inputPaused != paused) editor.pauseInput(paused)
    }
}
