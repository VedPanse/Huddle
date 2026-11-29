package com.kotlinfoundation.koko.domain.canvas

import com.kotlinfoundation.koko.domain.model.canvas.DrawGuessGuess
import com.kotlinfoundation.koko.domain.model.canvas.DrawGuessLimits
import com.kotlinfoundation.koko.domain.model.canvas.DrawGuessPhase
import com.kotlinfoundation.koko.domain.model.canvas.DrawGuessPlayer
import com.kotlinfoundation.koko.domain.model.canvas.DrawGuessProjection
import com.kotlinfoundation.koko.domain.model.canvas.DrawGuessState
import com.kotlinfoundation.koko.domain.model.canvas.DrawGuessWords

/** Pure game transitions with externally supplied time and an injectable private word order. */
object DrawGuessEngine {
    const val TURN_MILLIS = 90_000L
    const val CORRECT_POINTS = 100
    const val ARTIST_POINTS = 25

    fun lobby(
        id: String,
        hostPlayer: DrawGuessPlayer,
    ): DrawGuessState = DrawGuessState(id, listOf(hostPlayer), emptyList(), 0, 0, mapOf(hostPlayer.id to 0), phase = DrawGuessPhase.LOBBY)

    /** Only an explicit join adds a player; watching a projection does not enroll anyone. */
    fun join(
        state: DrawGuessState,
        player: DrawGuessPlayer,
    ): DrawGuessState {
        require(state.phase == DrawGuessPhase.LOBBY) { "This round has already started. Watch until the next game." }
        if (state.players.any { it.id == player.id }) return state
        require(state.players.size < DrawGuessLimits.MAX_PLAYERS) { "This game already has eight players." }
        return state.copy(players = state.players + player, scores = state.scores + (player.id to 0))
    }

    fun begin(
        state: DrawGuessState,
        actorId: String,
        nowMillis: Long,
        words: List<String> = DrawGuessWords.values.shuffled(),
    ): DrawGuessState {
        require(state.phase == DrawGuessPhase.LOBBY && actorId == state.players.first().id) { "Only the host can start the lobby." }
        return start(state.id, state.players, nowMillis, words)
    }

    fun start(
        id: String,
        participants: List<DrawGuessPlayer>,
        nowMillis: Long,
        words: List<String> = DrawGuessWords.values.shuffled(),
    ): DrawGuessState =
        DrawGuessState(
            id = id,
            players = participants.toList(),
            words = words.toList(),
            turnIndex = 0,
            endsAtMillis = deadline(nowMillis),
            scores = participants.associate { it.id to 0 },
        )

    /** The caller supplies an admitted endpoint's player ID, not an ID chosen inside guess text. */
    fun guess(
        state: DrawGuessState,
        actorId: String,
        text: String,
        nowMillis: Long,
    ): DrawGuessState {
        require(state.players.any { it.id == actorId }) { "Only admitted players can guess." }
        require(text.isNotBlank() && text.length <= DrawGuessLimits.MAX_GUESS_LENGTH && text.none { it < ' ' }) { "Write a short guess." }
        val current = tick(state, nowMillis)
        return if (current.phase != DrawGuessPhase.DRAWING || current.turnIndex != state.turnIndex) {
            current
        } else {
            require(actorId != current.artistId) { "The artist draws while the other players guess." }
            if (actorId in current.guessedPlayerIds) {
                current
            } else {
                val correct = normalize(text) == normalize(current.word)
                val guesses =
                    (current.guesses + DrawGuessGuess(actorId, text.trim(), correct))
                        .takeLast(DrawGuessLimits.MAX_GUESSES)
                if (!correct) {
                    current.copy(guesses = guesses)
                } else {
                    val scores =
                        current.scores + (actorId to current.scores.getValue(actorId) + CORRECT_POINTS) +
                            (current.artistId to current.scores.getValue(current.artistId) + ARTIST_POINTS)
                    val updated = current.copy(scores = scores, guessedPlayerIds = current.guessedPlayerIds + actorId, guesses = guesses)
                    if (updated.guessedPlayerIds.size == updated.players.size - 1) advance(updated, nowMillis) else updated
                }
            }
        }
    }

    fun tick(
        state: DrawGuessState,
        nowMillis: Long,
    ): DrawGuessState {
        require(nowMillis >= 0) { "Invalid host time." }
        return if (state.phase == DrawGuessPhase.DRAWING && nowMillis >= state.endsAtMillis) advance(state, nowMillis) else state
    }

    fun project(
        state: DrawGuessState,
        viewerId: String,
    ): DrawGuessProjection =
        DrawGuessProjection(
            id = state.id,
            phase = state.phase,
            players = state.players,
            artistId = state.artistId,
            turnIndex = state.turnIndex,
            totalTurns = state.players.size,
            endsAtMillis = state.endsAtMillis,
            scores = state.scores,
            guessedPlayerIds = state.guessedPlayerIds,
            secretWord = state.word.takeIf { viewerId == state.artistId && state.phase == DrawGuessPhase.DRAWING },
            lastRevealedWord = state.lastRevealedWord,
            guesses = state.guesses.map { if (it.correct) it.copy(text = "") else it },
        )

    private fun advance(
        state: DrawGuessState,
        nowMillis: Long,
    ): DrawGuessState =
        if (state.turnIndex == state.players.lastIndex) {
            state.copy(phase = DrawGuessPhase.FINISHED, lastRevealedWord = state.word)
        } else {
            state.copy(
                turnIndex = state.turnIndex + 1,
                endsAtMillis = deadline(nowMillis),
                guessedPlayerIds = emptySet(),
                guesses = emptyList(),
                lastRevealedWord = state.word,
            )
        }

    private fun deadline(nowMillis: Long): Long {
        require(nowMillis in 0..Long.MAX_VALUE - TURN_MILLIS) { "Invalid host time." }
        return nowMillis + TURN_MILLIS
    }

    private fun normalize(value: String): String =
        value
            .trim()
            .lowercase()
            .split(' ')
            .filter { it.isNotEmpty() }
            .joinToString(" ")
}
