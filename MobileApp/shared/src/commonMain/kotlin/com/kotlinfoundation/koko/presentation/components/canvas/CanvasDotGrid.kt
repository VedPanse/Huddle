package com.kotlinfoundation.koko.presentation.components.canvas

import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PointMode
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.unit.dp
import com.kotlinfoundation.koko.domain.model.canvas.CanvasPoint
import com.kotlinfoundation.koko.presentation.screens.canvasworkspace.CanvasViewport

/** A local drawing guide anchored to world coordinates. Zoomed-out views show a coarser grid. */
@Composable
internal fun CanvasDotGrid(viewport: CanvasViewport) {
    Spacer(
        Modifier.fillMaxSize().drawWithCache {
            val origin = viewport.screenAt(CanvasPoint(0.0, 0.0))
            var step = 32.dp.toPx() * viewport.zoom.toFloat()
            while (step < 18.dp.toPx()) step *= 2
            val firstX = ((origin.x * density % step + step) % step).toFloat()
            val firstY = ((origin.y * density % step + step) % step).toFloat()
            val extent = size
            val dots =
                buildList {
                    var y = firstY
                    while (y < extent.height) {
                        var x = firstX
                        while (x < extent.width) {
                            add(Offset(x, y))
                            x += step
                        }
                        y += step
                    }
                }
            val diameter = 1.4.dp.toPx()
            onDrawBehind {
                drawRect(CanvasWorkspaceBackground)
                drawPoints(dots, PointMode.Points, Color(DOT_GRID_ARGB), diameter, StrokeCap.Round)
            }
        },
    )
}

private const val DOT_GRID_ARGB = 0xFF38383B
