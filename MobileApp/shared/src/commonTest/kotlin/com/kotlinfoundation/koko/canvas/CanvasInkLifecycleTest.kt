package com.kotlinfoundation.koko.canvas

import com.kotlinfoundation.koko.data.source.nearby.CanvasInkEnvelope
import com.kotlinfoundation.koko.data.source.nearby.CanvasInkLifecycle
import com.kotlinfoundation.koko.data.source.nearby.CanvasInkScope
import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class CanvasInkLifecycleTest {
    @Test
    fun `finished ink expires at five seconds without duplicate or final-update deadline extension`() {
        val lifecycle = CanvasInkLifecycle()
        assertTrue(lifecycle.accept("artist", null, packet(1), 0))
        assertTrue(lifecycle.accept("artist", null, packet(4, phase = "finished"), 100))
        assertFalse(lifecycle.accept("artist", null, packet(4, phase = "finished"), 4_000))
        assertTrue(lifecycle.accept("artist", null, packet(4), 4_900))
        assertTrue(lifecycle.visible("artist", null, "ink", 5_099))
        assertFalse(lifecycle.visible("artist", null, "ink", 5_100))
        assertFalse(lifecycle.accept("artist", null, packet(3), 5_101))
    }

    @Test
    fun `cancel and newer gesture fence late updates and old terminal markers`() {
        val lifecycle = CanvasInkLifecycle()
        assertTrue(lifecycle.accept("artist", null, packet(1), 0))
        assertTrue(lifecycle.accept("artist", null, packet(2, phase = "cancelled"), 10))
        assertFalse(lifecycle.accept("artist", null, packet(3), 20))
        val next = packet(1).copy(gestureId = "next", gestureOrdinal = 2)
        assertTrue(lifecycle.accept("artist", null, next, 30))
        assertFalse(lifecycle.accept("artist", null, packet(4, phase = "cancelled"), 40))
        assertTrue(lifecycle.visible("artist", null, "next", 40))
        lifecycle.canonical("artist", null, "next")
        assertFalse(lifecycle.accept("artist", null, next.copy(sequence = 2), 50))
    }

    @Test
    fun `active ink has a two second idle deadline while a validated new binding starts a fresh stream`() {
        val lifecycle = CanvasInkLifecycle()
        assertTrue(lifecycle.accept("artist", "game", packet(1, turn = 1), 0))
        assertTrue(lifecycle.visible("artist", "game", "ink", 1_999))
        assertFalse(lifecycle.visible("artist", "game", "ink", 2_000))
        val replacement = packet(1, turn = 2).let { it.copy(scope = it.scope.copy(connectionToken = "fresh-private-binding")) }
        assertTrue(lifecycle.accept("artist", "game", replacement, 2_001))
        assertTrue(lifecycle.visible("artist", "game", "ink", 2_001))
    }

    private fun packet(
        sequence: Long,
        phase: String = "update",
        turn: Int? = null,
    ) = CanvasInkEnvelope(
        CanvasInkScope("board", 0, "authority", "private-binding", turn),
        "ink",
        1,
        sequence,
        phase,
    )
}
