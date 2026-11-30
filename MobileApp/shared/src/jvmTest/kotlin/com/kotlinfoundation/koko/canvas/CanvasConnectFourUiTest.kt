package com.kotlinfoundation.koko.canvas

import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.MotionDurationScale
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.v2.runComposeUiTest
import androidx.compose.ui.unit.dp
import com.kotlinfoundation.koko.designsystem.theme.AppTheme
import com.kotlinfoundation.koko.domain.model.canvas.CanvasBounds
import com.kotlinfoundation.koko.domain.model.canvas.CanvasConnectFour
import com.kotlinfoundation.koko.domain.model.canvas.CanvasContent
import com.kotlinfoundation.koko.domain.model.canvas.CanvasDocument
import com.kotlinfoundation.koko.domain.model.canvas.CanvasElement
import com.kotlinfoundation.koko.domain.model.canvas.CanvasWidgetAction
import com.kotlinfoundation.koko.presentation.components.canvas.CanvasWidgetCard
import com.kotlinfoundation.koko.presentation.components.huddle.HuddleTheme
import com.kotlinfoundation.koko.presentation.screens.canvasworkspace.CanvasPersonUiState
import com.kotlinfoundation.koko.presentation.screens.canvasworkspace.CanvasWorkspaceSharedState
import com.kotlinfoundation.koko.presentation.screens.canvasworkspace.CanvasWorkspaceUiEvent
import com.kotlinfoundation.koko.presentation.screens.canvasworkspace.CanvasWorkspaceUiState
import kotlin.test.Test
import kotlin.test.assertEquals

/** Exercises the actual card's admission/read-only gate, not a duplicated rule in a test renderer. */
@OptIn(ExperimentalTestApi::class)
class CanvasConnectFourUiTest {
    @Test
    fun `joining an open seat emits a typed action for this game only`() =
        runComposeUiTest(effectContext = NoGameMotion) {
            val events = mutableListOf<CanvasWorkspaceUiEvent>()
            setContent { GameCard(CanvasConnectFour(), onEvent = events::add) }
            onNodeWithText("Waiting for another player").assertIsDisplayed()
            onNodeWithTag("connect-four-join-$GAME_ID").assertIsEnabled().performClick()
            assertEquals(
                listOf<CanvasWorkspaceUiEvent>(
                    CanvasWorkspaceUiEvent.WidgetAction(GAME_ID, CanvasWidgetAction.JoinConnectFour, GAME_VERSION),
                ),
                events,
            )
            repeat(CanvasConnectFour.COLUMNS) { onNodeWithTag("connect-four-column-$it").assertIsNotEnabled() }
        }

    @Test
    fun `only the current seated player can choose a free column`() =
        runComposeUiTest(effectContext = NoGameMotion) {
            val events = mutableListOf<CanvasWorkspaceUiEvent>()
            var userId by mutableStateOf("ved")
            var game by mutableStateOf(CanvasConnectFour(listOf("ved", "mia")))
            var version by mutableStateOf(GAME_VERSION)
            setContent { GameCard(game, userId = userId, version = version, onEvent = events::add) }
            onNodeWithText("Your turn").assertIsDisplayed()
            repeat(CanvasConnectFour.COLUMNS) { onNodeWithTag("connect-four-column-$it").assertIsEnabled() }
            onNodeWithContentDescription("Drop a disc in column 4").performClick()

            runOnIdle { userId = "mia" }
            onNodeWithText("Ved’s turn").assertIsDisplayed()
            repeat(CanvasConnectFour.COLUMNS) { onNodeWithTag("connect-four-column-$it").assertIsNotEnabled() }

            runOnIdle {
                game = game.play("ved", 3)
                version++
            }
            onNodeWithText("Your turn").assertIsDisplayed()
            repeat(CanvasConnectFour.COLUMNS) { onNodeWithTag("connect-four-column-$it").assertIsEnabled() }
            onNodeWithContentDescription("Drop a disc in column 5").performClick()
            assertEquals(
                listOf<CanvasWorkspaceUiEvent>(
                    CanvasWorkspaceUiEvent.WidgetAction(GAME_ID, CanvasWidgetAction.PlayConnectFour(3), GAME_VERSION),
                    CanvasWorkspaceUiEvent.WidgetAction(GAME_ID, CanvasWidgetAction.PlayConnectFour(4), GAME_VERSION + 1),
                ),
                events,
            )
        }

    @Test
    fun `an observer cannot play or reset somebody else's active game`() =
        runComposeUiTest(effectContext = NoGameMotion) {
            val events = mutableListOf<CanvasWorkspaceUiEvent>()
            setContent { GameCard(CanvasConnectFour(listOf("ved", "mia")), userId = "observer", onEvent = events::add) }
            repeat(CanvasConnectFour.COLUMNS) { onNodeWithTag("connect-four-column-$it").assertIsNotEnabled() }
            onNodeWithTag("connect-four-new-$GAME_ID").assertIsNotEnabled()
            onNodeWithText("Join game").assertDoesNotExist()
            assertEquals(emptyList(), events)
        }

    @Test
    fun `read-only and disconnected cards disable seats and turns`() =
        runComposeUiTest(effectContext = NoGameMotion) {
            var readOnly by mutableStateOf(true)
            var connected by mutableStateOf(true)
            var game by mutableStateOf(CanvasConnectFour())
            val events = mutableListOf<CanvasWorkspaceUiEvent>()
            setContent { GameCard(game, readOnly = readOnly, connected = connected, onEvent = events::add) }
            onNodeWithTag("connect-four-join-$GAME_ID").assertIsNotEnabled()

            runOnIdle { game = CanvasConnectFour(listOf("ved", "mia")) }
            repeat(CanvasConnectFour.COLUMNS) { onNodeWithTag("connect-four-column-$it").assertIsNotEnabled() }
            onNodeWithTag("connect-four-new-$GAME_ID").assertIsNotEnabled()
            runOnIdle {
                readOnly = false
                connected = false
            }
            repeat(CanvasConnectFour.COLUMNS) { onNodeWithTag("connect-four-column-$it").assertIsNotEnabled() }
            onNodeWithTag("connect-four-new-$GAME_ID").assertIsNotEnabled()
            runOnIdle { game = CanvasConnectFour() }
            onNodeWithTag("connect-four-join-$GAME_ID").assertIsNotEnabled()
            assertEquals(emptyList(), events)
        }

    @Test
    fun `a full column stays disabled while other columns remain playable`() =
        runComposeUiTest(effectContext = NoGameMotion) {
            val game = CanvasConnectFour(listOf("ved", "mia"), List(CanvasConnectFour.ROWS) { 0 })
            setContent { GameCard(game) }
            onNodeWithTag("connect-four-column-0").assertIsNotEnabled()
            (1 until CanvasConnectFour.COLUMNS).forEach { onNodeWithTag("connect-four-column-$it").assertIsEnabled() }
            onNodeWithText("Your turn").assertIsDisplayed()
        }

    @Test
    fun `a finished board announces its winner disables drops and allows a new game`() =
        runComposeUiTest(effectContext = NoGameMotion) {
            val events = mutableListOf<CanvasWorkspaceUiEvent>()
            val won = CanvasConnectFour(listOf("ved", "mia"), listOf(0, 1, 0, 1, 0, 1, 0))
            setContent { GameCard(won, userId = "observer", onEvent = events::add) }
            onNodeWithText("Ved wins").assertIsDisplayed()
            repeat(CanvasConnectFour.COLUMNS) { onNodeWithTag("connect-four-column-$it").assertIsNotEnabled() }
            onNodeWithTag("connect-four-new-$GAME_ID").assertIsEnabled().performClick()
            assertEquals(
                listOf<CanvasWorkspaceUiEvent>(
                    CanvasWorkspaceUiEvent.WidgetAction(GAME_ID, CanvasWidgetAction.ResetConnectFour, GAME_VERSION),
                ),
                events,
            )
        }

    @Composable
    private fun GameCard(
        game: CanvasConnectFour,
        userId: String = "ved",
        readOnly: Boolean = false,
        connected: Boolean = true,
        version: Long = GAME_VERSION,
        onEvent: (CanvasWorkspaceUiEvent) -> Unit = {},
    ) {
        val element = CanvasElement(GAME_ID, "ved", CanvasBounds(0.0, 0.0, 420.0, 560.0), CanvasContent.Widget(game), version = version)
        val state =
            CanvasWorkspaceUiState(
                shared =
                    CanvasWorkspaceSharedState(
                        document = CanvasDocument(revision = version, elements = listOf(element)),
                        userId = userId,
                        people = listOf(CanvasPersonUiState("ved", "Ved"), CanvasPersonUiState("mia", "Mia")),
                        isConnected = connected,
                        readOnly = readOnly,
                    ),
            )
        AppTheme {
            HuddleTheme { CanvasWidgetCard(element, game, Modifier.width(320.dp), state, onEvent) }
        }
    }

    private object NoGameMotion : MotionDurationScale {
        override val scaleFactor = 0f
    }

    private companion object {
        const val GAME_ID = "test-four"
        const val GAME_VERSION = 42L
    }
}
