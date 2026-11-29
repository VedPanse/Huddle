package com.kotlinfoundation.koko.domain.model.canvas

/** The fixed admitted roster determines one drawing turn per player. */
data class DrawGuessPlayer(
    val id: String,
    val name: String,
) {
    init {
        requireCanvasId(id)
        require(name.isNotBlank() && name.length <= 48) { "Invalid game player name." }
    }
}

enum class DrawGuessPhase { LOBBY, DRAWING, FINISHED }

data class DrawGuessGuess(
    val playerId: String,
    val text: String,
    val correct: Boolean,
) {
    init {
        requireCanvasId(playerId)
        require(text.length <= 80) { "The guess is too long." }
    }
}

/** A completed turn is public only after its word has been revealed by the host. */
data class DrawGuessRoundGallery(
    val roundIndex: Int,
    val artistId: String,
    val word: String,
    val document: CanvasDocument,
) {
    init {
        requireCanvasId(artistId)
        require(roundIndex in 0..7 && word.length in 1..40) { "Invalid completed game turn." }
    }
}

/** Host-private state: never broadcast or store this as a public canvas payload. */
data class DrawGuessState(
    val id: String,
    val players: List<DrawGuessPlayer>,
    val words: List<String>,
    val turnIndex: Int,
    val endsAtMillis: Long,
    val scores: Map<String, Int>,
    val guessedPlayerIds: Set<String> = emptySet(),
    val guesses: List<DrawGuessGuess> = emptyList(),
    val phase: DrawGuessPhase = DrawGuessPhase.DRAWING,
    val lastRevealedWord: String? = null,
) {
    init {
        requireCanvasId(id)
        require(
            players.size in (
                if (phase ==
                    DrawGuessPhase.LOBBY
                ) {
                    1
                } else {
                    2
                }
            )..8 && players.map { it.id }.distinct().size == players.size,
        ) { "Draw & Guess needs two to eight different players." }
        require(
            (phase == DrawGuessPhase.LOBBY || words.size >= players.size) &&
                words.all {
                    it.length in 1..40 &&
                        it.all { character ->
                            character.isLetter() || character == ' '
                        }
                },
        ) { "Invalid game word list." }
        require(turnIndex in players.indices && endsAtMillis >= 0) { "Invalid game turn." }
        val ids = players.map { it.id }.toSet()
        require(
            scores.keys == ids &&
                scores.values.all {
                    it in 0..10_000
                } && guessedPlayerIds.all { it in ids } && guesses.size <= 100,
        ) { "Invalid game scores or guesses." }
    }

    val artistId: String get() = players[turnIndex].id
    val word: String get() = words.getOrElse(turnIndex) { "" }
}

/** Recipient-specific view: a guesser never receives the current word, including correct guesses. */
data class DrawGuessProjection(
    val id: String,
    val phase: DrawGuessPhase,
    val players: List<DrawGuessPlayer>,
    val artistId: String,
    val turnIndex: Int,
    val totalTurns: Int,
    val endsAtMillis: Long,
    val scores: Map<String, Int>,
    val guessedPlayerIds: Set<String>,
    val secretWord: String? = null,
    val lastRevealedWord: String? = null,
    val guesses: List<DrawGuessGuess> = emptyList(),
    val gallery: List<DrawGuessRoundGallery> = emptyList(),
) {
    init {
        requireCanvasId(id)
        require(
            players.size in (if (phase == DrawGuessPhase.LOBBY) 1 else 2)..8 && players.map { it.id }.distinct().size == players.size &&
                artistId in players.map { it.id },
        ) { "Invalid projected game players." }
        require(
            turnIndex in players.indices && totalTurns == players.size && endsAtMillis >= 0 && scores.keys ==
                players
                    .map {
                        it.id
                    }.toSet(),
        ) { "Invalid projected game state." }
        require(
            scores.values.all { it in 0..10_000 } &&
                guessedPlayerIds.all { id ->
                    players.any { it.id == id }
                } && guesses.size <= 100,
        ) { "Invalid projected scores." }
        require(secretWord == null || secretWord.length in 1..40) { "Invalid private word." }
        require(lastRevealedWord == null || lastRevealedWord.length in 1..40) { "Invalid revealed word." }
        require(
            gallery.size <= 8 && gallery.map { it.roundIndex }.distinct().size == gallery.size &&
                gallery.all { it.roundIndex < turnIndex || (phase == DrawGuessPhase.FINISHED && it.roundIndex == turnIndex) },
        ) { "A game gallery can contain only completed turns." }
    }

    val turnNumber: Int get() = turnIndex + 1
    val isFinished: Boolean get() = phase == DrawGuessPhase.FINISHED
}

/** Offline words bundled with the domain engine; no remote word service is required. */
object DrawGuessWords {
    val values: List<String> =
        listOf(
            "rocket",
            "umbrella",
            "bicycle",
            "cactus",
            "snowman",
            "lighthouse",
            "octopus",
            "watermelon",
            "castle",
            "butterfly",
            "volcano",
            "rainbow",
            "penguin",
            "telescope",
            "pancake",
            "treasure",
            "guitar",
            "campfire",
            "jellyfish",
            "robot",
            "airplane",
            "sunflower",
            "mountain",
            "sailboat",
            "dinosaur",
            "headphones",
            "cupcake",
            "dragon",
            "hot air balloon",
            "skateboard",
            "mushroom",
            "island",
        )
}
