package com.kotlinfoundation.koko.nearby

import com.kotlinfoundation.koko.data.BackgroundExecutor
import com.kotlinfoundation.koko.data.repository.HuddleHistoryRepository
import com.kotlinfoundation.koko.data.repository.NearbyRoomRepository
import com.kotlinfoundation.koko.domain.model.drawing.DrawingBoard
import com.kotlinfoundation.koko.domain.model.drawing.DrawingPoint
import com.kotlinfoundation.koko.domain.model.drawing.DrawingStroke
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** Archives only accepted host state, flushing it before lifecycle cleanup can discard the activity. */
@OptIn(ExperimentalCoroutinesApi::class)
class NearbyHistoryIntegrationTest {
    @Test
    fun `public and declined invitations create no history while leave and host end save accepted work`() =
        runTest {
            val dispatcher = StandardTestDispatcher(testScheduler)
            val executor = BackgroundExecutor(dispatcher, reportError = {})
            val hostHistory = HuddleHistoryRepository(FakeHuddleHistoryDao(), executor) { testScheduler.currentTime }
            val guestHistory = HuddleHistoryRepository(FakeHuddleHistoryDao(), executor) { testScheduler.currentTime }
            val network = FakeNearbyNetwork()
            val host = network.repository("a", dispatcher, hostHistory)
            val guest = network.repository("b", dispatcher, guestHistory)
            try {
                host.saveProfile("Alex", emptyList()).getOrThrow()
                guest.saveProfile("Sam", emptyList()).getOrThrow()
                host.startDiscovery().getOrThrow()
                guest.startDiscovery().getOrThrow()
                runCurrent()
                host.invite("b").getOrThrow()
                runCurrent()
                guest
                    .declineInvitation(
                        guest.peopleState.value.invitation!!
                            .id,
                    ).getOrThrow()
                runCurrent()
                assertTrue(hostHistory.observeHistory().first().isEmpty())
                assertTrue(guestHistory.observeHistory().first().isEmpty())

                acceptInvite(host, guest)
                guest.sendStroke(stroke("accepted", guest.state.value.participantId), 0).getOrThrow()
                runCurrent()
                val accepted = guest.state.value.board
                // No 500 ms checkpoint has run: explicit leaving must flush the newest accepted echo.
                guest.leave().getOrThrow()
                runCurrent()
                assertLeaveArchives(host, hostHistory, guestHistory, accepted)

                acceptInvite(host, guest)
                host.sendStroke(stroke("host-work", host.state.value.participantId), 0).getOrThrow()
                runCurrent()
                val beforeEnd = guest.state.value.board
                host.leave().getOrThrow()
                runCurrent()
                assertNull(guest.state.value.error)
                assertTrue(
                    guestHistory.observeHistory().first().any { summary ->
                        guestHistory.get(summary.id).getOrThrow()?.board ==
                            beforeEnd
                    },
                )
            } finally {
                host.close()
                guest.close()
                runCurrent()
            }
        }

    @Test
    fun `disconnect flushes the latest accepted canvas and close waits for pending archive IO`() =
        runTest {
            val dispatcher = StandardTestDispatcher(testScheduler)
            val executor = BackgroundExecutor(dispatcher, reportError = {})
            val dao = FakeHuddleHistoryDao()
            val history = HuddleHistoryRepository(dao, executor) { testScheduler.currentTime }
            val network = FakeNearbyNetwork()
            val host = network.repository("a", dispatcher)
            val guest = network.repository("b", dispatcher, history)
            try {
                host.saveProfile("Alex", emptyList()).getOrThrow()
                guest.saveProfile("Sam", emptyList()).getOrThrow()
                host.startDiscovery().getOrThrow()
                guest.startDiscovery().getOrThrow()
                runCurrent()
                acceptInvite(host, guest)
                host.sendStroke(stroke("before-loss", host.state.value.participantId), 0).getOrThrow()
                runCurrent()
                val accepted = guest.state.value.board
                network.disconnect("a", "b")
                runCurrent()
                assertEquals(
                    accepted,
                    latestBoard(history),
                )
                guest.reconnect().getOrThrow()
                runCurrent()
                host.sendStroke(stroke("before-close", host.state.value.participantId), 0).getOrThrow()
                runCurrent()
                val finalBoard = guest.state.value.board
                dao.writeDelayMillis = 100
                guest.close()
                runCurrent()
                assertTrue(network.isConnected("a", "b"))
                advanceTimeBy(100)
                runCurrent()
                assertFalse(network.isConnected("a", "b"))
                assertEquals(
                    finalBoard,
                    latestBoard(history),
                )
            } finally {
                host.close()
                guest.close()
                runCurrent()
            }
        }

    @Test
    fun `active accepted updates share one bounded checkpoint instead of writing per pointer sample`() =
        runTest {
            val dispatcher = StandardTestDispatcher(testScheduler)
            val executor = BackgroundExecutor(dispatcher, reportError = {})
            val dao = FakeHuddleHistoryDao()
            val history = HuddleHistoryRepository(dao, executor) { testScheduler.currentTime }
            val network = FakeNearbyNetwork()
            val host = network.repository("a", dispatcher)
            val guest = network.repository("b", dispatcher, history)
            try {
                host.saveProfile("Alex", emptyList()).getOrThrow()
                guest.saveProfile("Sam", emptyList()).getOrThrow()
                host.startDiscovery().getOrThrow()
                guest.startDiscovery().getOrThrow()
                runCurrent()
                acceptInvite(host, guest)
                repeat(5) { host.sendStroke(stroke("stroke-$it", host.state.value.participantId), 0).getOrThrow() }
                runCurrent()
                assertEquals(0, dao.writes)
                advanceTimeBy(500)
                runCurrent()
                assertEquals(1, dao.writes)
                assertEquals(
                    5,
                    latestBoard(history)
                        ?.strokes
                        ?.size,
                )
            } finally {
                host.close()
                guest.close()
                runCurrent()
            }
        }

    @Test
    fun `accepted waiting studios do not create archives even after the normal checkpoint deadline`() =
        runTest {
            val dispatcher = StandardTestDispatcher(testScheduler)
            val executor = BackgroundExecutor(dispatcher, reportError = {})
            val hostHistory = HuddleHistoryRepository(FakeHuddleHistoryDao(), executor) { testScheduler.currentTime }
            val guestHistory = HuddleHistoryRepository(FakeHuddleHistoryDao(), executor) { testScheduler.currentTime }
            val network = FakeNearbyNetwork()
            val host = network.repository("a", dispatcher, hostHistory)
            val guest = network.repository("b", dispatcher, guestHistory)
            try {
                host.saveProfile("Alex", emptyList()).getOrThrow()
                guest.saveProfile("Sam", emptyList()).getOrThrow()
                host.startDiscovery().getOrThrow()
                guest.startDiscovery().getOrThrow()
                runCurrent()
                host.invite("b").getOrThrow()
                runCurrent()
                guest.acceptInvitation(requireNotNull(guest.peopleState.value.invitation).id).getOrThrow()
                runCurrent()
                advanceTimeBy(21_000)
                runCurrent()
                assertTrue(hostHistory.observeHistory().first().isEmpty())
                assertTrue(guestHistory.observeHistory().first().isEmpty())
                host.leave().getOrThrow()
                runCurrent()
                assertTrue(hostHistory.observeHistory().first().isEmpty())
                assertTrue(guestHistory.observeHistory().first().isEmpty())
            } finally {
                host.close()
                guest.close()
                runCurrent()
            }
        }

    private suspend fun assertLeaveArchives(
        host: NearbyRoomRepository,
        hostHistory: HuddleHistoryRepository,
        guestHistory: HuddleHistoryRepository,
        accepted: DrawingBoard,
    ) {
        val guestSummary = guestHistory.observeHistory().first().single()
        assertEquals(accepted, guestHistory.get(guestSummary.id).getOrThrow()?.board)
        assertEquals(setOf("Alex", "Sam"), guestSummary.participants.map { it.name }.toSet())
        host.leave().getOrThrow()
        val hostSummary = hostHistory.observeHistory().first().single()
        assertEquals(accepted, hostHistory.get(hostSummary.id).getOrThrow()?.board)
        assertEquals(setOf("Alex", "Sam"), hostSummary.participants.map { it.name }.toSet())
    }

    private suspend fun TestScope.acceptInvite(
        host: NearbyRoomRepository,
        guest: NearbyRoomRepository,
    ) {
        host.invite("b").getOrThrow()
        host.createHuddle().getOrThrow()
        runCurrent()
        guest
            .acceptInvitation(
                guest.peopleState.value.invitation!!
                    .id,
            ).getOrThrow()
        runCurrent()
    }

    private suspend fun latestBoard(history: HuddleHistoryRepository): DrawingBoard? =
        history
            .get(
                history
                    .observeHistory()
                    .first()
                    .single()
                    .id,
            ).getOrThrow()
            ?.board

    private fun stroke(
        id: String,
        author: String,
    ) = DrawingStroke(id, author, 0xffa9f4c5, 0.006f, listOf(DrawingPoint(0.3f, 0.7f)))
}
