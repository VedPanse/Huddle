package com.kotlinfoundation.koko.canvas

import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.MotionDurationScale
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.test.v2.runComposeUiTest
import androidx.compose.ui.unit.dp
import com.kotlinfoundation.koko.designsystem.theme.AppTheme
import com.kotlinfoundation.koko.domain.canvas.CanvasMergePlanner
import com.kotlinfoundation.koko.domain.model.canvas.CanvasContent
import com.kotlinfoundation.koko.domain.model.canvas.CanvasMergeChoice
import com.kotlinfoundation.koko.domain.model.canvas.CanvasMergePlan
import com.kotlinfoundation.koko.presentation.components.canvas.CanvasGlassScene
import com.kotlinfoundation.koko.presentation.components.canvas.CanvasInspector
import com.kotlinfoundation.koko.presentation.components.canvas.CanvasOfflinePanel
import com.kotlinfoundation.koko.presentation.components.canvas.canvasOfflinePreviewState
import com.kotlinfoundation.koko.presentation.components.huddle.HuddleTheme
import com.kotlinfoundation.koko.presentation.screens.canvasworkspace.CanvasOfflineReview
import com.kotlinfoundation.koko.presentation.screens.canvasworkspace.CanvasOfflineUiEvent
import com.kotlinfoundation.koko.presentation.screens.canvasworkspace.CanvasOfflineUiState
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

@OptIn(ExperimentalTestApi::class)
class CanvasOfflineUiTest {
    @Test
    fun `private copy names are validated trimmed and submitted through one typed event`() =
        runComposeUiTest(effectContext = NoOfflineMotion) {
            val events = mutableListOf<CanvasOfflineUiEvent>()
            val state = canvasOfflinePreviewState().copy(review = null, pending = emptyList())
            setContent { OfflineTestScene(state, events::add) }
            onNodeWithTag("canvas-offline-copy-title").performTextReplacement("   ")
            onNodeWithTag("canvas-offline-create").assertIsNotEnabled()
            onNodeWithTag("canvas-offline-copy-title").performTextReplacement("x".repeat(161))
            onNodeWithTag("canvas-offline-create").assertIsNotEnabled()
            onNodeWithTag("canvas-offline-copy-title").performTextReplacement("  Hiking notes  ")
            onNodeWithTag("canvas-offline-create").performScrollTo().assertIsEnabled().performClick()
            runOnIdle { assertEquals<List<CanvasOfflineUiEvent>>(listOf(CanvasOfflineUiEvent.CreateCopy("Hiking notes")), events) }
        }

    @Test
    fun `current and pending copies emit their return and selected branch events`() =
        runComposeUiTest(effectContext = NoOfflineMotion) {
            val events = mutableListOf<CanvasOfflineUiEvent>()
            val initial = canvasOfflinePreviewState()
            val branch = initial.pending.single()
            val state = initial.copy(review = null, currentBranch = branch, canCreate = false, canReturnToShared = true)
            setContent { OfflineTestScene(state, events::add) }
            onAllNodesWithText(branch.title).assertCountEquals(2)
            onNodeWithTag("canvas-offline-current").assertExists()
            onNodeWithTag("canvas-offline-return").performScrollTo().performClick()
            onNodeWithTag("canvas-offline-review-${branch.id}").performScrollTo().performClick()
            runOnIdle { assertEquals(listOf(CanvasOfflineUiEvent.ReturnToShared, CanvasOfflineUiEvent.Review(branch.id)), events) }
        }

    @Test
    fun `conflict choices and excluding automatic changes update the reviewed selection before Apply`() =
        runComposeUiTest(effectContext = NoOfflineMotion) {
            val events = mutableListOf<CanvasOfflineUiEvent>()
            val state = mutableStateOf(canvasOfflinePreviewState())
            setContent {
                OfflineTestScene(state.value) { event ->
                    events += event
                    updateOfflineChoice(state, event)
                }
            }
            onNodeWithTag("canvas-offline-apply").performScrollTo().assertIsNotEnabled()
            onNodeWithTag("canvas-offline-use-shared-note").performScrollTo().performClick().assertIsSelected()
            onNodeWithTag("canvas-offline-keep-private-note").performScrollTo().performClick().assertIsSelected()
            runOnIdle {
                assertEquals(
                    1,
                    state.value.review
                        ?.resolution
                        ?.changes
                        ?.size,
                )
                assertTrue(
                    state.value.review
                        ?.resolution
                        ?.canApply == true,
                )
            }
            onNodeWithTag("canvas-offline-apply").performScrollTo().assertIsEnabled().performClick()
            runOnIdle {
                assertEquals(
                    listOf(
                        CanvasOfflineUiEvent.Choose("shared-note", CanvasMergeChoice.USE_LOCAL),
                        CanvasOfflineUiEvent.Choose("private-note", CanvasMergeChoice.KEEP_REMOTE),
                        CanvasOfflineUiEvent.Apply,
                    ),
                    events,
                )
            }
        }

    @Test
    fun `protected live table changes require Keep shared and never offer an enabled local choice`() =
        runComposeUiTest(effectContext = NoOfflineMotion) {
            val table = mergeTestElement("protected", "Unused").copy(content = CanvasContent.Activity("live-game"))
            val base = mergeTestBase(table)
            val plan = CanvasMergePlanner.plan(base, mergeTestFork(base, emptyList()), base)
            val state = mutableStateOf(offlineReviewState(plan))
            val events = mutableListOf<CanvasOfflineUiEvent>()
            setContent {
                OfflineTestScene(state.value) { event ->
                    events += event
                    updateOfflineChoice(state, event)
                }
            }
            onNodeWithTag("canvas-offline-use-protected").performScrollTo().assertIsNotEnabled()
            onNodeWithTag("canvas-offline-apply").performScrollTo().assertIsNotEnabled()
            onNodeWithTag("canvas-offline-keep-protected").performScrollTo().assertIsEnabled().performClick()
            onNodeWithText("Finish review").performScrollTo().assertIsEnabled()
            runOnIdle {
                assertEquals<List<CanvasOfflineUiEvent>>(
                    listOf(CanvasOfflineUiEvent.Choose("protected", CanvasMergeChoice.KEEP_REMOTE)),
                    events,
                )
            }
        }

    @Test
    fun `a stale review disables choices and Apply while allowing Refresh and Close`() =
        runComposeUiTest(effectContext = NoOfflineMotion) {
            val events = mutableListOf<CanvasOfflineUiEvent>()
            val initial = canvasOfflinePreviewState()
            val state = initial.copy(review = requireNotNull(initial.review).copy(isStale = true))
            setContent { OfflineTestScene(state, events::add) }
            onNodeWithTag("canvas-offline-stale").assertExists()
            onNodeWithTag("canvas-offline-use-shared-note").performScrollTo().assertIsNotEnabled()
            onNodeWithTag("canvas-offline-keep-shared-note").assertIsNotEnabled()
            onNodeWithTag("canvas-offline-apply").performScrollTo().assertIsNotEnabled()
            onNodeWithTag("canvas-offline-refresh").performScrollTo().assertIsEnabled().performClick()
            onNodeWithTag("canvas-offline-dismiss").performScrollTo().assertIsEnabled().performClick()
            runOnIdle { assertEquals(listOf(CanvasOfflineUiEvent.Refresh, CanvasOfflineUiEvent.DismissReview), events) }
        }

    @Test
    fun `busy applying unavailable and disconnected reviews cannot emit editing effects`() =
        runComposeUiTest(effectContext = NoOfflineMotion) {
            val initial = canvasOfflinePreviewState()
            val review = requireNotNull(initial.review)
            val choices = mapOf("shared-note" to CanvasMergeChoice.USE_LOCAL)
            val ready = initial.copy(review = review.copy(choices = choices, resolution = CanvasMergePlanner.resolve(review.plan, choices)))
            val states =
                listOf(
                    ready.copy(isWorking = true),
                    ready.copy(review = requireNotNull(ready.review).copy(isApplying = true)),
                    ready.copy(available = false),
                    ready.copy(canReview = false),
                )
            val state = mutableStateOf(ready)
            val events = mutableListOf<CanvasOfflineUiEvent>()
            setContent { OfflineTestScene(state.value, events::add) }
            states.forEach { disabled ->
                runOnIdle { state.value = disabled }
                onNodeWithTag("canvas-offline-use-shared-note").performScrollTo().assertIsNotEnabled()
                onNodeWithTag("canvas-offline-keep-shared-note").assertIsNotEnabled()
                onNodeWithTag("canvas-offline-apply").performScrollTo().assertIsNotEnabled()
                onNodeWithTag("canvas-offline-refresh").performScrollTo().assertIsNotEnabled()
            }
            runOnIdle { assertTrue(events.isEmpty()) }
        }

    @Test
    fun `an unchanged copy can finish review without proposing a destructive change`() =
        runComposeUiTest(effectContext = NoOfflineMotion) {
            val base = mergeTestBase(mergeTestElement("note", "Unchanged"))
            val state = offlineReviewState(CanvasMergePlanner.plan(base, mergeTestFork(base), base))
            val events = mutableListOf<CanvasOfflineUiEvent>()
            setContent { OfflineTestScene(state, events::add) }
            onNodeWithText("No changes to bring back. Your copy will stay saved.").assertExists()
            onNodeWithText("Finish review").performScrollTo().assertIsEnabled().performClick()
            runOnIdle {
                assertTrue(requireNotNull(state.review).resolution.changes.isEmpty())
                assertEquals<List<CanvasOfflineUiEvent>>(listOf(CanvasOfflineUiEvent.Apply), events)
            }
        }

    @Test
    fun `a copy-list error allows Refresh before live review is available and obeys busy gating`() =
        runComposeUiTest(effectContext = NoOfflineMotion) {
            val initial =
                canvasOfflinePreviewState().copy(
                    review = null,
                    pending = emptyList(),
                    canCreate = false,
                    canReview = false,
                    error = "Saved copies could not be loaded.",
                )
            val state = mutableStateOf(initial)
            val events = mutableListOf<CanvasOfflineUiEvent>()
            setContent { OfflineTestScene(state.value, events::add) }
            onNodeWithTag("canvas-offline-error").assertExists()
            onNodeWithTag("canvas-offline-refresh").assertIsEnabled().performClick()
            runOnIdle { state.value = initial.copy(isWorking = true) }
            onNodeWithTag("canvas-offline-refresh").assertIsNotEnabled()
            runOnIdle { state.value = initial.copy(available = false) }
            onNodeWithTag("canvas-offline-refresh").assertIsNotEnabled()
            runOnIdle { state.value = initial.copy(error = null) }
            onNodeWithTag("canvas-offline-refresh").assertDoesNotExist()
            runOnIdle { assertEquals<List<CanvasOfflineUiEvent>>(listOf(CanvasOfflineUiEvent.Refresh), events) }
        }

    @Test
    fun `review pagination composes four changes at a time and keeps per-object choices on later pages`() =
        runComposeUiTest(effectContext = NoOfflineMotion) {
            val base = mergeTestBase()
            val local = mergeTestFork(base, (0..5).map { mergeTestElement("fresh-$it", "Private $it") })
            val state = mutableStateOf(offlineReviewState(CanvasMergePlanner.plan(base, local, base)))
            setContent { OfflineTestScene(state.value) { updateOfflineChoice(state, it) } }
            onNodeWithTag("canvas-offline-change-fresh-0").assertExists()
            onNodeWithTag("canvas-offline-change-fresh-3").assertExists()
            onNodeWithTag("canvas-offline-change-fresh-4").assertDoesNotExist()
            onNodeWithTag("canvas-offline-next").performScrollTo().assertIsEnabled().performClick()
            onNodeWithTag("canvas-offline-change-fresh-0").assertDoesNotExist()
            onNodeWithTag("canvas-offline-change-fresh-4").assertExists()
            onNodeWithTag("canvas-offline-next").performScrollTo().assertIsNotEnabled()
            onNodeWithTag("canvas-offline-keep-fresh-4").performScrollTo().performClick().assertIsSelected()
            onNodeWithTag("canvas-offline-previous").performScrollTo().assertIsEnabled().performClick()
            onNodeWithTag("canvas-offline-next").performScrollTo().performClick()
            onNodeWithTag("canvas-offline-keep-fresh-4").performScrollTo().assertIsSelected()
            runOnIdle {
                assertEquals(
                    5,
                    state.value.review
                        ?.resolution
                        ?.changes
                        ?.size,
                )
            }
        }

    private object NoOfflineMotion : MotionDurationScale {
        override val scaleFactor = 0f
    }
}

@Composable
private fun OfflineTestScene(
    state: CanvasOfflineUiState,
    onEvent: (CanvasOfflineUiEvent) -> Unit,
) {
    AppTheme {
        HuddleTheme {
            CanvasGlassScene {
                CanvasInspector(Modifier.size(350.dp, 720.dp)) { CanvasOfflinePanel(state, onEvent) }
            }
        }
    }
}

private fun updateOfflineChoice(
    state: MutableState<CanvasOfflineUiState>,
    event: CanvasOfflineUiEvent,
) {
    if (event !is CanvasOfflineUiEvent.Choose) return
    val review = requireNotNull(state.value.review)
    val choices = review.choices + (event.elementId to event.choice)
    state.value = state.value.copy(review = review.copy(choices = choices, resolution = CanvasMergePlanner.resolve(review.plan, choices)))
}

private fun offlineReviewState(plan: CanvasMergePlan): CanvasOfflineUiState {
    val sample = canvasOfflinePreviewState()
    val branch =
        sample.pending.single().copy(
            id = plan.local.id,
            sourceActivityId = plan.base.id,
            sourceDocumentId = plan.base.id,
            localRevision = plan.local.revision,
        )
    return sample.copy(pending = listOf(branch), review = CanvasOfflineReview(branch, plan, emptyMap(), CanvasMergePlanner.resolve(plan)))
}
