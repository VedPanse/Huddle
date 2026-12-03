package com.kotlinfoundation.koko.canvas

import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntRect
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import com.kotlinfoundation.koko.presentation.components.canvas.CanvasBoardMenuPlacement
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class CanvasBoardMenuPlacementTest {
    private val placement = CanvasBoardMenuPlacement(gap = 8, edge = 8, maximumSize = IntSize(280, 520))

    @Test
    fun `phone and desktop menus start directly beneath their actual header trigger`() {
        val anchors = listOf(IntRect(64, 10, 166, 54), IntRect(288, 16, 390, 60))
        val windows = listOf(IntSize(390, 844), IntSize(1280, 860))
        anchors.zip(windows).forEach { (anchor, window) ->
            val size = placement.availableSize(anchor, window, LayoutDirection.Ltr)
            val position = placement.calculatePosition(anchor, window, LayoutDirection.Ltr, size)
            assertEquals(IntOffset(anchor.left, anchor.bottom + 8), position)
            assertTrue(position.x + size.width <= window.width - 8)
            assertTrue(position.y + size.height <= window.height - 8)
        }
    }

    @Test
    fun `short narrow windows reduce menu measurement rather than relocating it to the bottom of the canvas`() {
        val anchor = IntRect(64, 10, 166, 54)
        val window = IntSize(320, 240)
        val size = placement.availableSize(anchor, window, LayoutDirection.Ltr)
        assertEquals(IntSize(248, 170), size)
        assertEquals(IntOffset(64, 62), placement.calculatePosition(anchor, window, LayoutDirection.Ltr, size))
    }

    @Test
    fun `right to left menus align their start edge and moving the trigger changes placement`() {
        val window = IntSize(390, 844)
        val anchor = IntRect(224, 10, 326, 54)
        val size = placement.availableSize(anchor, window, LayoutDirection.Rtl)
        assertEquals(IntOffset(46, 62), placement.calculatePosition(anchor, window, LayoutDirection.Rtl, size))
        val moved = IntRect(190, 22, 292, 66)
        assertEquals(IntOffset(12, 74), placement.calculatePosition(moved, window, LayoutDirection.Rtl, size))
    }
}
