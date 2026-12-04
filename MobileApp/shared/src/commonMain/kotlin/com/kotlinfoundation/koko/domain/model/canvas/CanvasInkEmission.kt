package com.kotlinfoundation.koko.domain.model.canvas

/** Disposable gesture lifecycle. None of these values grant canonical document authority. */
enum class CanvasInkPhase { UPDATE, FINISHED, CANCELLED }

/** One editor emission; the admitted transport supplies its private connection and authority scope. */
data class CanvasInkEmission(
    val documentId: String,
    val generation: Long,
    val gestureId: String,
    val gestureOrdinal: Long,
    val sequence: Long,
    val phase: CanvasInkPhase,
    val element: CanvasElement? = null,
    val gameId: String? = null,
    val turnIndex: Int? = null,
    val finishSequence: Long? = null,
)
