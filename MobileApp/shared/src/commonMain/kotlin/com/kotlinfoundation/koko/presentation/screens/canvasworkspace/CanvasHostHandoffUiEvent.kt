package com.kotlinfoundation.koko.presentation.screens.canvasworkspace

/** Intent only; the nearby repository validates the current role, proposal and admission on every action. */
sealed interface CanvasHostHandoffUiEvent {
    data class Request(
        val profileId: String,
    ) : CanvasHostHandoffUiEvent

    data class Accept(
        val proposalId: String,
    ) : CanvasHostHandoffUiEvent

    data class Reject(
        val proposalId: String,
    ) : CanvasHostHandoffUiEvent

    data class Cancel(
        val proposalId: String,
    ) : CanvasHostHandoffUiEvent

    data class Commit(
        val proposalId: String,
    ) : CanvasHostHandoffUiEvent
}
