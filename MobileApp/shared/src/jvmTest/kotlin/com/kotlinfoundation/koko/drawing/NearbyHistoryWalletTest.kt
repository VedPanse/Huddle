package com.kotlinfoundation.koko.drawing

import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.MotionDurationScale
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.click
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToIndex
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.v2.runComposeUiTest
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import com.kotlinfoundation.koko.designsystem.theme.AppTheme
import com.kotlinfoundation.koko.domain.model.CanvasSavedWorkKind
import com.kotlinfoundation.koko.domain.model.CanvasSavedWorkSummary
import com.kotlinfoundation.koko.domain.model.HuddleHistorySummary
import com.kotlinfoundation.koko.domain.model.PeerProfile
import com.kotlinfoundation.koko.domain.model.canvas.CanvasDocument
import com.kotlinfoundation.koko.domain.model.drawing.DrawingBoard
import com.kotlinfoundation.koko.domain.model.drawing.Participant
import com.kotlinfoundation.koko.domain.model.nearby.NearbyPeopleState
import com.kotlinfoundation.koko.presentation.components.huddle.HuddleTheme
import com.kotlinfoundation.koko.presentation.components.huddle.OrbitalNearbyScene
import com.kotlinfoundation.koko.presentation.screens.huddle.HuddleStage
import com.kotlinfoundation.koko.presentation.screens.huddle.HuddleUiEvent
import com.kotlinfoundation.koko.presentation.screens.huddle.HuddleUiState
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** Real pointer hits exercise the overlap order; semantic clicks alone cannot prove wallet hit testing. */
@OptIn(ExperimentalTestApi::class)
class NearbyHistoryWalletTest {
    @Test
    fun `a folded private draft keeps its marker visible above the next cover`() =
        runComposeUiTest(effectContext = NoWalletMotion) {
            val draft = saved(0).copy(kind = CanvasSavedWorkKind.DRAFT)
            setContent { WalletFixture(walletState(listOf(draft, saved(1))), {}) }
            val marker =
                onNodeWithContentDescription("Private draft", useUnmergedTree = true)
                    .assertIsDisplayed()
                    .fetchSemanticsNode()
                    .boundsInRoot
            val next = onNodeWithTag("saved-canvas-board-1").fetchSemanticsNode().boundsInRoot
            assertTrue(marker.bottom <= next.top)
        }

    @Test
    fun `a narrow desktop keeps side by side grid cards by default`() =
        runComposeUiTest(effectContext = NoWalletMotion) {
            setContent {
                AppTheme {
                    HuddleTheme {
                        OrbitalNearbyScene(
                            walletState(listOf(saved(0), saved(1))),
                            {},
                            Modifier.size(390.dp, 844.dp),
                            grid = rememberLazyGridState(initialFirstVisibleItemIndex = 1),
                        )
                    }
                }
            }
            val first = onNodeWithTag("saved-canvas-board-0").fetchSemanticsNode().boundsInRoot
            val next = onNodeWithTag("saved-canvas-board-1").fetchSemanticsNode().boundsInRoot
            assertEquals(first.top, next.top)
            assertTrue(next.left > first.left)
        }

    @Test
    fun `touching exposed first and middle cards and the last face opens exactly their saved identity`() =
        runComposeUiTest(effectContext = NoWalletMotion) {
            val events = mutableListOf<HuddleUiEvent>()
            val state = walletState(listOf(saved(0), saved(1)), listOf(legacy("older")))
            setContent { WalletFixture(state, events::add) }
            onNodeWithTag("saved-canvas-board-0").performTouchInput { click(Offset(center.x, 28f)) }
            onNodeWithTag("saved-canvas-board-1").performTouchInput { click(Offset(center.x, 28f)) }
            onNodeWithTag("saved-huddle-older").performTouchInput { click(center) }
            assertEquals(
                listOf(
                    HuddleUiEvent.SavedCanvasSelected("board-0"),
                    HuddleUiEvent.SavedCanvasSelected("board-1"),
                    HuddleUiEvent.HistorySelected("older"),
                ),
                events,
            )
        }

    @Test
    fun `disabled wallet headers do not dispatch touches and become interactive when work completes`() =
        runComposeUiTest(effectContext = NoWalletMotion) {
            val events = mutableListOf<HuddleUiEvent>()
            var state by mutableStateOf(walletState(listOf(saved(0), saved(1), saved(2))).copy(isWorking = true))
            setContent { WalletFixture(state, events::add) }
            repeat(3) { index ->
                onNodeWithTag("saved-canvas-board-$index").assertIsNotEnabled().performTouchInput {
                    click(Offset(center.x, 28f))
                }
            }
            assertTrue(events.isEmpty())
            runOnIdle { state = state.copy(isWorking = false) }
            onNodeWithTag("saved-canvas-board-0").performTouchInput { click(Offset(center.x, 28f)) }
            assertEquals(listOf<HuddleUiEvent>(HuddleUiEvent.SavedCanvasSelected("board-0")), events)
        }

    @Test
    fun `older records remain reachable by scrolling beyond the initial wallet viewport`() =
        runComposeUiTest(effectContext = NoWalletMotion) {
            val events = mutableListOf<HuddleUiEvent>()
            setContent { WalletFixture(walletState(List(40, ::saved)), events::add) }
            onNodeWithTag("saved-canvas-board-39").assertDoesNotExist()
            onNodeWithTag("nearby-history-grid").performScrollToIndex(41)
            onNodeWithTag("saved-canvas-board-39").assertIsDisplayed().performTouchInput { click(center) }
            assertEquals(listOf<HuddleUiEvent>(HuddleUiEvent.SavedCanvasSelected("board-39")), events)
        }

    @Test
    fun `duplicate legacy records stay excluded and both page actions follow the complete wallet`() =
        runComposeUiTest(effectContext = NoWalletMotion) {
            val events = mutableListOf<HuddleUiEvent>()
            val state =
                walletState(listOf(saved(0)), listOf(legacy("board-0"), legacy("older")))
                    .copy(hasMoreCanvases = true, hasMoreHistory = true)
            setContent { WalletFixture(state, events::add) }
            onNodeWithTag("saved-huddle-board-0").assertDoesNotExist()
            onNodeWithTag("saved-huddle-older").assertIsDisplayed()
            onNodeWithText("Show more saved canvases").performScrollTo().performClick()
            onNodeWithText("Earlier huddles").performScrollTo().performClick()
            assertEquals(listOf<HuddleUiEvent>(HuddleUiEvent.LoadMoreCanvases, HuddleUiEvent.LoadMoreHistory), events)
        }

    @Test
    fun `enlarged text remains above the next exposed card and the full title stays accessible`() =
        runComposeUiTest(effectContext = NoWalletMotion) {
            val longTitle = "Everyone from our Wednesday evening sketching huddle"
            val state = walletState(listOf(saved(0).copy(title = longTitle), saved(1)))
            setContent { WalletFixture(state, {}, fontScale = 1.3f) }
            val title =
                onNodeWithTag(
                    "history-card-title-board-0",
                    useUnmergedTree = true,
                ).assertIsDisplayed().fetchSemanticsNode().boundsInRoot
            val first = onNodeWithTag("saved-canvas-board-0").fetchSemanticsNode().boundsInRoot
            val next = onNodeWithTag("saved-canvas-board-1").fetchSemanticsNode().boundsInRoot
            assertTrue(title.top >= first.top && title.bottom <= next.top, "A title must fit inside its exposed wallet header.")
            assertTrue(title.left >= first.left && title.right <= first.right)
        }

    private fun walletState(
        saved: List<CanvasSavedWorkSummary>,
        history: List<HuddleHistorySummary> = emptyList(),
    ) = HuddleUiState(
        stage = HuddleStage.NEARBY,
        nearby = NearbyPeopleState(profile = PeerProfile("ved", "Ved"), isLoadingProfile = false),
        savedCanvases = saved,
        history = history,
    )

    private fun saved(index: Int) =
        CanvasSavedWorkSummary(
            id = "board-$index",
            title = "Sketches $index",
            kind = CanvasSavedWorkKind.HUDDLE,
            ownerId = "ved",
            participants = listOf(Participant("ved", "Ved")),
            elementCount = 0,
            startedAtEpochMillis = 0,
            updatedAtEpochMillis = index + 1L,
            preview = CanvasDocument(),
        )

    private fun legacy(id: String) =
        HuddleHistorySummary(
            id = id,
            title = "Earlier sketches",
            participants = listOf(Participant("ved", "Ved")),
            preview = DrawingBoard(),
            strokeCount = 0,
            startedAtEpochMillis = 0,
            updatedAtEpochMillis = 1,
        )
}

@Composable
private fun WalletFixture(
    state: HuddleUiState,
    onEvent: (HuddleUiEvent) -> Unit,
    fontScale: Float = 1f,
) {
    CompositionLocalProvider(LocalDensity provides Density(1f, fontScale)) {
        AppTheme {
            HuddleTheme {
                OrbitalNearbyScene(
                    state,
                    onEvent,
                    Modifier.size(390.dp, 844.dp),
                    grid = rememberLazyGridState(initialFirstVisibleItemIndex = 1),
                    walletHistory = true,
                )
            }
        }
    }
}

private object NoWalletMotion : MotionDurationScale {
    override val scaleFactor = 0f
}
