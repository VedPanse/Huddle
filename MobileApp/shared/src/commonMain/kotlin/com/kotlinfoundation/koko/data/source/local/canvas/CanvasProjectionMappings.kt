package com.kotlinfoundation.koko.data.source.local.canvas

import com.kotlinfoundation.koko.domain.model.canvas.DrawGuessGuess
import com.kotlinfoundation.koko.domain.model.canvas.DrawGuessPhase
import com.kotlinfoundation.koko.domain.model.canvas.DrawGuessPlayer
import com.kotlinfoundation.koko.domain.model.canvas.DrawGuessProjection
import com.kotlinfoundation.koko.domain.model.canvas.DrawGuessRoundGallery

internal fun DrawGuessProjection.asDto() =
    DrawGuessProjectionDto(
        id,
        phase.name,
        players.map {
            GamePlayerDto(it.id, it.name)
        },
        artistId,
        turnIndex,
        totalTurns,
        endsAtMillis,
        scores,
        guessedPlayerIds,
        secretWord,
        lastRevealedWord,
        guesses.map {
            GameGuessDto(it.playerId, it.text, it.correct)
        },
        gallery.map { GameGalleryDto(it.roundIndex, it.artistId, it.word, it.document.asDto()) },
    )

internal fun DrawGuessProjectionDto.asDomain() =
    DrawGuessProjection(
        id,
        DrawGuessPhase.valueOf(phase),
        players.map {
            DrawGuessPlayer(it.id, it.name)
        },
        artistId,
        turnIndex,
        totalTurns,
        endsAtMillis,
        scores,
        guessedPlayerIds,
        secretWord,
        lastRevealedWord,
        guesses.map {
            DrawGuessGuess(it.playerId, it.text, it.correct)
        },
        gallery.map { DrawGuessRoundGallery(it.roundIndex, it.artistId, it.word, it.document.asDomain()) },
    )
