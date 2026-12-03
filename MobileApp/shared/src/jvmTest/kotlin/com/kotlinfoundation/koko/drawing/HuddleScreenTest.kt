package com.kotlinfoundation.koko.drawing

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isDialog
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.v2.runComposeUiTest
import com.kotlinfoundation.koko.designsystem.theme.AppTheme
import com.kotlinfoundation.koko.domain.model.HuddleHistory
import com.kotlinfoundation.koko.domain.model.HuddleHistorySummary
import com.kotlinfoundation.koko.domain.model.OrbColor
import com.kotlinfoundation.koko.domain.model.PeerProfile
import com.kotlinfoundation.koko.domain.model.drawing.DrawingBoard
import com.kotlinfoundation.koko.domain.model.drawing.DrawingPoint
import com.kotlinfoundation.koko.domain.model.drawing.DrawingRoomState
import com.kotlinfoundation.koko.domain.model.drawing.DrawingStroke
import com.kotlinfoundation.koko.domain.model.drawing.Participant
import com.kotlinfoundation.koko.domain.model.drawing.RoomConnectionStatus
import com.kotlinfoundation.koko.domain.model.nearby.NearbyInvitation
import com.kotlinfoundation.koko.domain.model.nearby.NearbyPeopleState
import com.kotlinfoundation.koko.domain.model.nearby.NearbyPerson
import com.kotlinfoundation.koko.presentation.screens.canvasworkspace.CanvasWorkspaceSharedState
import com.kotlinfoundation.koko.presentation.screens.canvasworkspace.CanvasWorkspaceUiState
import com.kotlinfoundation.koko.presentation.screens.huddle.HuddleScreen
import com.kotlinfoundation.koko.presentation.screens.huddle.HuddleStage
import com.kotlinfoundation.koko.presentation.screens.huddle.HuddleUiEvent
import com.kotlinfoundation.koko.presentation.screens.huddle.HuddleUiState
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** Verifies the real pure screen, independent of dependency injection and a live socket. */
@OptIn(ExperimentalTestApi::class)
class HuddleScreenTest {
    @Test
    fun `room input has an accessible label and emits the entered address`() =
        runComposeUiTest {
            val events = mutableListOf<HuddleUiEvent>()
            val address = "huddle://192.168.1.42:49152/0123456789abcdef0123456789abcdef"
            setContent { AppTheme { HuddleScreen(HuddleUiState(stage = HuddleStage.JOIN), { events += it }) } }

            onNodeWithContentDescription("Room address").performTextInput(address)

            assertTrue(events.contains(HuddleUiEvent.ConnectionTextChanged(address)))
        }

    @Test
    fun `named brush controls emit the selected drawing color`() =
        runComposeUiTest {
            val events = mutableListOf<HuddleUiEvent>()
            setContent {
                AppTheme {
                    HuddleScreen(
                        HuddleUiState(
                            stage = HuddleStage.CANVAS,
                            room = DrawingRoomState(status = RoomConnectionStatus.CONNECTED),
                        ),
                        {
                            events +=
                                it
                        },
                    )
                }
            }

            onNodeWithContentDescription("Cobalt · Brush color 3").performClick()

            assertEquals(listOf<HuddleUiEvent>(HuddleUiEvent.ColorSelected(HuddleUiState.BRUSH_COLORS[2])), events)
        }

    @Test
    fun `a room address is required to join and hosting is desktop only`() =
        runComposeUiTest {
            setContent { AppTheme { HuddleScreen(HuddleUiState(stage = HuddleStage.JOIN, canHost = false), {}) } }
            onNodeWithText("Join room").assertIsNotEnabled()
            onNodeWithText("Create room").assertDoesNotExist()
        }

    @Test
    fun `entry requests joining while room creation requires its name dialog`() =
        runComposeUiTest {
            val events = mutableListOf<HuddleUiEvent>()
            setContent {
                AppTheme {
                    HuddleScreen(
                        HuddleUiState(canHost = true, connectionText = "huddle://192.168.1.5:45454/example"),
                        { events += it },
                    )
                }
            }
            onNodeWithText("Join with an invite").assertIsEnabled().performScrollTo().performClick()
            onNodeWithText("Create room").assertIsEnabled().performScrollTo().performClick()
            assertEquals(listOf<HuddleUiEvent>(HuddleUiEvent.OpenJoin), events)
            onNode(hasText("Create room") and hasClickAction() and hasAnyAncestor(isDialog())).performClick()
            assertEquals(listOf(HuddleUiEvent.OpenJoin, HuddleUiEvent.Host), events)
        }

    @Test
    fun `disconnected room retains the canvas but prevents new drawing`() =
        runComposeUiTest {
            setContent {
                AppTheme {
                    HuddleScreen(
                        HuddleUiState(
                            stage = HuddleStage.CANVAS,
                            room =
                                DrawingRoomState(
                                    status = RoomConnectionStatus.DISCONNECTED,
                                    participantId = "sam",
                                    participants = listOf(Participant("sam", "Sam")),
                                ),
                        ),
                        {
                        },
                    )
                }
            }
            onNodeWithTag("huddle_canvas").assertIsNotEnabled()
            onNodeWithText("Reconnect").assertIsEnabled()
            onNodeWithText("Your canvas is still here.").assertExists()
        }

    @Test
    fun `non hosts cannot clear the shared canvas`() =
        runComposeUiTest {
            setContent {
                AppTheme {
                    HuddleScreen(
                        HuddleUiState(stage = HuddleStage.CANVAS, room = DrawingRoomState(status = RoomConnectionStatus.CONNECTED)),
                        {},
                    )
                }
            }
            onNodeWithContentDescription("Clear canvas").assertDoesNotExist()
        }

    @Test
    fun `host clearing requires confirmation before emitting intent`() =
        runComposeUiTest {
            val events = mutableListOf<HuddleUiEvent>()
            val stroke = DrawingStroke("stroke", "author", 0xFF25213D, 0.006f, listOf(DrawingPoint(0.5f, 0.5f)))
            setContent {
                AppTheme {
                    HuddleScreen(
                        HuddleUiState(
                            stage = HuddleStage.CANVAS,
                            room =
                                DrawingRoomState(
                                    status = RoomConnectionStatus.CONNECTED,
                                    isHost = true,
                                    board = DrawingBoard(strokes = listOf(stroke)),
                                ),
                        ),
                        { events += it },
                    )
                }
            }
            onNodeWithContentDescription("Clear canvas").performClick()
            assertTrue(events.isEmpty())
            onNodeWithText("Clear the shared canvas?").assertExists()
            onNodeWithText("Cancel").performClick()
            assertTrue(events.isEmpty())
            onNodeWithContentDescription("Clear canvas").performClick()
            onNodeWithText("Clear canvas").performClick()
            assertEquals(listOf<HuddleUiEvent>(HuddleUiEvent.ClearBoard), events)
        }

    @Test
    fun `drawing emits normalized points and finishes the gesture`() =
        runComposeUiTest {
            val events = mutableListOf<HuddleUiEvent>()
            setContent {
                AppTheme {
                    HuddleScreen(
                        HuddleUiState(stage = HuddleStage.CANVAS, room = DrawingRoomState(status = RoomConnectionStatus.CONNECTED)),
                        { events += it },
                    )
                }
            }
            onNodeWithTag("huddle_canvas").performTouchInput {
                down(Offset(width * 0.25f, height * 0.25f))
                moveTo(Offset(width * 0.75f, height * 0.75f))
                up()
            }
            val start = events.filterIsInstance<HuddleUiEvent.StrokeStarted>().single()
            assertEquals(0.25f, start.point.x, 0.01f)
            assertEquals(0.25f, start.point.y, 0.01f)
            val moves = events.filterIsInstance<HuddleUiEvent.StrokeMoved>()
            assertTrue(moves.isNotEmpty())
            assertTrue(moves.all { it.point.x in 0f..1f && it.point.y in 0f..1f })
            assertEquals(HuddleUiEvent.StrokeEnded, events.last())
        }

    @Test
    fun `room admission requires opening the canvas before drawing`() =
        runComposeUiTest {
            val events = mutableListOf<HuddleUiEvent>()
            setContent {
                AppTheme {
                    HuddleScreen(
                        HuddleUiState(
                            stage = HuddleStage.ROOM,
                            room = DrawingRoomState(status = RoomConnectionStatus.CONNECTED),
                        ),
                        {
                            events +=
                                it
                        },
                    )
                }
            }
            onNodeWithTag("huddle_canvas").assertDoesNotExist()
            onNodeWithText("Connected locally").assertDoesNotExist()
            onNodeWithText("LOCAL / READY").assertDoesNotExist()
            onNodeWithText("Open the canvas").performScrollTo().performClick()
            assertEquals(listOf<HuddleUiEvent>(HuddleUiEvent.OpenCanvas), events)
        }

    @Test
    fun `tools expose an accessible width slider and back action`() =
        runComposeUiTest {
            val events = mutableListOf<HuddleUiEvent>()
            setContent {
                AppTheme {
                    HuddleScreen(
                        HuddleUiState(
                            stage = HuddleStage.TOOLS,
                            room = DrawingRoomState(status = RoomConnectionStatus.CONNECTED),
                        ),
                        {
                            events +=
                                it
                        },
                    )
                }
            }
            onNodeWithContentDescription("Brush width").performSemanticsAction(SemanticsActions.SetProgress) { it(0.012f) }
            onNodeWithText("Back to canvas").performClick()
            assertTrue(events.contains(HuddleUiEvent.BrushWidthChanged(0.012f)))
            assertEquals(HuddleUiEvent.OpenCanvas, events.last())
        }

    @Test
    fun `accepted room action failures stay visible above the canvas`() =
        runComposeUiTest {
            setContent {
                AppTheme {
                    HuddleScreen(
                        HuddleUiState(
                            stage = HuddleStage.CANVAS,
                            actionError = "The canvas is full.",
                            room = DrawingRoomState(status = RoomConnectionStatus.CONNECTED),
                        ),
                        {
                        },
                    )
                }
            }
            onNodeWithText("The canvas is full.").assertExists()
        }

    @Test
    fun `nearby home renders only supplied people and selects their native endpoint`() =
        runComposeUiTest {
            val events = mutableListOf<HuddleUiEvent>()
            val alex = NearbyPerson("native-alex", PeerProfile("profile-alex", "Alex"))
            setContent {
                AppTheme {
                    HuddleScreen(
                        nearbyState().copy(nearby = nearbyState().nearby!!.copy(people = listOf(alex))),
                        {
                            events +=
                                it
                        },
                    )
                }
            }

            onNodeWithText("NEARBY").assertDoesNotExist()
            onNodeWithContentDescription("Huddle with Alex").assertIsEnabled().performClick()
            onNodeWithContentDescription("Huddle with Mia").assertDoesNotExist()
            onNodeWithText("Join with an invite").assertDoesNotExist()
            onNodeWithText("Connected locally").assertDoesNotExist()
            assertEquals(listOf<HuddleUiEvent>(HuddleUiEvent.PeerSelected("native-alex")), events)
        }

    @Test
    fun `Bluetooth failures show recovery advice instead of native diagnostics`() =
        runComposeUiTest {
            val nativeMessage = "Bluetooth advertising failed: NSError domain 17"
            val state = nearbyState()
            setContent {
                AppTheme {
                    HuddleScreen(
                        state.copy(nearby = state.nearby!!.copy(error = nativeMessage)),
                        {},
                    )
                }
            }
            onNodeWithText("Huddle needs a moment").assertExists()
            onNodeWithText("A nearby connection was interrupted. Keep Huddle open on both devices.").assertExists()
            onNodeWithText(nativeMessage).assertDoesNotExist()
            onNodeWithText("Try again").assertExists()
            onNodeWithText("Open settings").assertDoesNotExist()
        }

    @Test
    fun `an empty nearby list stays empty and offers profile editing`() =
        runComposeUiTest {
            val events = mutableListOf<HuddleUiEvent>()
            setContent { AppTheme { HuddleScreen(nearbyState(), { events += it }) } }

            onNodeWithText("Your people, right here.").assertDoesNotExist()
            onNodeWithText("Ved").performClick()
            assertEquals(listOf<HuddleUiEvent>(HuddleUiEvent.EditProfile), events)
        }

    @Test
    fun `already invited peers cannot receive duplicate UI invitations`() =
        runComposeUiTest {
            val alex = NearbyPerson("native-alex", PeerProfile("profile-alex", "Alex"))
            val state = nearbyState()
            setContent {
                AppTheme {
                    HuddleScreen(
                        state.copy(nearby = state.nearby!!.copy(people = listOf(alex), outgoingInvitations = setOf(alex.endpointId))),
                        {},
                    )
                }
            }

            onNodeWithContentDescription("Huddle with Alex").assertIsNotEnabled().assertTextContains("Invitation sent")
        }

    @Test
    fun `native activity invitations require explicit acceptance`() =
        runComposeUiTest {
            val events = mutableListOf<HuddleUiEvent>()
            val alex = NearbyPerson("native-alex", PeerProfile("profile-alex", "Alex"))
            val state = nearbyState()
            setContent {
                AppTheme {
                    HuddleScreen(
                        state.copy(nearby = state.nearby!!.copy(invitation = NearbyInvitation("invite-alex", alex))),
                        {
                            events +=
                                it
                        },
                    )
                }
            }

            onNodeWithText("Alex wants to huddle.").assertExists()
            assertTrue(events.isEmpty())
            onNodeWithText("Start together").performClick()
            assertEquals(listOf<HuddleUiEvent>(HuddleUiEvent.PeerInvitationAccepted("invite-alex")), events)
        }

    @Test
    fun `first profile setup is a full page and saves a chosen name without a room address`() =
        runComposeUiTest {
            val events = mutableListOf<HuddleUiEvent>()
            setContent {
                AppTheme {
                    HuddleScreen(
                        HuddleUiState(
                            stage = HuddleStage.NEARBY,
                            nearby = NearbyPeopleState(isLoadingProfile = false),
                            displayName = "Ved",
                        ),
                        {
                            events +=
                                it
                        },
                    )
                }
            }

            onNodeWithText("Your profile").assertExists()
            onNodeWithTag("huddle-profile-page").assertIsDisplayed()
            onAllNodes(isDialog()).assertCountEquals(0)
            onNodeWithText("NEARBY").assertDoesNotExist()
            onNodeWithText("Edit your profile").assertDoesNotExist()
            onNodeWithText("Past huddles ↓").assertDoesNotExist()
            onNodeWithText("Cancel").assertDoesNotExist()
            onNodeWithContentDescription("Room address").assertDoesNotExist()
            onNodeWithText("Save profile").performScrollTo().assertIsEnabled().performClick()
            assertEquals(listOf<HuddleUiEvent>(HuddleUiEvent.SaveProfile), events)
        }

    @Test
    fun `nearby permission recovery uses the app permission callbacks`() =
        runComposeUiTest {
            var requests = 0
            var settings = 0
            setContent {
                AppTheme {
                    HuddleScreen(
                        nearbyState(),
                        {
                        },
                        needsNetworkPermission = true,
                        onRequestNetworkPermission = {
                            requests++
                        },
                        onOpenNetworkSettings = { settings++ },
                    )
                }
            }

            onNodeWithText("Allow nearby devices").performClick()
            onNodeWithText("Open settings").performClick()
            assertEquals(1, requests)
            assertEquals(1, settings)
        }

    @Test
    fun `native host invites open nearby people without exposing room codes`() =
        runComposeUiTest {
            val events = mutableListOf<HuddleUiEvent>()
            val state =
                nearbyState().copy(
                    stage = HuddleStage.ROOM,
                    room = DrawingRoomState(status = RoomConnectionStatus.CONNECTED, isHost = true),
                )
            setContent { AppTheme { HuddleScreen(state, { events += it }) } }

            onNodeWithText("Invite people").performScrollTo().performClick()
            assertEquals(listOf<HuddleUiEvent>(HuddleUiEvent.OpenNearby), events)
            onNodeWithText("Copy room link").assertDoesNotExist()
            onNodeWithContentDescription("Room address").assertDoesNotExist()
        }

    @Test
    fun `unsupported native platforms do not force a profile or permission prompt`() =
        runComposeUiTest {
            setContent {
                AppTheme {
                    HuddleScreen(
                        HuddleUiState(
                            stage = HuddleStage.NEARBY,
                            nearby = NearbyPeopleState(isLoadingProfile = false, isSupported = false),
                        ),
                        {},
                    )
                }
            }

            onNodeWithText("Nearby isn’t available on this device yet.").assertExists()
            onNodeWithText("Your profile").assertDoesNotExist()
            onNodeWithText("Allow nearby devices").assertDoesNotExist()
        }

    @Test
    fun `unsupported nearby has an immediate private canvas action without inventing a connection`() =
        runComposeUiTest {
            val events = mutableListOf<HuddleUiEvent>()
            val state = HuddleUiState(stage = HuddleStage.NEARBY, nearby = NearbyPeopleState(isLoadingProfile = false, isSupported = false))
            setContent { HuddleScreen(state, { events += it }) }
            onNodeWithTag("nearby-private-canvas").assertIsDisplayed().assertIsEnabled().performClick()
            assertEquals(listOf<HuddleUiEvent>(HuddleUiEvent.NewPrivateCanvas), events)
            assertTrue(!state.isConnected)
            onNodeWithText("Create huddle").assertDoesNotExist()
        }

    @Test
    fun `unsupported nearby keeps local profile editing available without radio permission`() =
        runComposeUiTest {
            val events = mutableListOf<HuddleUiEvent>()
            val state = nearbyState()
            setContent {
                AppTheme {
                    HuddleScreen(state.copy(nearby = state.nearby!!.copy(isSupported = false)), events::add)
                }
            }

            onNodeWithText("Nearby isn’t available on this device yet.").assertExists()
            onNodeWithText("Ved").assertIsDisplayed().assertIsEnabled().performClick()
            assertEquals(listOf<HuddleUiEvent>(HuddleUiEvent.EditProfile), events)
            onNodeWithText("Allow nearby devices").assertDoesNotExist()
            onNodeWithText("Create huddle").assertDoesNotExist()
        }

    @Test
    fun `profile icon choices emit the selected identity color`() =
        runComposeUiTest {
            val events = mutableListOf<HuddleUiEvent>()
            setContent { AppTheme { HuddleScreen(nearbyState().copy(isEditingProfile = true, displayName = "Ved"), { events += it }) } }

            onNodeWithText("Your icon").assertExists()
            onNodeWithContentDescription("Lava").assertIsEnabled().performClick()
            assertEquals(listOf<HuddleUiEvent>(HuddleUiEvent.ProfileOrbColorSelected(OrbColor.LAVA)), events)
        }

    @Test
    fun `past huddles scroll reveals supplied local history and opens its saved identity`() =
        runComposeUiTest {
            val events = mutableListOf<HuddleUiEvent>()
            val history = savedHistory()
            val summary =
                HuddleHistorySummary(
                    history.id,
                    history.title,
                    history.participants,
                    history.board,
                    history.board.strokes.size,
                    history.startedAtEpochMillis,
                    history.updatedAtEpochMillis,
                )
            setContent { AppTheme { HuddleScreen(nearbyState().copy(history = listOf(summary)), { events += it }) } }

            onNodeWithText("Your people, right here.").assertDoesNotExist()
            onNodeWithText("Past huddles ↓").performClick()
            onNodeWithContentDescription("Open saved huddle: Studio with Alex").performScrollTo().performClick()
            assertEquals(listOf<HuddleUiEvent>(HuddleUiEvent.HistorySelected(history.id)), events)
        }

    @Test
    fun `saved huddles expose a read only canvas and a return action without editing tools`() =
        runComposeUiTest {
            val events = mutableListOf<HuddleUiEvent>()
            val state = nearbyState().copy(stage = HuddleStage.HISTORY, selectedHistory = savedHistory())
            assertTrue(state.canGoBack)
            setContent { AppTheme { HuddleScreen(state, { events += it }) } }

            onNodeWithText("SAVED HUDDLE").assertExists()
            onNodeWithText("Studio with Alex").assertExists()
            onNodeWithTag("huddle_canvas").assertIsNotEnabled().performTouchInput {
                down(Offset(width * .5f, height * .5f))
                up()
            }
            onNodeWithContentDescription("Tools").assertDoesNotExist()
            onNodeWithContentDescription("Clear canvas").assertDoesNotExist()
            onNodeWithContentDescription("Cobalt · Brush color 3").assertDoesNotExist()
            assertTrue(events.isEmpty())
            onNodeWithContentDescription("Back").assertIsEnabled().performClick()
            assertEquals(listOf<HuddleUiEvent>(HuddleUiEvent.Back), events)
        }

    @Test
    fun `earlier history requests the next local page without reopening an activity`() =
        runComposeUiTest {
            val events = mutableListOf<HuddleUiEvent>()
            val history = savedHistory()
            val summary =
                HuddleHistorySummary(
                    history.id,
                    history.title,
                    history.participants,
                    history.board,
                    history.board.strokes.size,
                    history.startedAtEpochMillis,
                    history.updatedAtEpochMillis,
                )
            setContent { AppTheme { HuddleScreen(nearbyState().copy(history = listOf(summary), hasMoreHistory = true), { events += it }) } }

            onNodeWithText("Past huddles ↓").performClick()
            onNodeWithText("Earlier huddles").performScrollTo().performClick()
            assertEquals(listOf<HuddleUiEvent>(HuddleUiEvent.LoadMoreHistory), events)
        }

    @Test
    fun `native canvas exposes reconnect while keeping the retained board read only`() =
        runComposeUiTest {
            mainClock.autoAdvance = false
            val events = mutableListOf<HuddleUiEvent>()
            val state =
                nearbyState().copy(
                    stage = HuddleStage.CANVAS,
                    room =
                        DrawingRoomState(
                            status = RoomConnectionStatus.DISCONNECTED,
                            participantId = "profile-ved",
                            participants = listOf(Participant("profile-ved", "Ved"), Participant("profile-alex", "Alex")),
                            error = "The host connection was lost.",
                        ),
                    workspace = CanvasWorkspaceUiState(shared = CanvasWorkspaceSharedState(readOnly = true)),
                )
            setContent { AppTheme { HuddleScreen(state, events::add) } }
            mainClock.advanceTimeBy(100)
            onNodeWithTag("huddle_canvas").assertIsNotEnabled()
            onNodeWithText("Reconnect").assertIsEnabled().performClick()
            assertTrue(events.any { it == HuddleUiEvent.Reconnect })
        }

    private fun savedHistory(): HuddleHistory =
        HuddleHistory(
            id = "saved-studio-alex",
            title = "Studio with Alex",
            participants = listOf(Participant("profile-ved", "Ved"), Participant("profile-alex", "Alex")),
            board =
                DrawingBoard(
                    revision = 1,
                    strokes =
                        listOf(
                            DrawingStroke(
                                "saved-mark",
                                "profile-alex",
                                HuddleUiState.BRUSH_COLORS[1],
                                .006f,
                                listOf(DrawingPoint(.4f, .5f), DrawingPoint(.7f, .6f)),
                            ),
                        ),
                ),
            startedAtEpochMillis = 1_700_000_000_000,
            updatedAtEpochMillis = 1_700_000_100_000,
        )

    private fun nearbyState(): HuddleUiState =
        HuddleUiState(
            stage = HuddleStage.NEARBY,
            nearby = NearbyPeopleState(profile = PeerProfile("profile-ved", "Ved"), isLoadingProfile = false),
        )
}
