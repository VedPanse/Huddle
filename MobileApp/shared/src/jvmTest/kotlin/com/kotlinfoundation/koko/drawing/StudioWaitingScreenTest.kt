package com.kotlinfoundation.koko.drawing

import androidx.compose.ui.MotionDurationScale
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToIndex
import androidx.compose.ui.test.v2.runComposeUiTest
import com.kotlinfoundation.koko.designsystem.theme.AppTheme
import com.kotlinfoundation.koko.domain.model.CanvasSavedWorkKind
import com.kotlinfoundation.koko.domain.model.CanvasSavedWorkSummary
import com.kotlinfoundation.koko.domain.model.PeerProfile
import com.kotlinfoundation.koko.domain.model.drawing.DrawingRoomState
import com.kotlinfoundation.koko.domain.model.drawing.Participant
import com.kotlinfoundation.koko.domain.model.drawing.RoomConnectionStatus
import com.kotlinfoundation.koko.domain.model.nearby.NearbyActivityPhase
import com.kotlinfoundation.koko.domain.model.nearby.NearbyActivityState
import com.kotlinfoundation.koko.domain.model.nearby.NearbyInvitationStatus
import com.kotlinfoundation.koko.domain.model.nearby.NearbyInvitee
import com.kotlinfoundation.koko.domain.model.nearby.NearbyPeopleState
import com.kotlinfoundation.koko.domain.model.nearby.NearbyPerson
import com.kotlinfoundation.koko.presentation.components.huddle.HuddleTheme
import com.kotlinfoundation.koko.presentation.components.huddle.nearbyIdentities
import com.kotlinfoundation.koko.presentation.screens.huddle.HuddleScreen
import com.kotlinfoundation.koko.presentation.screens.huddle.HuddleStage
import com.kotlinfoundation.koko.presentation.screens.huddle.HuddleUiEvent
import com.kotlinfoundation.koko.presentation.screens.huddle.HuddleUiState
import com.kotlinfoundation.koko.presentation.screens.huddlegroup.HuddleGroupScreen
import com.kotlinfoundation.koko.presentation.screens.huddlegroup.HuddleGroupUiEvent
import com.kotlinfoundation.koko.presentation.screens.huddlegroup.HuddleGroupUiState
import kotlin.test.Test
import kotlin.test.assertEquals

/** The same immutable studio state renders different, explicit controls for inviter and guest. */
@OptIn(ExperimentalTestApi::class)
class StudioWaitingScreenTest {
    @Test
    fun `failed waiting targets stop appearing after the canvas opens`() {
        val waiting = waitingState(host = true)
        val nearby = requireNotNull(waiting.nearby)
        val current = NearbyPerson("current-endpoint", PeerProfile("current-person", "Sam"))
        val former = NearbyInvitee(PeerProfile("former-person", "Earlier invitee"), NearbyInvitationStatus.FAILED)
        val opened =
            waiting.copy(
                selectedNearbyProfileIds = emptySet(),
                nearby =
                    nearby.copy(
                        people = listOf(current),
                        activity = requireNotNull(nearby.activity).copy(phase = NearbyActivityPhase.CANVAS, invitees = listOf(former)),
                    ),
            )
        assertEquals(listOf(current.profile.id), nearbyIdentities(opened).map { it.profile.id })
    }

    @Test
    fun `an accepted guest waits without canvas or invitation controls and can leave`() =
        runComposeUiTest {
            mainClock.autoAdvance = false
            val events = mutableListOf<HuddleUiEvent>()
            setContent { AppTheme { HuddleScreen(waitingState(host = false), events::add) } }
            mainClock.advanceTimeBy(100)

            onNode(hasText("Waiting room") and hasAnyAncestor(hasTestTag("shared-studio-room"))).assertIsDisplayed()
            onNodeWithText("Waiting for Ved to choose a huddle.").assertIsDisplayed()
            onNodeWithText("Open canvas").assertDoesNotExist()
            onNodeWithTag("nearby-create-huddle").assertDoesNotExist()
            onNodeWithText("Pending person").assertDoesNotExist()
            onNodeWithText("Leave room").performClick()
            assertEquals(listOf<HuddleUiEvent>(HuddleUiEvent.Leave), events)
        }

    @Test
    fun `browsing guest can return or confirm a fresh invitation without silently leaving`() =
        runComposeUiTest(effectContext = NoStudioMotion) {
            val events = mutableListOf<HuddleUiEvent>()
            val waiting = waitingState(host = false)
            val directory = requireNotNull(waiting.nearby)
            val live = requireNotNull(directory.activity).copy(phase = NearbyActivityPhase.CANVAS)
            val browsing = waiting.copy(stage = HuddleStage.NEARBY, nearby = directory.copy(activity = live))
            setContent { AppTheme { HuddleScreen(browsing, events::add) } }

            onNodeWithTag("nearby-return-huddle").performScrollTo().performClick()
            onNodeWithContentDescription("Huddle with Ved").performScrollTo().assertIsEnabled().performClick()
            onNodeWithText("Cancel").performClick()
            assertEquals(listOf<HuddleUiEvent>(HuddleUiEvent.OpenCanvas), events)

            onNodeWithContentDescription("Huddle with Ved").performClick()
            onNodeWithTag("confirm-session-departure").performClick()
            assertEquals(HuddleUiEvent.LeaveAndInvite("test-studio", "owner"), events.last())
        }

    @Test
    fun `one invitation sending does not disable the rest of the directory`() =
        runComposeUiTest(effectContext = NoStudioMotion) {
            val events = mutableListOf<HuddleUiEvent>()
            val state = waitingState(host = true)
            val next = NearbyPerson("next-endpoint", PeerProfile("next-person", "Sam"))
            setContent {
                AppTheme { HuddleScreen(state.copy(nearby = state.nearby!!.copy(people = state.nearby.people + next)), events::add) }
            }
            onNodeWithContentDescription("Remove Pending person").assertIsNotEnabled()
            onNodeWithContentDescription("Remove Mac").assertIsEnabled()
            onNodeWithContentDescription("Huddle with Sam").assertIsEnabled().performClick()
            assertEquals(listOf<HuddleUiEvent>(HuddleUiEvent.PeerSelected("next-endpoint")), events)
            onNodeWithTag("nearby-cancel-huddle").performScrollTo().assertIsEnabled().performClick()
            assertEquals(HuddleUiEvent.CancelWaitingHuddle, events.last())
            onNodeWithTag("nearby-history-grid").performScrollToIndex(1)
            onNodeWithText("New private canvas").assertDoesNotExist()
        }

    @Test
    fun `an unavailable chosen identity can be retried or removed by profile id`() =
        runComposeUiTest {
            mainClock.autoAdvance = false
            val events = mutableListOf<HuddleUiEvent>()
            val state = waitingState(host = true)
            val retained = NearbyInvitee(PeerProfile("retained-person", "Offline Mac"), NearbyInvitationStatus.FAILED)
            setContent {
                AppTheme {
                    HuddleScreen(
                        state.copy(
                            selectedNearbyProfileIds = setOf(retained.profile.id),
                            nearby =
                                state.nearby!!.copy(
                                    people = emptyList(),
                                    activity = state.nearby.activity!!.copy(invitees = listOf(retained)),
                                ),
                        ),
                        events::add,
                    )
                }
            }
            mainClock.advanceTimeBy(100)

            onNodeWithContentDescription("Remove Offline Mac").assertIsEnabled().performClick()
            onNodeWithTag("nearby-retry-retained-person").assertIsEnabled().performClick()
            assertEquals(
                listOf(
                    HuddleUiEvent.RemoveWaitingInvitee("retained-person"),
                    HuddleUiEvent.RetryPeerInvitation("retained-person"),
                ),
                events,
            )
        }

    @Test
    fun `the entire past-board card opens it and shows its original larger group`() =
        runComposeUiTest {
            val events = mutableListOf<HuddleGroupUiEvent>()
            val history =
                CanvasSavedWorkSummary(
                    id = "larger-group",
                    title = "The original sketch",
                    kind = CanvasSavedWorkKind.HUDDLE,
                    ownerId = "owner",
                    participants = listOf(Participant("owner", "Ved"), Participant("mac", "Mac"), Participant("earlier", "Earlier member")),
                    elementCount = 0,
                    startedAtEpochMillis = 0,
                    updatedAtEpochMillis = 100,
                )
            setContent {
                AppTheme {
                    HuddleTheme {
                        HuddleGroupScreen(
                            HuddleGroupUiState(
                                people = listOf(PeerProfile("owner", "Ved"), PeerProfile("mac", "Mac")),
                                history = listOf(history),
                                canStart = true,
                            ),
                            events::add,
                        )
                    }
                }
            }

            onNodeWithText("Ved · Mac · Earlier member").performScrollTo().assertIsDisplayed()
            onNodeWithTag("group-board-larger-group").performScrollTo().performClick()
            assertEquals(listOf<HuddleGroupUiEvent>(HuddleGroupUiEvent.Restart("larger-group")), events)
        }

    private fun waitingState(host: Boolean): HuddleUiState {
        val owner = PeerProfile("owner", "Ved")
        val mac = PeerProfile("mac", "Mac")
        val pending = PeerProfile("pending-person", "Pending person")
        val targets = listOf(NearbyInvitee(mac, NearbyInvitationStatus.JOINED), NearbyInvitee(pending, NearbyInvitationStatus.SENDING))
        val profile = if (host) owner else mac
        return HuddleUiState(
            stage = if (host) HuddleStage.NEARBY else HuddleStage.ROOM,
            selectedNearbyProfileIds = if (host) targets.map { it.profile.id }.toSet() else emptySet(),
            nearby =
                NearbyPeopleState(
                    profile = profile,
                    isLoadingProfile = false,
                    people =
                        if (host) {
                            targets.map { NearbyPerson("endpoint-${it.profile.id}", it.profile) }
                        } else {
                            listOf(NearbyPerson("host-endpoint", owner))
                        },
                    activity =
                        NearbyActivityState("test-studio", owner.id, NearbyActivityPhase.WAITING, if (host) targets else emptyList()),
                ),
            room =
                DrawingRoomState(
                    status = RoomConnectionStatus.CONNECTED,
                    participantId = profile.id,
                    participants = listOf(Participant(owner.id, owner.displayName), Participant(mac.id, mac.displayName)),
                    isHost = host,
                ),
        )
    }

    private object NoStudioMotion : MotionDurationScale {
        override val scaleFactor = 0f
    }
}
