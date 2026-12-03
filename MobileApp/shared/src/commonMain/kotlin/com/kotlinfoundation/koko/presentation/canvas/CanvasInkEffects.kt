package com.kotlinfoundation.koko.presentation.canvas

import com.kotlinfoundation.koko.data.source.nearby.CanvasLatestCadence
import com.kotlinfoundation.koko.data.source.nearby.monotonicCanvasMillis
import com.kotlinfoundation.koko.domain.model.canvas.CanvasInkEmission
import com.kotlinfoundation.koko.domain.model.canvas.CanvasInkPhase
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.launch

/** One latest geometry plus metadata-only terminal fences; a following update cannot erase a fence. */
internal class CanvasInkEffects(
    scope: CoroutineScope,
    private val send: suspend (CanvasInkEmission) -> Unit,
    nowMillis: () -> Long = monotonicCanvasMillis(),
) {
    private val terminals = linkedMapOf<Stream, CanvasInkEmission>()
    private val wake = Channel<Unit>(Channel.CONFLATED)
    private var latestGestureId: String? = null
    private val updates = CanvasLatestCadence(scope, 200L, send, nowMillis)

    init {
        scope.launch {
            for (ignored in wake) {
                while (terminals.isNotEmpty()) {
                    val key = terminals.keys.first()
                    val terminal = requireNotNull(terminals.remove(key))
                    send(terminal)
                }
            }
        }
    }

    fun offer(emission: CanvasInkEmission) {
        if (emission.phase == CanvasInkPhase.UPDATE) {
            latestGestureId = emission.gestureId
            updates.offer(emission)
        } else {
            val stream = Stream(emission.documentId, emission.generation, emission.gameId, emission.turnIndex)
            // A newer terminal for this same stream fences every older ordinal as well. It carries
            // no geometry, while the single replaceable update slot belongs to the newest gesture.
            val previous = terminals[stream]
            val cancelled = previous?.gestureOrdinal == emission.gestureOrdinal && previous.phase == CanvasInkPhase.CANCELLED
            if (!cancelled && (previous == null || emission.gestureOrdinal >= previous.gestureOrdinal)) {
                terminals[stream] = emission.copy(element = null)
            }
            check(terminals.size <= MAX_TERMINAL_STREAMS) { "Too many obsolete ink contexts are waiting." }
            if (emission.phase == CanvasInkPhase.CANCELLED && latestGestureId == emission.gestureId) {
                latestGestureId = null
                updates.clear()
            }
            wake.trySend(Unit)
        }
    }

    /** A view/admission replacement drops queued work; it never cancels an already dispatched native send. */
    fun clear() {
        updates.clear()
        latestGestureId = null
        terminals.clear()
    }

    fun close() {
        clear()
        updates.close()
        wake.close()
    }

    private data class Stream(val documentId: String, val generation: Long, val gameId: String?, val turnIndex: Int?)

    private companion object {
        const val MAX_TERMINAL_STREAMS = 32
    }
}
