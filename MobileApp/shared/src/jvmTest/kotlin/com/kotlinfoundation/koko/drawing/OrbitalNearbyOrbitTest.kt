package com.kotlinfoundation.koko.drawing

import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.MotionDurationScale
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.v2.runComposeUiTest
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.LifecycleRegistry
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.kotlinfoundation.koko.designsystem.theme.AppTheme
import com.kotlinfoundation.koko.presentation.components.huddle.nearbyDemoState
import com.kotlinfoundation.koko.presentation.components.huddle.withNearbyDemoEvent
import com.kotlinfoundation.koko.presentation.screens.huddle.HuddleScreen
import com.kotlinfoundation.koko.presentation.screens.huddle.HuddleStage
import com.kotlinfoundation.koko.presentation.screens.huddle.HuddleUiEvent
import com.kotlinfoundation.koko.presentation.screens.huddle.HuddleUiState
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

/** Exercises the isolated, stateful visual demo; no native discovery or activity admission occurs. */
@OptIn(ExperimentalTestApi::class)
class OrbitalNearbyOrbitTest {
    @Test
    fun `selecting a person creates a rich local demo canvas with tools clear and leave`() =
        runComposeUiTest {
            mainClock.autoAdvance = false
            var latest: HuddleUiState? = null
            showDemo { latest = it }
            onNodeWithText("Your people, right here.").assertDoesNotExist()
            onNodeWithTag("nearby-create-huddle").assertDoesNotExist()
            onNodeWithContentDescription("Huddle with Alex").performClick()
            mainClock.advanceTimeBy(100)
            onNodeWithTag("nearby-create-huddle").assertIsDisplayed().assertIsEnabled().performClick()
            mainClock.advanceTimeBy(100)
            onNodeWithTag("huddle_canvas").assertIsDisplayed().assertIsEnabled()
            runOnIdle {
                val state = assertNotNull(latest)
                assertEquals(HuddleStage.CANVAS, state.stage)
                val participants = state.room.participants.map { it.id }
                assertEquals(
                    listOf("demo-self"),
                    participants,
                    "Pending demo invitations never imply another person's real consent.",
                )
            }
            onNodeWithTag("huddle_canvas").performTouchInput {
                down(Offset(width * .25f, height * .30f))
                moveTo(Offset(width * .70f, height * .35f))
                up()
            }
            mainClock.advanceTimeBy(200)
            runOnIdle {
                val element =
                    assertNotNull(latest)
                        .workspace.document.elements
                        .single()
                assertEquals("demo-self", element.authorId)
                assertTrue((element.content as com.kotlinfoundation.koko.domain.model.canvas.CanvasContent.Ink).points.size >= 2)
            }
            configureDemoBrush()
            onNodeWithTag("huddle_canvas").performTouchInput {
                down(Offset(width * .25f, height * .60f))
                moveTo(Offset(width * .70f, height * .65f))
                up()
            }
            mainClock.advanceTimeBy(200)
            runOnIdle {
                val elements = assertNotNull(latest).workspace.document.elements
                assertEquals(2, elements.size)
                val ink = elements.last().content as com.kotlinfoundation.koko.domain.model.canvas.CanvasContent.Ink
                assertEquals(0xFF93ACFF, ink.colorArgb)
                assertEquals(8.0, ink.width)
            }
            onNodeWithTag("canvas-tool-undo").assertIsEnabled().performClick()
            mainClock.advanceTimeBy(200)
            runOnIdle {
                assertEquals(
                    1,
                    assertNotNull(latest)
                        .workspace.document.elements.size,
                )
            }
            clearAndLeaveDemo { latest }
        }

    private fun ComposeUiTest.showDemo(onState: (HuddleUiState) -> Unit) {
        setContent {
            AppTheme {
                com.kotlinfoundation.koko.presentation.components.huddle
                    .HuddleNearbyDemo(onState = onState)
            }
        }
    }

    private fun ComposeUiTest.configureDemoBrush() {
        onNodeWithTag("canvas-tool-draw").performClick()
        mainClock.advanceTimeBy(100)
        onNode(hasContentDescription("Color #93acff") and hasAnyAncestor(hasTestTag("canvas-panel"))).performClick()
        onNodeWithContentDescription("Width").performSemanticsAction(SemanticsActions.SetProgress) { it(8f) }
        onNodeWithContentDescription("Close").performClick()
        mainClock.advanceTimeBy(100)
    }

    private fun ComposeUiTest.clearAndLeaveDemo(latest: () -> HuddleUiState?) {
        onNodeWithTag("canvas-board-menu").performClick()
        mainClock.advanceTimeBy(100)
        onNodeWithText("Clear canvas").performClick()
        mainClock.advanceTimeBy(100)
        onNodeWithText("Clear the shared canvas?").assertIsDisplayed()
        runOnIdle {
            assertEquals(
                1,
                assertNotNull(latest())
                    .workspace.document.elements.size,
            )
        }
        onNodeWithTag("canvas-confirm-clear").performClick()
        mainClock.advanceTimeBy(400)
        runOnIdle {
            assertTrue(
                assertNotNull(latest())
                    .workspace.document.elements
                    .isEmpty(),
            )
            assertEquals(1L, assertNotNull(latest()).workspace.document.generation)
        }
        onNodeWithTag("canvas-board-menu").performClick()
        mainClock.advanceTimeBy(100)
        onNodeWithText("Leave huddle").performClick()
        mainClock.advanceTimeBy(100)
        onNodeWithTag("confirm-session-departure").performClick()
        mainClock.advanceTimeBy(200)
        onNodeWithTag("nearby-center-orb").assertIsDisplayed()
        onNodeWithTag("huddle_canvas").assertDoesNotExist()
        runOnIdle { assertFalse(assertNotNull(latest()).hasRoom) }
    }

    @Test
    fun `five nearby people stay in the rail and selecting two adds satellites around the central orb`() =
        runComposeUiTest {
            mainClock.autoAdvance = false
            val events = mutableListOf<HuddleUiEvent>()
            setContent { NearbyOrbitFixture(OrbitLifecycleOwner(), events::add) }

            listOf("Alex", "Mia", "Sam", "Zara", "Noah").forEach { name ->
                onNodeWithText(name).assertIsDisplayed()
                onNodeWithContentDescription("Huddle with $name").assertIsDisplayed()
            }
            onNodeWithTag("nearby-center-orb").assertIsDisplayed()
            onNodeWithTag("nearby-people-orbit").assertIsDisplayed()
            onNodeWithTag("nearby-orbit-demo-endpoint-0").assertDoesNotExist()
            onNodeWithTag("nearby-orbit-demo-endpoint-1").assertDoesNotExist()

            onNodeWithContentDescription("Huddle with Alex").performClick()
            mainClock.advanceTimeByFrame()
            onNodeWithTag("nearby-orbit-demo-endpoint-0").assertIsDisplayed()
            onNodeWithTag("nearby-orbit-demo-endpoint-1").assertDoesNotExist()
            onNodeWithTag("nearby-center-orb").assertIsDisplayed()

            onNodeWithContentDescription("Huddle with Mia").performClick()
            mainClock.advanceTimeByFrame()
            onNodeWithTag("nearby-orbit-demo-endpoint-0").assertIsDisplayed()
            onNodeWithTag("nearby-orbit-demo-endpoint-1").assertIsDisplayed()
            onNodeWithTag("nearby-orbit-demo-endpoint-2").assertDoesNotExist()
            onNodeWithTag("nearby-center-orb").assertIsDisplayed()
            assertEquals(
                listOf<HuddleUiEvent>(HuddleUiEvent.PeerSelected("demo-endpoint-0"), HuddleUiEvent.PeerSelected("demo-endpoint-1")),
                events,
            )
        }

    @Test
    fun `past huddles remain reachable after selecting a nearby person`() =
        runComposeUiTest {
            mainClock.autoAdvance = false
            setContent { NearbyOrbitFixture(OrbitLifecycleOwner()) }
            onNodeWithContentDescription("Huddle with Alex").performClick()
            onNodeWithTag("nearby-center-orb").assertIsDisplayed()
            onNodeWithTag("nearby-history-grid").performSemanticsAction(SemanticsActions.ScrollBy) { it(0f, 160f) }
            mainClock.advanceTimeBy(500)
            onNodeWithText("Past huddles ↓").assertIsDisplayed().performClick()
            mainClock.advanceTimeBy(1_000)
            onNodeWithText("Past huddles").assertIsDisplayed()
        }

    @Test
    fun `selected satellite travels around the center and pauses with the lifecycle`() =
        runComposeUiTest {
            mainClock.autoAdvance = false
            val owner = OrbitLifecycleOwner()
            setContent { NearbyOrbitFixture(owner) }
            onNodeWithContentDescription("Huddle with Alex").performClick()
            mainClock.advanceTimeBy(100)
            val first = onNodeWithTag("nearby-orbit-demo-endpoint-0").fetchSemanticsNode().boundsInRoot.center
            mainClock.advanceTimeBy(1_000, ignoreFrameDuration = true)
            val moved = onNodeWithTag("nearby-orbit-demo-endpoint-0").fetchSemanticsNode().boundsInRoot.center
            assertTrue((moved - first).getDistance() > 2f, "A selected person's satellite must visibly change position around the center.")
            onNodeWithTag("nearby-center-orb").assertIsDisplayed()

            runOnIdle { owner.lifecycle.currentState = Lifecycle.State.CREATED }
            mainClock.advanceTimeBy(100)
            val paused = onNodeWithTag("nearby-orbit-demo-endpoint-0").fetchSemanticsNode().boundsInRoot.center
            mainClock.advanceTimeBy(2_000)
            assertEquals(paused, onNodeWithTag("nearby-orbit-demo-endpoint-0").fetchSemanticsNode().boundsInRoot.center)

            runOnIdle { owner.lifecycle.currentState = Lifecycle.State.RESUMED }
            mainClock.advanceTimeBy(1_000)
            val resumed = onNodeWithTag("nearby-orbit-demo-endpoint-0").fetchSemanticsNode().boundsInRoot.center
            assertTrue((resumed - paused).getDistance() > 2f, "Satellite motion must resume with the foreground lifecycle.")
        }

    @Test
    fun `reduced motion keeps selected satellites still and available`() =
        runComposeUiTest(effectContext = NoOrbitMotion) {
            mainClock.autoAdvance = false
            setContent { NearbyOrbitFixture(OrbitLifecycleOwner()) }
            onNodeWithContentDescription("Huddle with Alex").performClick()
            mainClock.advanceTimeBy(100)
            val first = onNodeWithTag("nearby-orbit-demo-endpoint-0").fetchSemanticsNode().boundsInRoot.center
            mainClock.advanceTimeBy(2_000)
            assertEquals(first, onNodeWithTag("nearby-orbit-demo-endpoint-0").fetchSemanticsNode().boundsInRoot.center)
            onNodeWithTag("nearby-center-orb").assertIsDisplayed()
            onNodeWithTag("nearby-orbit-demo-endpoint-0").assertIsDisplayed()
        }

    @Composable
    private fun NearbyOrbitFixture(
        owner: LifecycleOwner,
        onEvent: (HuddleUiEvent) -> Unit = {},
        onState: (HuddleUiState) -> Unit = {},
    ) {
        var state by remember { mutableStateOf(nearbyDemoState().also(onState)) }
        CompositionLocalProvider(LocalLifecycleOwner provides owner) {
            AppTheme {
                HuddleScreen(
                    state,
                    { event ->
                        onEvent(event)
                        val next = state.withNearbyDemoEvent(event)
                        state = next
                        // Report the reducer result synchronously; a deferred composition effect can
                        // lag a controlled-clock UI action even when its canvas has already rendered.
                        onState(next)
                    },
                )
            }
        }
    }

    private object NoOrbitMotion : MotionDurationScale {
        override val scaleFactor = 0f
    }

    private class OrbitLifecycleOwner : LifecycleOwner {
        override val lifecycle = LifecycleRegistry.createUnsafe(this).apply { currentState = Lifecycle.State.RESUMED }
    }
}
