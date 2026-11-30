package com.kotlinfoundation.koko.domain.model.canvas

/** Public two-player game state. The host derives each seat and move from an admitted actor. */
data class CanvasConnectFour(
    val players: List<String> = emptyList(),
    val moves: List<Int> = emptyList(),
) : CanvasWidget {
    init {
        require(players.size <= PLAYER_COUNT && players.distinct().size == players.size) { "Invalid Connect Four seats." }
        players.forEach(::requireCanvasId)
        require(moves.size <= ROWS * COLUMNS && (moves.isEmpty() || players.size == PLAYER_COUNT)) {
            "Connect Four needs two players before a move."
        }
    }

    private val position = connectFourPosition(moves)

    /** Row-major cells, from the top left; zero is empty and one/two identify the seats. */
    val cells: List<Int> get() = position.cells
    val winnerIndex: Int? get() = position.winnerIndex
    val isDraw: Boolean get() = moves.size == ROWS * COLUMNS && winnerIndex == null
    val isFinished: Boolean get() = winnerIndex != null || isDraw
    val currentPlayerId: String?
        get() = if (players.size == PLAYER_COUNT && !isFinished) players[moves.size % PLAYER_COUNT] else null

    fun join(actorId: String): CanvasConnectFour {
        requireCanvasId(actorId)
        if (actorId in players) return this
        require(players.size < PLAYER_COUNT && !isFinished) { "Both Connect Four seats are taken." }
        return copy(players = players + actorId)
    }

    fun play(
        actorId: String,
        column: Int,
    ): CanvasConnectFour {
        require(currentPlayerId == actorId) { "Wait for your Connect Four turn." }
        require(column in 0 until COLUMNS && cells[column] == 0) { "Choose a column with an empty space." }
        return copy(moves = moves + column)
    }

    fun restart(actorId: String): CanvasConnectFour {
        requireCanvasId(actorId)
        require(players.isEmpty() || actorId in players || isFinished) { "Only a seated player can restart an active game." }
        return CanvasConnectFour(players = listOf(actorId))
    }

    companion object {
        const val ROWS = 6
        const val COLUMNS = 7
        const val PLAYER_COUNT = 2
    }
}

private data class ConnectFourPosition(
    val cells: List<Int>,
    val winnerIndex: Int?,
)

private fun connectFourPosition(moves: List<Int>): ConnectFourPosition {
    val cells = IntArray(CanvasConnectFour.ROWS * CanvasConnectFour.COLUMNS)
    var winner: Int? = null
    moves.forEachIndexed { turn, column ->
        require(winner == null) { "Connect Four cannot continue after a winning move." }
        require(column in 0 until CanvasConnectFour.COLUMNS) { "Invalid Connect Four column." }
        val row =
            requireNotNull((CanvasConnectFour.ROWS - 1 downTo 0).firstOrNull { cells[it * CanvasConnectFour.COLUMNS + column] == 0 }) {
                "A Connect Four column is full."
            }
        val disc = turn % CanvasConnectFour.PLAYER_COUNT + 1
        cells[row * CanvasConnectFour.COLUMNS + column] = disc
        if (connectFourWins(cells, row, column, disc)) winner = disc - 1
    }
    return ConnectFourPosition(cells.toList(), winner)
}

private fun connectFourWins(
    cells: IntArray,
    row: Int,
    column: Int,
    disc: Int,
): Boolean =
    CONNECT_FOUR_DIRECTIONS.any { (dy, dx) ->
        1 + connectFourRun(cells, row, column, dy, dx, disc) + connectFourRun(cells, row, column, -dy, -dx, disc) >= CONNECT_COUNT
    }

private fun connectFourRun(
    cells: IntArray,
    row: Int,
    column: Int,
    dy: Int,
    dx: Int,
    disc: Int,
): Int {
    var y = row + dy
    var x = column + dx
    var length = 0
    while (y in 0 until CanvasConnectFour.ROWS && x in 0 until CanvasConnectFour.COLUMNS &&
        cells[y * CanvasConnectFour.COLUMNS + x] == disc
    ) {
        length++
        y += dy
        x += dx
    }
    return length
}

private val CONNECT_FOUR_DIRECTIONS = listOf(0 to 1, 1 to 0, 1 to 1, 1 to -1)
private const val CONNECT_COUNT = 4
