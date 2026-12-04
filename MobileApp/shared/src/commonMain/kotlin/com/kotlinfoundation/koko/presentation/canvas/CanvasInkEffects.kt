package com.kotlinfoundation.koko.presentation.canvas

import com.kotlinfoundation.koko.data.source.nearby.CanvasInkCadence
import com.kotlinfoundation.koko.data.source.nearby.monotonicCanvasMillis
import com.kotlinfoundation.koko.domain.model.canvas.CanvasInkEmission
import com.kotlinfoundation.koko.domain.model.canvas.CanvasInkPhase
import kotlinx.coroutines.CoroutineScope

/** Retains each completed gesture's last pencil sample before the next gesture can replace it. */
internal class CanvasInkEffects(
    scope: CoroutineScope,
    send: suspend (CanvasInkEmission) -> Unit,
    nowMillis: () -> Long = monotonicCanvasMillis(),
) {
    private val cadence = CanvasInkCadence(scope, nowMillis, ::sameGesture, ::seal, send)

    fun offer(emission: CanvasInkEmission) {
        when (emission.phase) {
            CanvasInkPhase.UPDATE -> cadence.update(emission)
            CanvasInkPhase.FINISHED -> cadence.finish(emission)
            CanvasInkPhase.CANCELLED -> cadence.finish(emission, cancelled = true)
        }
    }

    fun clear() = cadence.clear()

    fun close() = cadence.close()

    private fun sameGesture(
        a: CanvasInkEmission,
        b: CanvasInkEmission,
    ): Boolean =
        a.documentId == b.documentId && a.generation == b.generation && a.gameId == b.gameId && a.turnIndex == b.turnIndex &&
            a.gestureOrdinal == b.gestureOrdinal && a.gestureId == b.gestureId

    private fun seal(
        sample: CanvasInkEmission,
        finish: CanvasInkEmission,
    ): CanvasInkEmission? =
        if (sample.element != null && sample.sequence in 1..finish.sequence) sample.copy(finishSequence = finish.sequence) else null
}
