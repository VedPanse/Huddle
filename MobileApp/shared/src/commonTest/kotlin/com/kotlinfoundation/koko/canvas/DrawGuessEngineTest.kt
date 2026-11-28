package com.kotlinfoundation.koko.canvas

import com.kotlinfoundation.koko.data.source.local.canvas.CanvasDocumentCodec
import com.kotlinfoundation.koko.domain.canvas.DrawGuessEngine
import com.kotlinfoundation.koko.domain.model.canvas.CanvasDocument
import com.kotlinfoundation.koko.domain.model.canvas.DrawGuessPhase
import com.kotlinfoundation.koko.domain.model.canvas.DrawGuessPlayer
import com.kotlinfoundation.koko.domain.model.canvas.DrawGuessRoundGallery
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class DrawGuessEngineTest {
    private val players = listOf(DrawGuessPlayer("alex", "Alex"), DrawGuessPlayer("mia", "Mia"), DrawGuessPlayer("sam", "Sam"))
    private val words = listOf("rocket", "umbrella", "bicycle")

    @Test
    fun `watching never joins a lobby and only its host starts two or more explicit players`() {
        val lobby = DrawGuessEngine.lobby("game", players.first())
        assertEquals(DrawGuessPhase.LOBBY, lobby.phase)
        val watcher = DrawGuessEngine.project(lobby, "nearby-watcher")
        assertEquals(1, watcher.players.size)
        assertNull(watcher.secretWord)
        assertFailsWith<IllegalArgumentException> { DrawGuessEngine.begin(lobby, "alex", 0, words) }
        val joined = DrawGuessEngine.join(lobby, players[1])
        assertEquals(joined, DrawGuessEngine.join(joined, players[1]))
        assertFailsWith<IllegalArgumentException> { DrawGuessEngine.begin(joined, "mia", 0, words) }
        val started = DrawGuessEngine.begin(joined, "alex", 0, words)
        assertEquals(DrawGuessPhase.DRAWING, started.phase)
        assertFailsWith<IllegalArgumentException> { DrawGuessEngine.join(started, players[2]) }
    }

    @Test
    fun `guesser and watcher projections never contain the current secret or a correct guess text`() {
        val initial = DrawGuessEngine.start("game", players, 0, words)
        assertEquals("rocket", DrawGuessEngine.project(initial, "alex").secretWord)
        assertNull(DrawGuessEngine.project(initial, "mia").secretWord)
        val guessed = DrawGuessEngine.guess(initial, "mia", "  ROCKET  ", 5)
        assertEquals(100, guessed.scores.getValue("mia"))
        assertEquals(25, guessed.scores.getValue("alex"))
        assertEquals(guessed, DrawGuessEngine.guess(guessed, "mia", "rocket", 6))
        val watcher = DrawGuessEngine.project(guessed, "watcher")
        assertTrue(watcher.guesses.single().correct)
        assertEquals("", watcher.guesses.single().text)
        val wire = CanvasDocumentCodec.encodeProjection(watcher)
        assertFalse(wire.contains("rocket", ignoreCase = true))
        assertEquals(watcher, CanvasDocumentCodec.decodeProjection(wire))
        assertFailsWith<IllegalArgumentException> { DrawGuessEngine.guess(initial, "watcher", "rocket", 10) }
        assertFailsWith<IllegalArgumentException> { DrawGuessEngine.guess(initial, "alex", "rocket", 10) }
    }

    @Test
    fun `each player has one ninety second turn and late guesses cannot score on the expired word`() {
        val initial = DrawGuessEngine.start("game", players, 0, words)
        assertEquals(initial, DrawGuessEngine.tick(initial, 89_999))
        val second = DrawGuessEngine.guess(initial, "mia", "rocket", 90_000)
        assertEquals(1, second.turnIndex)
        assertEquals(0, second.scores.getValue("mia"))
        assertEquals("rocket", second.lastRevealedWord)
        val third = DrawGuessEngine.tick(second, 180_000)
        assertEquals(2, third.turnIndex)
        val finished = DrawGuessEngine.tick(third, 270_000)
        assertEquals(DrawGuessPhase.FINISHED, finished.phase)
        assertEquals(3, DrawGuessEngine.project(finished, "alex").totalTurns)
        assertNull(DrawGuessEngine.project(finished, "sam").secretWord)
        assertEquals(finished, DrawGuessEngine.tick(finished, 360_000))
    }

    @Test
    fun `all correct guesses advance the turn and award each guesser and artist exactly once`() {
        var state = DrawGuessEngine.start("game", players, 0, words)
        state = DrawGuessEngine.guess(state, "mia", "rocket", 1)
        state = DrawGuessEngine.guess(state, "sam", "rocket", 2)
        assertEquals("mia", state.artistId)
        assertEquals(50, state.scores.getValue("alex"))
        assertEquals(100, state.scores.getValue("mia"))
        assertEquals(100, state.scores.getValue("sam"))
        assertTrue(state.guessedPlayerIds.isEmpty())
        assertEquals(90_002L, state.endsAtMillis)
    }

    @Test
    fun `gallery round trips completed words and cannot include the current secret turn`() {
        val initial = DrawGuessEngine.start("game", players, 0, words)
        val round = DrawGuessRoundGallery(0, "alex", "rocket", CanvasDocument(id = "round"))
        assertFailsWith<IllegalArgumentException> { DrawGuessEngine.project(initial, "watcher").copy(gallery = listOf(round)) }
        val next = DrawGuessEngine.tick(initial, 90_000)
        val public = DrawGuessEngine.project(next, "watcher").copy(gallery = listOf(round))
        val encoded = CanvasDocumentCodec.encodeProjection(public)
        assertEquals(public, CanvasDocumentCodec.decodeProjection(encoded))
        assertTrue(encoded.contains("rocket"))
        assertFalse(encoded.contains("umbrella"))
    }
}
