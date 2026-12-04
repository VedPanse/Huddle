package com.kotlinfoundation.koko.nearby

import com.kotlinfoundation.koko.data.BackgroundExecutor
import com.kotlinfoundation.koko.data.repository.HuddleHistoryRepository
import com.kotlinfoundation.koko.data.repository.NearbyRoomRepository
import com.kotlinfoundation.koko.domain.model.drawing.DrawingPoint
import com.kotlinfoundation.koko.domain.model.drawing.DrawingStroke
import com.kotlinfoundation.koko.domain.model.drawing.RoomConnectionStatus
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

/** Creating a canvas starts only the host; invitation consent still controls every remote member. */
@OptIn(ExperimentalCoroutinesApi::class)
class NearbyCreateHuddleTest {
    @Test
    fun `host can draw before acceptance and the later guest receives that exact canvas`() =
        runTest {
            val dispatcher = StandardTestDispatcher(testScheduler)
            val network = FakeNearbyNetwork()
            val host = network.repository("a", dispatcher)
            val guest = network.repository("b", dispatcher)
            try {
                host.saveProfile("Alex", emptyList()).getOrThrow()
                guest.saveProfile("Sam", emptyList()).getOrThrow()
                host.startDiscovery().getOrThrow()
                guest.startDiscovery().getOrThrow()
                runCurrent()
                host.invite("b").getOrThrow()
                runCurrent()
                val invitation = assertNotNull(guest.peopleState.value.invitation)

                host.createHuddle().getOrThrow()
                assertEquals(RoomConnectionStatus.CONNECTED, host.state.value.status)
                assertTrue(host.state.value.isHost)
                assertEquals(
                    listOf("Alex"),
                    host.state.value.participants
                        .map { it.name },
                )
                assertEquals(setOf("b"), host.peopleState.value.outgoingInvitations)
                assertEquals(invitation, guest.peopleState.value.invitation)
                assertEquals(RoomConnectionStatus.IDLE, guest.state.value.status)
                val drawing =
                    DrawingStroke("before-acceptance", host.state.value.participantId, 0xffa9f4c5, 0.006f, listOf(DrawingPoint(0.3f, 0.7f)))
                host.sendStroke(drawing, 0).getOrThrow()
                runCurrent()
                assertEquals(listOf(drawing), host.state.value.board.strokes)
                assertGuestCannotDrawBeforeAcceptance(guest, drawing)

                guest.acceptInvitation(invitation.id).getOrThrow()
                runCurrent()
                assertEquals(
                    host.state.value.board,
                    guest.state.value.board,
                    "Host: ${host.state.value.error}, guest: ${guest.state.value.error}; " +
                        "activity: ${guest.peopleState.value.activity}; canvas: ${guest.canvasState.value.error}",
                )
                assertEquals(2, host.state.value.participants.size)
                assertTrue(
                    host.peopleState.value.outgoingInvitations
                        .isEmpty(),
                )
                host.createHuddle().getOrThrow()
                assertEquals(listOf(drawing), host.state.value.board.strokes)
            } finally {
                host.close()
                guest.close()
            }
        }

    @Test
    fun `a pending-only canvas never becomes past huddle history`() =
        runTest {
            val dispatcher = StandardTestDispatcher(testScheduler)
            val executor = BackgroundExecutor(dispatcher, reportError = {})
            val history = HuddleHistoryRepository(FakeHuddleHistoryDao(), executor) { testScheduler.currentTime }
            val network = FakeNearbyNetwork()
            val host = network.repository("a", dispatcher, history)
            val guest = network.repository("b", dispatcher)
            try {
                host.saveProfile("Alex", emptyList()).getOrThrow()
                guest.saveProfile("Sam", emptyList()).getOrThrow()
                host.startDiscovery().getOrThrow()
                guest.startDiscovery().getOrThrow()
                runCurrent()
                host.invite("b").getOrThrow()
                runCurrent()
                host.createHuddle().getOrThrow()
                host
                    .sendStroke(
                        DrawingStroke("private", host.state.value.participantId, 0xffa9f4c5, 0.006f, listOf(DrawingPoint(0.3f, 0.7f))),
                        0,
                    ).getOrThrow()
                advanceTimeBy(501)
                runCurrent()
                assertTrue(history.observeHistory().first().isEmpty())
                guest
                    .declineInvitation(
                        guest.peopleState.value.invitation!!
                            .id,
                    ).getOrThrow()
                runCurrent()
                assertTrue(
                    host.peopleState.value.outgoingInvitations
                        .isEmpty(),
                )
                assertEquals(1, host.state.value.participants.size)
                host.leave().getOrThrow()
                host.close()
                runCurrent()
                assertTrue(history.observeHistory().first().isEmpty())
            } finally {
                host.close()
                guest.close()
                runCurrent()
            }
        }

    @Test
    fun `no selection cannot start a host activity`() =
        runTest {
            val dispatcher = StandardTestDispatcher(testScheduler)
            val network = FakeNearbyNetwork()
            val repository = network.repository("a", dispatcher)
            try {
                repository.saveProfile("Alex", emptyList()).getOrThrow()
                assertTrue(repository.createHuddle().isFailure)
                assertEquals(RoomConnectionStatus.IDLE, repository.state.value.status)
                assertFalse(repository.state.value.isHost)
                assertTrue(
                    repository.state.value.participants
                        .isEmpty(),
                )
                assertEquals(0, network.startCalls)
            } finally {
                repository.close()
            }
        }

    private suspend fun assertGuestCannotDrawBeforeAcceptance(
        guest: NearbyRoomRepository,
        drawing: DrawingStroke,
    ) {
        assertTrue(
            guest.state.value.board.strokes
                .isEmpty(),
        )
        assertTrue(
            guest
                .sendStroke(
                    drawing.copy(
                        authorId =
                            guest.peopleState.value.profile!!
                                .id,
                    ),
                    0,
                ).isFailure,
        )
    }
}
