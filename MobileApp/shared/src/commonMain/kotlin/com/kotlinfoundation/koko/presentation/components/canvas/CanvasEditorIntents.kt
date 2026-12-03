package com.kotlinfoundation.koko.presentation.components.canvas

import com.benasher44.uuid.uuid4
import com.kotlinfoundation.koko.domain.model.canvas.CanvasCommand
import com.kotlinfoundation.koko.domain.model.canvas.CanvasIntentRejection
import com.kotlinfoundation.koko.domain.model.canvas.CanvasLimits
import com.kotlinfoundation.koko.presentation.screens.canvasworkspace.CanvasWorkspaceUiState

/** Keeps bounded emission identity independently of desired values, including repeated identical edits and deletions. */
internal class CanvasEditorIntents {
    private val latest = linkedMapOf<String, String>()

    fun begin(
        command: CanvasCommand,
        state: CanvasWorkspaceUiState,
    ): String? {
        reconcile(state)
        val ids =
            when (command) {
                is CanvasCommand.Add -> listOf(command.element.id)
                is CanvasCommand.Update -> listOf(command.elementId)
                is CanvasCommand.Delete -> listOf(command.elementId)
                is CanvasCommand.Transform -> command.targets.map { it.elementId }
                else -> emptyList()
            }
        if (ids.isEmpty()) return null
        val token = uuid4().toString()
        ids.forEach { latest[it] = token }
        while (latest.size > CanvasLimits.MAX_ELEMENTS) latest.remove(latest.keys.first())
        return token
    }

    fun reconcile(state: CanvasWorkspaceUiState) {
        latest.keys.retainAll(state.optimistic.keys)
    }

    fun reject(
        state: CanvasWorkspaceUiState,
        rejection: CanvasIntentRejection,
    ): CanvasWorkspaceUiState {
        val sameContext = state.document.id == rejection.documentId && state.document.generation == rejection.generation
        val ids = if (sameContext) latest.filterValues { it == rejection.intentId }.keys.toSet() else emptySet()
        if (ids.isEmpty()) return state
        ids.forEach(latest::remove)
        return state.copy(error = rejection.message, optimistic = state.optimistic - ids, photoPreview = null)
    }
}
