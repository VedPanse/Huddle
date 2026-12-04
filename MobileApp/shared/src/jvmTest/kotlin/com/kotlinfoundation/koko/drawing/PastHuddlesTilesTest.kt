package com.kotlinfoundation.koko.drawing

import androidx.compose.foundation.layout.width
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.MotionDurationScale
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToIndex
import androidx.compose.ui.test.v2.runComposeUiTest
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
import com.kotlinfoundation.koko.presentation.components.huddle.CanvasSavedWorkCard
import com.kotlinfoundation.koko.presentation.components.huddle.HuddleTheme
import com.kotlinfoundation.koko.presentation.screens.huddle.HuddleScreen
import com.kotlinfoundation.koko.presentation.screens.huddle.HuddleStage
import com.kotlinfoundation.koko.presentation.screens.huddle.HuddleUiEvent
import com.kotlinfoundation.koko.presentation.screens.huddle.HuddleUiState
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** History stays an archive picker while its tile decoration remains independent of saved identity. */
@OptIn(ExperimentalTestApi::class)
class PastHuddlesTilesTest {
    @Test
    fun `history removes private creation but keeps the home action and full accessible board title`() =
        runComposeUiTest(effectContext = NoHistoryMotion) {
            val work = savedWork(title = "A very long title for the board we made with everyone after the workshop")
            val events = mutableListOf<HuddleUiEvent>()
            setContent { AppTheme { HuddleScreen(nearbyState(work), events::add) } }
            onNodeWithText("Start a private canvas").assertIsDisplayed()
            onNodeWithTag("nearby-history-grid").performScrollToIndex(1)
            onNodeWithText("New private canvas").assertDoesNotExist()
            onNodeWithContentDescription("Open ${work.title}").performScrollTo().performClick()
            assertEquals(listOf<HuddleUiEvent>(HuddleUiEvent.SavedCanvasSelected(work.id)), events)
        }

    @Test
    fun `busy history cannot open a saved board and becomes available after work completes`() =
        runComposeUiTest(effectContext = NoHistoryMotion) {
            val work = savedWork()
            var state by mutableStateOf(nearbyState(work).copy(isWorking = true))
            val events = mutableListOf<HuddleUiEvent>()
            setContent { AppTheme { HuddleScreen(state, events::add) } }
            onNodeWithTag("nearby-history-grid").performScrollToIndex(1)
            onNodeWithTag("saved-canvas-${work.id}").assertIsNotEnabled()
            assertTrue(events.isEmpty())
            runOnIdle { state = state.copy(isWorking = false) }
            onNodeWithTag("saved-canvas-${work.id}").performClick()
            assertEquals(listOf<HuddleUiEvent>(HuddleUiEvent.SavedCanvasSelected(work.id)), events)
        }

    @Test
    fun `legacy history keeps its own archive selection event`() =
        runComposeUiTest(effectContext = NoHistoryMotion) {
            val history =
                HuddleHistorySummary(
                    id = "legacy-board",
                    title = "Our earlier sketches",
                    participants = listOf(Participant("ved", "Ved")),
                    preview = DrawingBoard(),
                    strokeCount = 0,
                    startedAtEpochMillis = 0,
                    updatedAtEpochMillis = 1,
                )
            val events = mutableListOf<HuddleUiEvent>()
            setContent { AppTheme { HuddleScreen(nearbyState().copy(history = listOf(history)), events::add) } }
            onNodeWithTag("nearby-history-grid").performScrollToIndex(1)
            onNodeWithContentDescription("Open saved huddle: ${history.title}").performScrollTo().performClick()
            assertEquals(listOf<HuddleUiEvent>(HuddleUiEvent.HistorySelected(history.id)), events)
        }

    @Test
    fun `private drafts keep a compact distinction without repeated saved huddle copy`() =
        runComposeUiTest {
            setContent {
                AppTheme {
                    HuddleTheme {
                        CanvasSavedWorkCard(
                            savedWork().copy(kind = CanvasSavedWorkKind.DRAFT),
                            {},
                            enabled = true,
                            modifier = Modifier.width(220.dp),
                        )
                    }
                }
            }
            onNodeWithContentDescription("Private draft").assertIsDisplayed()
            onNodeWithText("Saved huddle").assertDoesNotExist()
        }

    private fun nearbyState(work: CanvasSavedWorkSummary? = null) =
        HuddleUiState(
            stage = HuddleStage.NEARBY,
            nearby = NearbyPeopleState(profile = PeerProfile("ved", "Ved"), isLoadingProfile = false),
            savedCanvases = listOfNotNull(work),
        )

    private fun savedWork(title: String = "Sunday sketches") =
        CanvasSavedWorkSummary(
            id = "saved-board",
            title = title,
            kind = CanvasSavedWorkKind.HUDDLE,
            ownerId = "ved",
            participants = listOf(Participant("ved", "Ved")),
            elementCount = 0,
            startedAtEpochMillis = 0,
            updatedAtEpochMillis = 1,
            preview = CanvasDocument(),
        )
}

private object NoHistoryMotion : MotionDurationScale {
    override val scaleFactor = 0f
}
