package com.kotlinfoundation.koko.presentation.components.canvas

import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.DrawScope
import com.kotlinfoundation.koko.domain.model.canvas.CanvasConnectFour

/** The same public board geometry is used by the live widget and the offscreen PNG painter. */
internal fun DrawScope.drawConnectFourBoard(
    game: CanvasConnectFour,
    extent: Size = size,
) {
    val cell = minOf(extent.width / CanvasConnectFour.COLUMNS, extent.height / CanvasConnectFour.ROWS)
    val board = Size(cell * CanvasConnectFour.COLUMNS, cell * CanvasConnectFour.ROWS)
    val origin = Offset((extent.width - board.width) / 2, (extent.height - board.height) / 2)
    drawRoundRect(Color(CONNECT_FOUR_BOARD_ARGB), origin, board, CornerRadius(cell * BOARD_CORNER_FRACTION))
    game.cells.forEachIndexed { index, disc ->
        drawCircle(
            color = connectFourDiscColor(disc),
            radius = cell * DISC_RADIUS_FRACTION,
            center =
                origin +
                    Offset(
                        (index % CanvasConnectFour.COLUMNS + CELL_CENTER) * cell,
                        (index / CanvasConnectFour.COLUMNS + CELL_CENTER) * cell,
                    ),
        )
    }
}

internal fun connectFourDiscColor(disc: Int): Color =
    Color(
        when (disc) {
            1 -> CONNECT_FOUR_RED_ARGB
            2 -> CONNECT_FOUR_GOLD_ARGB
            else -> CONNECT_FOUR_EMPTY_ARGB
        },
    )

private const val CONNECT_FOUR_BOARD_ARGB = 0xFF243434
private const val CONNECT_FOUR_RED_ARGB = 0xFFFF8E91
private const val CONNECT_FOUR_GOLD_ARGB = 0xFFF7D28C
private const val CONNECT_FOUR_EMPTY_ARGB = 0xFF060A0A
private const val DISC_RADIUS_FRACTION = 0.36f
private const val BOARD_CORNER_FRACTION = 0.24f
private const val CELL_CENTER = 0.5f
