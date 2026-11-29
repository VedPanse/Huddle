package com.kotlinfoundation.koko.canvas

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.v2.runComposeUiTest
import androidx.compose.ui.unit.dp
import com.kotlinfoundation.koko.presentation.components.canvas.CanvasGlassScene
import com.kotlinfoundation.koko.presentation.components.canvas.CanvasGlassSurface
import com.kotlinfoundation.koko.presentation.components.canvas.canvasGlassSource
import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertTrue

@OptIn(ExperimentalTestApi::class)
class CanvasGlassRenderingTest {
    @Test
    fun `native glass samples changing canvas content rather than painting an opaque imitation`() =
        runComposeUiTest {
            mainClock.autoAdvance = false
            var backdrop by mutableStateOf(Color(0xFF21B981))
            setContent {
                CanvasGlassScene {
                    Box(Modifier.size(224.dp)) {
                        Canvas(Modifier.fillMaxSize().canvasGlassSource()) { drawRect(backdrop) }
                        CanvasGlassSurface(Modifier.align(Alignment.Center).size(120.dp).testTag("glass")) {}
                    }
                }
            }
            mainClock.advanceTimeBy(100)
            val first = onNodeWithTag("glass").captureToImage().toPixelMap().let { it[it.width / 2, it.height / 2] }
            runOnIdle { backdrop = Color(0xFF9373EC) }
            mainClock.advanceTimeBy(100)
            val second = onNodeWithTag("glass").captureToImage().toPixelMap().let { it[it.width / 2, it.height / 2] }
            val difference = abs(first.red - second.red) + abs(first.green - second.green) + abs(first.blue - second.blue)
            assertTrue(difference > 0.15f, "The glass must retain a visible contribution from its live canvas backdrop: $first → $second")
            assertTrue(
                first.green < 0.6f && second.blue < 0.7f,
                "The dark tint must keep bright board content below the icon contrast range",
            )
        }
}
