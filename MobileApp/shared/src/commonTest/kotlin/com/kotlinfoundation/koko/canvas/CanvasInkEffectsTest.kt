package com.kotlinfoundation.koko.canvas

import com.kotlinfoundation.koko.domain.model.canvas.CanvasInkEmission
import com.kotlinfoundation.koko.domain.model.canvas.CanvasInkPhase
import com.kotlinfoundation.koko.presentation.canvas.CanvasInkEffects
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class CanvasInkEffectsTest {
    @Test
    fun `finish does not erase the final update waiting for its trailing cadence slot`() = runTest {
        val sent = mutableListOf<CanvasInkEmission>()
        val effects = CanvasInkEffects(backgroundScope, { sent += it }, { testScheduler.currentTime })
        effects.offer(emission(1, CanvasInkPhase.UPDATE))
        runCurrent()
        advanceTimeBy(50)
        effects.offer(emission(1, CanvasInkPhase.UPDATE).copy(sequence = 2))
        effects.offer(emission(1, CanvasInkPhase.FINISHED).copy(sequence = 2))
        runCurrent()
        assertEquals(listOf(CanvasInkPhase.UPDATE, CanvasInkPhase.FINISHED), sent.map { it.phase })
        advanceTimeBy(150)
        runCurrent()
        assertEquals(CanvasInkPhase.UPDATE, sent.last().phase)
        assertEquals(2L, sent.last().sequence)
    }

    @Test
    fun `a duplicate finish cannot replace an unsent cancellation fence`() = runTest {
        val sent = mutableListOf<CanvasInkEmission>()
        val effects = CanvasInkEffects(backgroundScope, { sent += it }, { testScheduler.currentTime })
        effects.offer(emission(1, CanvasInkPhase.UPDATE))
        effects.offer(emission(1, CanvasInkPhase.CANCELLED))
        effects.offer(emission(1, CanvasInkPhase.FINISHED))
        runCurrent()
        assertEquals(listOf(CanvasInkPhase.CANCELLED), sent.map { it.phase })
    }

    @Test
    fun `a following gesture cannot replace a finished terminal while native preview delivery waits`() = runTest {
        val held = CompletableDeferred<Unit>()
        val sent = mutableListOf<CanvasInkEmission>()
        val effects = CanvasInkEffects(backgroundScope, { emission ->
            sent += emission
            if (emission.phase == CanvasInkPhase.UPDATE && emission.gestureOrdinal == 1L) held.await()
        }, { testScheduler.currentTime })
        effects.offer(emission(1, CanvasInkPhase.UPDATE))
        runCurrent()
        effects.offer(emission(1, CanvasInkPhase.FINISHED))
        effects.offer(emission(2, CanvasInkPhase.UPDATE))
        runCurrent()
        assertTrue(sent.any { it.gestureOrdinal == 1L && it.phase == CanvasInkPhase.FINISHED })
        held.complete(Unit)
        advanceTimeBy(200)
        runCurrent()
        assertEquals(2L, sent.last { it.phase == CanvasInkPhase.UPDATE }.gestureOrdinal)
    }

    private fun emission(ordinal: Long, phase: CanvasInkPhase) = CanvasInkEmission("board", 0, "ink-$ordinal", ordinal, 1, phase)
}
