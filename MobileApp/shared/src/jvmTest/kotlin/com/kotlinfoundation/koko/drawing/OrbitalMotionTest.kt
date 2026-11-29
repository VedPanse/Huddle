package com.kotlinfoundation.koko.drawing

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.MotionDurationScale
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.v2.runComposeUiTest
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.LifecycleRegistry
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.kotlinfoundation.koko.domain.model.OrbColor
import com.kotlinfoundation.koko.presentation.components.huddle.OrbitalOrb
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** Verifies rendered motion, native lifecycle pauses, and deterministic accessibility fallbacks. */
@OptIn(ExperimentalTestApi::class)
class OrbitalMotionTest {
    @Test
    fun `hero interior visibly flows within one second and pauses in the background`() =
        runComposeUiTest {
            mainClock.autoAdvance = false
            val owner = MotionLifecycleOwner()
            setContent {
                CompositionLocalProvider(LocalLifecycleOwner provides owner, LocalDensity provides Density(1f)) {
                    Box(Modifier.size(176.dp).background(Color.Black).testTag("orb")) { OrbitalOrb() }
                }
            }
            mainClock.advanceTimeBy(100)
            val first = orbFrame()
            assertEquals(176, first.width)
            assertEquals(176, first.height)
            mainClock.advanceTimeBy(1_000, ignoreFrameDuration = true)
            val moving = orbFrame()
            val flow = orbitalPixelDeltaStats(first, moving)
            assertTrue(
                flow.changedFraction >= .10,
                "A 176dp hero must visibly flow within one second: at least 10% of interior pixels need RGB delta > 15. Observed $flow",
            )

            runOnIdle { owner.lifecycle.currentState = Lifecycle.State.CREATED }
            mainClock.advanceTimeBy(100)
            val paused = orbPixels()
            mainClock.advanceTimeBy(4_000)
            assertTrue(paused.contentEquals(orbPixels()), "A background orb should not animate")

            runOnIdle { owner.lifecycle.currentState = Lifecycle.State.RESUMED }
            mainClock.advanceTimeBy(4_000)
            assertFalse(paused.contentEquals(orbPixels()), "Motion should resume with the lifecycle")
        }

    @Test
    fun `record live renderer motion as an offline GIF and PNG sequence`() =
        runComposeUiTest {
            mainClock.autoAdvance = false
            val owner = MotionLifecycleOwner()
            setContent {
                CompositionLocalProvider(LocalLifecycleOwner provides owner, LocalDensity provides Density(2f)) {
                    Box(Modifier.size(176.dp).background(Color.Black).testTag("orb")) { OrbitalOrb() }
                }
            }
            mainClock.advanceTimeBy(100)
            val first = orbFrame()
            var oneSecond: OrbitalMotionFrame? = null
            OrbitalMotionRecorder(orbitalMotionCaptureDirectory()).use { recorder ->
                repeat(ORBITAL_CAPTURE_FRAME_COUNT) { index ->
                    if (index > 0) mainClock.advanceTimeBy(ORBITAL_CAPTURE_FRAME_DELAY_MILLIS.toLong(), ignoreFrameDuration = true)
                    val frame = if (index == 0) first else orbFrame()
                    if (index == 25) oneSecond = frame
                    recorder.append(frame)
                }
                recorder.describe(first, requireNotNull(oneSecond))
            }
        }

    @Test
    fun `zero duration scale keeps an animated orb still`() =
        runComposeUiTest(effectContext = NoMotion) {
            mainClock.autoAdvance = false
            setContent { Box(Modifier.size(224.dp).background(Color.Black).testTag("orb")) { OrbitalOrb() } }
            mainClock.advanceTimeBy(100)
            val first = orbPixels()
            mainClock.advanceTimeBy(4_000)
            assertTrue(first.contentEquals(orbPixels()))
        }

    @Test
    fun `small avatars remain still without an explicit animation override`() =
        runComposeUiTest {
            mainClock.autoAdvance = false
            setContent { OrbitalOrb(Modifier.size(32.dp).testTag("orb")) }
            mainClock.advanceTimeBy(100)
            val first = orbPixels()
            mainClock.advanceTimeBy(4_000)
            assertTrue(first.contentEquals(orbPixels()))
        }

    @Test
    fun `small satellite icons animate only when explicitly enabled`() =
        runComposeUiTest {
            mainClock.autoAdvance = false
            val owner = MotionLifecycleOwner()
            setContent {
                CompositionLocalProvider(LocalLifecycleOwner provides owner, LocalDensity provides Density(1f)) {
                    Box(Modifier.size(40.dp).background(Color.Black).testTag("orb")) { OrbitalOrb(animateSmall = true) }
                }
            }
            mainClock.advanceTimeBy(100)
            val first = orbFrame()
            assertEquals(40, first.width)
            assertEquals(40, first.height)
            mainClock.advanceTimeBy(1_000, ignoreFrameDuration = true)
            val flow = orbitalPixelDeltaStats(first, orbFrame())
            assertTrue(flow.changedFraction >= .10, "An opted-in 40dp satellite needs visible live liquid texture. Observed $flow")
        }

    @Test
    fun `a fixed inspection phase moves liquid texture deterministically within the silhouette`() =
        runComposeUiTest {
            var phase by mutableFloatStateOf(.1f)
            setContent { Box(Modifier.size(224.dp).background(Color.Black).testTag("orb")) { OrbitalOrb(phaseOverride = phase) } }
            val first = orbPixels()
            runOnIdle { phase = .6f }
            val second = orbPixels()
            assertFalse(first.contentEquals(second))
            assertEquals(first.first(), second.first())
            assertEquals(first.last(), second.last())
            runOnIdle { phase = .1f }
            assertTrue(first.contentEquals(orbPixels()), "Returning to a fixed phase should reproduce the same render")
        }

    @Test
    fun `every profile palette produces a distinct render of the original texture`() =
        runComposeUiTest {
            var color by mutableStateOf(OrbColor.EMERALD)
            setContent { OrbitalOrb(Modifier.size(224.dp).testTag("orb"), color = color, animated = false) }
            val renders =
                OrbColor.entries.map { palette ->
                    runOnIdle { color = palette }
                    orbPixels().contentHashCode()
                }
            assertEquals(OrbColor.entries.size, renders.toSet().size)
        }

    private fun ComposeUiTest.orbPixels(): IntArray = onNodeWithTag("orb").captureToImage().pixels()

    private fun ComposeUiTest.orbFrame(): OrbitalMotionFrame = OrbitalMotionFrame.capture(onNodeWithTag("orb").captureToImage())

    private fun ImageBitmap.pixels(): IntArray = IntArray(width * height).also { readPixels(it) }

    private object NoMotion : MotionDurationScale {
        override val scaleFactor = 0f
    }

    private class MotionLifecycleOwner : LifecycleOwner {
        override val lifecycle = LifecycleRegistry.createUnsafe(this).apply { currentState = Lifecycle.State.RESUMED }
    }
}
