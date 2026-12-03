package com.kotlinfoundation.koko.nearby

import androidx.lifecycle.ViewModelStore
import com.kotlinfoundation.koko.data.BackgroundExecutor
import com.kotlinfoundation.koko.data.repository.HuddleHistoryRepository
import com.kotlinfoundation.koko.data.repository.NearbyRoomRepository
import com.kotlinfoundation.koko.data.repository.ProfilePhotoLoader
import com.kotlinfoundation.koko.domain.model.OrbColor
import com.kotlinfoundation.koko.domain.model.drawing.DrawingBoard
import com.kotlinfoundation.koko.domain.model.drawing.DrawingPoint
import com.kotlinfoundation.koko.domain.model.drawing.Participant
import com.kotlinfoundation.koko.domain.model.nearby.NearbyActivityPhase
import com.kotlinfoundation.koko.domain.model.nearby.NearbyInvitation
import com.kotlinfoundation.koko.presentation.screens.huddle.HuddleStage
import com.kotlinfoundation.koko.presentation.screens.huddle.HuddleUiEvent
import com.kotlinfoundation.koko.presentation.screens.huddle.HuddleViewModel
import com.kotlinfoundation.koko.presentation.screens.huddlegroup.HuddleGroupUiEvent
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

/** Verifies the production nearby ViewModel against repositories and a bounded native-event fake. */
@OptIn(ExperimentalCoroutinesApi::class)
class HuddleNearbyViewModelTest {
    @Test
    fun `group selection invites immediately and board choice opens a canvas before acceptance`() =
        runTest {
            val dispatcher = StandardTestDispatcher(testScheduler)
            Dispatchers.setMain(dispatcher)
            val network = FakeNearbyNetwork()
            val host = network.repository("a", dispatcher)
            val guest = network.repository("b", dispatcher)
            val store = ViewModelStore()
            try {
                host.saveProfile("Alex", emptyList()).getOrThrow()
                guest.saveProfile("Sam", emptyList()).getOrThrow()
                val photoLoader = ProfilePhotoLoader(BackgroundExecutor(dispatcher, reportError = {}))
                val viewModel = HuddleViewModel(host, photoLoader)
                store.put("host", viewModel)
                runCurrent()
                assertFalse(viewModel.uiState.value.canCreateHuddle)
                viewModel.onUiEvent(HuddleUiEvent.CreateHuddle)
                runCurrent()
                assertEquals(HuddleStage.NEARBY, viewModel.uiState.value.stage)
                assertFalse(viewModel.uiState.value.hasRoom)

                discoverWithGuestRepository(viewModel, guest)
                val invitation = startSelectedGroup(viewModel, host, guest)
                assertEquals(HuddleStage.CANVAS, viewModel.uiState.value.stage)
                assertTrue(viewModel.uiState.value.canDraw)
                assertEquals(
                    setOf("b"),
                    viewModel.uiState.value.nearby
                        ?.outgoingInvitations,
                )
                assertEquals(invitation, guest.peopleState.value.invitation)
                assertPrivatePendingStroke(viewModel, guest)

                guest.acceptInvitation(invitation.id).getOrThrow()
                runCurrent()
                assertEquals(HuddleStage.CANVAS, viewModel.uiState.value.stage)
                assertEquals(host.state.value.board, guest.state.value.board)
                viewModel.onUiEvent(HuddleUiEvent.OpenNearby)
                runCurrent()
                viewModel.onUiEvent(HuddleUiEvent.CreateHuddle)
                runCurrent()
                assertEquals(HuddleStage.CANVAS, viewModel.uiState.value.stage)
                assertEquals(1, host.state.value.board.strokes.size)
            } finally {
                store.clear()
                host.close()
                guest.close()
                Dispatchers.resetMain()
            }
        }

    @Test
    fun `history pages and saved canvases open without starting a radio or changing admission`() =
        runTest {
            val dispatcher = StandardTestDispatcher(testScheduler)
            Dispatchers.setMain(dispatcher)
            val executor = BackgroundExecutor(dispatcher, reportError = {})
            var now = 0L
            val history = HuddleHistoryRepository(FakeHuddleHistoryDao(), executor) { ++now }
            val network = FakeNearbyNetwork()
            val repository = network.repository("self", dispatcher, history)
            val store = ViewModelStore()
            try {
                repeat(21) { history.save("saved-$it", listOf(Participant("alex", "Alex")), DrawingBoard()).getOrThrow() }
                val viewModel = HuddleViewModel(repository, ProfilePhotoLoader(executor), history)
                store.put("huddle", viewModel)
                runCurrent()
                assertEquals(20, viewModel.uiState.value.history.size)
                assertTrue(viewModel.uiState.value.hasMoreHistory)
                viewModel.onUiEvent(HuddleUiEvent.LoadMoreHistory)
                runCurrent()
                assertEquals(21, viewModel.uiState.value.history.size)
                assertFalse(viewModel.uiState.value.hasMoreHistory)
                viewModel.onUiEvent(HuddleUiEvent.HistorySelected("saved-0"))
                runCurrent()
                assertEquals(HuddleStage.HISTORY, viewModel.uiState.value.stage)
                assertEquals(
                    "saved-0",
                    viewModel.uiState.value.selectedHistory
                        ?.id,
                )
                assertFalse(viewModel.uiState.value.hasRoom)
                assertFalse(viewModel.uiState.value.canDraw)
                assertEquals(0, network.startCalls)
                viewModel.onUiEvent(HuddleUiEvent.Back)
                runCurrent()
                assertEquals(HuddleStage.NEARBY, viewModel.uiState.value.stage)
                assertEquals(null, viewModel.uiState.value.selectedHistory)
            } finally {
                store.clear()
                runCurrent()
                repository.close()
                Dispatchers.resetMain()
            }
        }

    @Test
    fun `nearby opens without room actions and profile save waits for the permission gate event`() =
        runTest {
            val dispatcher = StandardTestDispatcher(testScheduler)
            Dispatchers.setMain(dispatcher)
            val network = FakeNearbyNetwork()
            val repository = network.repository("a", dispatcher)
            val store = ViewModelStore()
            try {
                val viewModel = HuddleViewModel(repository, ProfilePhotoLoader(BackgroundExecutor(dispatcher, reportError = {})))
                store.put("nearby", viewModel)
                runCurrent()
                assertEquals(HuddleStage.NEARBY, viewModel.uiState.value.stage)
                assertFalse(viewModel.uiState.value.canCreate)
                assertFalse(viewModel.uiState.value.canJoin)
                assertFalse(viewModel.uiState.value.hasRoom)
                assertEquals(0, network.startCalls)

                viewModel.onUiEvent(HuddleUiEvent.Host)
                viewModel.onUiEvent(HuddleUiEvent.Join)
                viewModel.onUiEvent(HuddleUiEvent.OpenCanvas)
                viewModel.onUiEvent(HuddleUiEvent.EditProfile)
                viewModel.onUiEvent(HuddleUiEvent.NameChanged("Ved"))
                viewModel.onUiEvent(HuddleUiEvent.ProfileOrbColorSelected(OrbColor.LAVA))
                viewModel.onUiEvent(HuddleUiEvent.SaveProfile)
                runCurrent()
                assertEquals(
                    "Ved",
                    viewModel.uiState.value.nearby
                        ?.profile
                        ?.displayName,
                )
                assertEquals(
                    OrbColor.LAVA,
                    viewModel.uiState.value.nearby
                        ?.profile
                        ?.orbColor,
                )
                assertFalse(viewModel.uiState.value.isEditingProfile)
                assertEquals(HuddleStage.NEARBY, viewModel.uiState.value.stage)
                assertEquals(0, network.startCalls)

                // The permission adapter emits this only after access is available.
                viewModel.onUiEvent(HuddleUiEvent.StartDiscovery)
                runCurrent()
                assertEquals(1, network.startCalls)
                // An explicit retry retains a confirmed healthy scanner and its connected sockets.
                viewModel.onUiEvent(HuddleUiEvent.StartDiscovery)
                runCurrent()
                assertEquals(1, network.startCalls)
                assertTrue(
                    viewModel.uiState.value.nearby
                        ?.isDiscovering == true,
                )
                viewModel.onUiEvent(HuddleUiEvent.StopDiscovery)
                runCurrent()
                assertFalse(
                    viewModel.uiState.value.nearby
                        ?.isDiscovering == true,
                )
            } finally {
                store.clear()
                repository.close()
                Dispatchers.resetMain()
            }
        }

    @Test
    fun `group admission and nearby navigation preserve the session until explicit leave`() =
        runTest {
            val dispatcher = StandardTestDispatcher(testScheduler)
            Dispatchers.setMain(dispatcher)
            val network = FakeNearbyNetwork()
            val owner = network.repository("a", dispatcher)
            val guest = network.repository("b", dispatcher)
            val store = ViewModelStore()
            try {
                savePairProfiles(owner, guest)
                val photoLoader = ProfilePhotoLoader(BackgroundExecutor(dispatcher, reportError = {}))
                val hostViewModel = HuddleViewModel(owner, photoLoader)
                val guestViewModel = HuddleViewModel(guest, photoLoader)
                store.put("owner", hostViewModel)
                store.put("guest", guestViewModel)
                runCurrent()
                discoverWithGuestViewModel(hostViewModel, guestViewModel)
                hostViewModel.onUiEvent(HuddleUiEvent.PeerSelected("b"))
                runCurrent()
                val invitation = assertNotNull(guest.peopleState.value.invitation)
                assertEquals(HuddleStage.NEARBY, hostViewModel.uiState.value.stage)
                assertFalse(hostViewModel.uiState.value.canOpenCanvas)
                assertEquals(
                    NearbyActivityPhase.WAITING,
                    owner.peopleState.value.activity
                        ?.phase,
                )
                assertTrue(
                    owner.canvasState.value.document.elements
                        .isEmpty(),
                )
                openSelectedGroup(hostViewModel)
                assertEquals(invitation, guest.peopleState.value.invitation)
                assertFalse(hostViewModel.uiState.value.canOpenCanvas)
                hostViewModel.onUiEvent(HuddleUiEvent.Group(HuddleGroupUiEvent.StartNew))
                runCurrent()
                assertEquals(HuddleStage.CANVAS, hostViewModel.uiState.value.stage)
                assertFalse(guestViewModel.uiState.value.hasRoom)
                assertEquals(
                    invitation,
                    guestViewModel.uiState.value.nearby
                        ?.invitation,
                )
                guestViewModel.onUiEvent(HuddleUiEvent.PeerInvitationAccepted(invitation.id))
                runCurrent()
                assertEquals(HuddleStage.CANVAS, hostViewModel.uiState.value.stage)
                assertEquals(HuddleStage.CANVAS, guestViewModel.uiState.value.stage)
                assertSessionNavigationAndLeave(hostViewModel, guestViewModel)
            } finally {
                store.clear()
                owner.close()
                guest.close()
                Dispatchers.resetMain()
            }
        }

    private fun TestScope.assertPrivatePendingStroke(
        viewModel: HuddleViewModel,
        guest: NearbyRoomRepository,
    ) {
        viewModel.onUiEvent(HuddleUiEvent.StrokeStarted(DrawingPoint(0.2f, 0.3f)))
        viewModel.onUiEvent(HuddleUiEvent.StrokeMoved(DrawingPoint(0.7f, 0.8f)))
        viewModel.onUiEvent(HuddleUiEvent.StrokeEnded)
        runCurrent()
        assertEquals(
            2,
            viewModel.uiState.value.room.board.strokes
                .single()
                .points.size,
        )
        assertTrue(
            guest.state.value.board.strokes
                .isEmpty(),
        )
    }

    private fun TestScope.startSelectedGroup(
        viewModel: HuddleViewModel,
        host: NearbyRoomRepository,
        guest: NearbyRoomRepository,
    ): NearbyInvitation {
        viewModel.onUiEvent(HuddleUiEvent.PeerSelected("b"))
        runCurrent()
        val invitation = assertNotNull(guest.peopleState.value.invitation)
        assertEquals(setOf("b"), host.peopleState.value.outgoingInvitations)
        assertEquals(HuddleStage.NEARBY, viewModel.uiState.value.stage)
        assertEquals(
            NearbyActivityPhase.WAITING,
            host.peopleState.value.activity
                ?.phase,
        )
        assertTrue(
            host.canvasState.value.document.elements
                .isEmpty(),
        )
        assertFalse(viewModel.uiState.value.canOpenCanvas)
        assertFalse(viewModel.uiState.value.canDraw)
        assertTrue(viewModel.uiState.value.canCreateHuddle)
        openSelectedGroup(viewModel)
        assertTrue(viewModel.uiState.value.group.canStart)
        assertEquals(invitation, guest.peopleState.value.invitation)
        assertFalse(viewModel.uiState.value.canOpenCanvas)
        viewModel.onUiEvent(HuddleUiEvent.Group(HuddleGroupUiEvent.StartNew))
        runCurrent()
        assertEquals(invitation, guest.peopleState.value.invitation)
        assertEquals(
            NearbyActivityPhase.CANVAS,
            host.peopleState.value.activity
                ?.phase,
        )
        return invitation
    }

    private fun TestScope.assertSessionNavigationAndLeave(
        hostViewModel: HuddleViewModel,
        guestViewModel: HuddleViewModel,
    ) {
        val identity = hostViewModel.uiState.value.room.participantId
        hostViewModel.onUiEvent(HuddleUiEvent.OpenCanvas)
        runCurrent()
        assertTrue(hostViewModel.uiState.value.canDraw)
        hostViewModel.onUiEvent(HuddleUiEvent.OpenNearby)
        runCurrent()
        assertEquals(HuddleStage.NEARBY, hostViewModel.uiState.value.stage)
        assertTrue(hostViewModel.uiState.value.isConnected)
        assertFalse(hostViewModel.uiState.value.canDraw)
        hostViewModel.onUiEvent(HuddleUiEvent.Back)
        runCurrent()
        assertEquals(HuddleStage.CANVAS, hostViewModel.uiState.value.stage)
        assertEquals(identity, hostViewModel.uiState.value.room.participantId)

        guestViewModel.onUiEvent(HuddleUiEvent.Leave)
        runCurrent()
        assertEquals(HuddleStage.NEARBY, guestViewModel.uiState.value.stage)
        assertFalse(guestViewModel.uiState.value.hasRoom)
        hostViewModel.onUiEvent(HuddleUiEvent.Leave)
        runCurrent()
        assertEquals(HuddleStage.NEARBY, hostViewModel.uiState.value.stage)
        assertFalse(hostViewModel.uiState.value.hasRoom)
    }

    private suspend fun savePairProfiles(
        owner: NearbyRoomRepository,
        guest: NearbyRoomRepository,
    ) {
        owner.saveProfile("Alex", emptyList()).getOrThrow()
        guest.saveProfile("Sam", emptyList()).getOrThrow()
    }

    private suspend fun TestScope.discoverWithGuestRepository(
        owner: HuddleViewModel,
        guest: NearbyRoomRepository,
    ) {
        owner.onUiEvent(HuddleUiEvent.StartDiscovery)
        guest.startDiscovery().getOrThrow()
        runCurrent()
    }

    private fun TestScope.discoverWithGuestViewModel(
        owner: HuddleViewModel,
        guest: HuddleViewModel,
    ) {
        owner.onUiEvent(HuddleUiEvent.StartDiscovery)
        guest.onUiEvent(HuddleUiEvent.StartDiscovery)
        runCurrent()
    }

    private fun TestScope.openSelectedGroup(viewModel: HuddleViewModel) {
        viewModel.onUiEvent(HuddleUiEvent.CreateHuddle)
        runCurrent()
        assertEquals(HuddleStage.GROUP, viewModel.uiState.value.stage)
    }
}
