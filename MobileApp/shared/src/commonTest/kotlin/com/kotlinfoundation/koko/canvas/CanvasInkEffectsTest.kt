package com.kotlinfoundation.koko.canvas

import com.kotlinfoundation.koko.domain.model.canvas.CanvasBounds
import com.kotlinfoundation.koko.domain.model.canvas.CanvasContent
import com.kotlinfoundation.koko.domain.model.canvas.CanvasElement
import com.kotlinfoundation.koko.domain.model.canvas.CanvasInkEmission
import com.kotlinfoundation.koko.domain.model.canvas.CanvasInkPhase
import com.kotlinfoundation.koko.domain.model.canvas.CanvasPoint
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
    fun `eight 70ms strokes retain each final outline in order at the shared five per second budget`() =
        runTest {
            val sent = mutableListOf<Pair<Long, CanvasInkEmission>>()
            val effects = CanvasInkEffects(backgroundScope, { sent += testScheduler.currentTime to it }, { testScheduler.currentTime })
            val ordinals = (1L..8L).toList()
            for (ordinal in ordinals) {
                val stroke = emission(ordinal, CanvasInkPhase.UPDATE)
                val ink = CanvasContent.Ink(listOf(CanvasPoint(0.0, 0.0)), 0xFFFFFFFF, 2.0)
                val point = CanvasElement(stroke.gestureId, "writer", CanvasBounds(0.0, 0.0, 30.0, 30.0), ink)
                effects.offer(stroke.copy(element = point))
                advanceTimeBy(35)
                val line = point.copy(content = ink.copy(points = listOf(CanvasPoint(0.0, 0.0), CanvasPoint(1.0, 1.0))))
                effects.offer(stroke.copy(sequence = 2, element = line))
                effects.offer(stroke.copy(sequence = 3, phase = CanvasInkPhase.FINISHED))
                advanceTimeBy(35)
            }
            advanceTimeBy(2_000)
            runCurrent()
            val geometry = sent.filter { it.second.element != null }
            assertEquals(ordinals, geometry.map { it.second.gestureOrdinal }.distinct())
            val finishes = sent.filter { it.second.finishSequence != null || it.second.phase == CanvasInkPhase.FINISHED }
            assertEquals(ordinals, finishes.map { it.second.gestureOrdinal })
            assertTrue(finishes.all { (_, frame) -> frame.finishSequence == 3L && frame.sequence == 2L })
            assertTrue(geometry.zipWithNext().all { (a, b) -> b.first - a.first >= 200L })
        }

    @Test
    fun `finish does not erase the final update waiting for its trailing cadence slot`() =
        runTest {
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
    fun `a duplicate finish cannot replace an unsent cancellation fence`() =
        runTest {
            val sent = mutableListOf<CanvasInkEmission>()
            val effects = CanvasInkEffects(backgroundScope, { sent += it }, { testScheduler.currentTime })
            effects.offer(emission(1, CanvasInkPhase.UPDATE))
            effects.offer(emission(1, CanvasInkPhase.CANCELLED))
            effects.offer(emission(1, CanvasInkPhase.FINISHED))
            runCurrent()
            assertEquals(listOf(CanvasInkPhase.CANCELLED), sent.map { it.phase })
        }

    @Test
    fun `a following gesture cannot replace a finished terminal while native preview delivery waits`() =
        runTest {
            val held = CompletableDeferred<Unit>()
            val sent = mutableListOf<CanvasInkEmission>()
            val effects =
                CanvasInkEffects(backgroundScope, { emission ->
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

    private fun emission(
        ordinal: Long,
        phase: CanvasInkPhase,
    ) = CanvasInkEmission("board", 0, "ink-$ordinal", ordinal, 1, phase)
}
