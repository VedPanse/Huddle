package com.kotlinfoundation.koko.nearby

import com.kotlinfoundation.koko.data.source.nearby.ActivityInviteRequest
import com.kotlinfoundation.koko.data.source.nearby.CanvasLiveState
import com.kotlinfoundation.koko.domain.model.canvas.CanvasBounds
import com.kotlinfoundation.koko.domain.model.canvas.CanvasContent
import com.kotlinfoundation.koko.domain.model.canvas.CanvasDocument
import com.kotlinfoundation.koko.domain.model.canvas.CanvasElement
import com.kotlinfoundation.koko.domain.model.drawing.RoomConnectionStatus
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.take
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** Native admission and first-snapshot behavior, with radios replaced by explicit delivery doubles. */
@OptIn(ExperimentalCoroutinesApi::class)
class GroupHuddleStartTest {
    @Test
    fun `a prepared board reaches only accepted people and its first snapshot contains the seed`() =
        runTest {
            val network = GroupNearbyFixture(StandardTestDispatcher(testScheduler))
            val host = network.node("host")
            val alice = network.node("alice")
            val bob = network.node("bob")
            val observer = network.node("observer")
            try {
                listOf(host, alice, bob, observer).forEach { it.discover() }
                runCurrent()
                assertTrue(network.invites().isEmpty(), "Public discovery is not an invitation.")
                val original = board(host.id)
                host.repository.startGroupHuddle(setOf(alice.id, bob.id), original).getOrThrow()
                runCurrent()
                val activityId = host.repository.canvasState.value.document.id
                assertNotEquals(original.id, activityId)
                assertEquals(original.copy(id = activityId), host.repository.canvasState.value.document)
                assertEquals("saved-board", original.id)
                assertEquals(2, network.invites().size)
                assertFalse(host.repository.canvasState.value.canUndo)
                assertTrue(
                    host.repository.canvasState.value.leases
                        .isEmpty(),
                )
                assertEmptyCanvases(alice, bob, observer)
                assertNull(observer.repository.peopleState.value.invitation)

                val firstAccepted = mutableListOf<CanvasDocument>()
                val snapshot =
                    backgroundScope.launch {
                        alice.repository.canvasState
                            .filter { it.ready && it.document.id == activityId }
                            .take(1)
                            .collect { firstAccepted += it.document }
                    }
                runCurrent()
                alice.repository.acceptInvitation(assertNotNull(alice.repository.peopleState.value.invitation).id).getOrThrow()
                bob.repository.declineInvitation(assertNotNull(bob.repository.peopleState.value.invitation).id).getOrThrow()
                advanceTimeBy(20)
                runCurrent()
                assertEquals(listOf(original.copy(id = activityId)), firstAccepted)
                assertEquals(host.repository.canvasState.value.document, alice.repository.canvasState.value.document)
                assertEmptyCanvases(bob, observer)
                assertFalse(alice.repository.canvasState.value.canUndo)
                snapshot.cancel()
            } finally {
                network.close()
            }
        }

    @Test
    fun `invalid groups pending invitations and active huddles cannot replace an authority`() =
        runTest {
            val network = GroupNearbyFixture(StandardTestDispatcher(testScheduler))
            val host = network.node("host")
            val guest = network.node("guest")
            try {
                listOf(host, guest).forEach { it.discover() }
                runCurrent()
                listOf(emptySet(), setOf(host.id), setOf("unknown"), setOf("invalid id"), (0..7).map { "person-$it" }.toSet())
                    .forEach { assertTrue(host.repository.startGroupHuddle(it, board(host.id)).isFailure) }
                assertTrue(network.invites().isEmpty())
                assertEquals(RoomConnectionStatus.IDLE, host.repository.state.value.status)

                host.repository.invite(guest.endpoint).getOrThrow()
                runCurrent()
                assertTrue(host.repository.startGroupHuddle(setOf(guest.id)).isFailure)
                assertEquals(setOf(guest.endpoint), host.repository.peopleState.value.outgoingInvitations)
                host.repository.leave().getOrThrow()
                runCurrent()

                host.repository.startGroupHuddle(setOf(guest.id), board(host.id)).getOrThrow()
                val accepted = host.repository.canvasState.value.document
                assertTrue(host.repository.startGroupHuddle(setOf(guest.id), CanvasDocument("overwrite")).isFailure)
                assertEquals(accepted, host.repository.canvasState.value.document)
            } finally {
                network.close()
            }
        }

    @Test
    fun `a selected stable profile resolves to its current endpoint after reconnect and rename`() =
        runTest {
            val network = GroupNearbyFixture(StandardTestDispatcher(testScheduler))
            val host = network.node("host")
            val former = network.node("former")
            try {
                listOf(host, former).forEach { it.discover() }
                runCurrent()
                val selectedId = former.id
                former.repository.close()
                runCurrent()
                assertTrue(host.repository.startGroupHuddle(setOf(selectedId)).isFailure)
                assertTrue(network.invites().isEmpty())

                val current = network.node("current", former.profile)
                current.repository.saveProfile("A new name", emptyList()).getOrThrow()
                current.discover()
                runCurrent()
                assertEquals(selectedId, current.id)
                host.repository.startGroupHuddle(setOf(selectedId)).getOrThrow()
                runCurrent()
                assertEquals("current", network.invites().single().to)
                assertNotNull(current.repository.peopleState.value.invitation)
            } finally {
                network.close()
            }
        }

    @Test
    fun `partial delivery failure cancels every offered invite and a retry uses a fresh activity`() =
        runTest {
            val network = GroupNearbyFixture(StandardTestDispatcher(testScheduler))
            val host = network.node("host")
            val alice = network.node("alice")
            val bob = network.node("bob")
            try {
                listOf(host, alice, bob).forEach { it.discover() }
                runCurrent()
                network.inviteDelivery = { if (it.to == bob.endpoint) error("Native delivery failed") }
                assertTrue(host.repository.startGroupHuddle(setOf(alice.id, bob.id), board(host.id)).isFailure)
                runCurrent()
                val failedId = (network.invites().first().message as ActivityInviteRequest).activityId
                assertEquals(RoomConnectionStatus.IDLE, host.repository.state.value.status)
                assertTrue(
                    host.repository.peopleState.value.outgoingInvitations
                        .isEmpty(),
                )
                // An unopened bridge resets to its default local state; ready alone is not admission.
                assertEquals(CanvasLiveState(), host.repository.canvasState.value)
                assertNull(alice.repository.peopleState.value.invitation)
                assertNull(bob.repository.peopleState.value.invitation)

                network.inviteDelivery = null
                host.repository.startGroupHuddle(setOf(alice.id, bob.id), board(host.id)).getOrThrow()
                runCurrent()
                assertNotEquals(failedId, host.repository.canvasState.value.document.id)
                assertNotNull(alice.repository.peopleState.value.invitation)
                assertNotNull(bob.repository.peopleState.value.invitation)
            } finally {
                network.close()
            }
        }

    @Test
    fun `an unresponsive native send times out and leaves the group retryable`() =
        runTest {
            val network = GroupNearbyFixture(StandardTestDispatcher(testScheduler))
            val host = network.node("host")
            val guest = network.node("guest")
            val delivery = CompletableDeferred<Unit>()
            try {
                listOf(host, guest).forEach { it.discover() }
                runCurrent()
                network.inviteDelivery = { delivery.await() }
                val opening = async { host.repository.startGroupHuddle(setOf(guest.id), board(host.id)) }
                runCurrent()
                advanceTimeBy(20_001)
                runCurrent()
                assertTrue(opening.await().isFailure)
                assertEquals(RoomConnectionStatus.IDLE, host.repository.state.value.status)
                assertTrue(
                    host.repository.peopleState.value.outgoingInvitations
                        .isEmpty(),
                )
                // An unopened bridge resets to its default local state; ready alone is not admission.
                assertEquals(CanvasLiveState(), host.repository.canvasState.value)
                assertNull(guest.repository.peopleState.value.invitation)

                network.inviteDelivery = null
                host.repository.startGroupHuddle(setOf(guest.id)).getOrThrow()
                runCurrent()
                assertNotNull(guest.repository.peopleState.value.invitation)
            } finally {
                network.close()
            }
        }

    @Test
    fun `cancelling a suspended start returns a fast accepting guest to idle without publishing the board`() =
        runTest {
            val network = GroupNearbyFixture(StandardTestDispatcher(testScheduler))
            val host = network.node("host")
            val guest = network.node("guest")
            val delivery = CompletableDeferred<Unit>()
            try {
                listOf(host, guest).forEach { it.discover() }
                runCurrent()
                network.inviteDelivery = { delivery.await() }
                val opening = async { host.repository.startGroupHuddle(setOf(guest.id), board(host.id)) }
                runCurrent()
                assertEquals(RoomConnectionStatus.IDLE, host.repository.state.value.status)
                guest.repository.acceptInvitation(assertNotNull(guest.repository.peopleState.value.invitation).id).getOrThrow()
                runCurrent()
                assertEquals(RoomConnectionStatus.CONNECTING, guest.repository.state.value.status)

                opening.cancel()
                runCurrent()
                opening.join()
                runCurrent()
                assertTrue(opening.isCancelled)
                assertEquals(RoomConnectionStatus.IDLE, host.repository.state.value.status)
                assertEquals(RoomConnectionStatus.IDLE, guest.repository.state.value.status)
                assertTrue(
                    host.repository.peopleState.value.outgoingInvitations
                        .isEmpty(),
                )
                assertTrue(
                    guest.repository.canvasState.value.document.elements
                        .isEmpty(),
                )
                // An unopened bridge resets to its default local state; ready alone is not admission.
                assertEquals(CanvasLiveState(), host.repository.canvasState.value)
            } finally {
                network.close()
            }
        }

    private fun assertEmptyCanvases(vararg people: GroupNearbyFixture.Node) {
        people.forEach {
            assertTrue(
                it.repository.canvasState.value.document.elements
                    .isEmpty(),
            )
        }
    }

    private fun board(author: String): CanvasDocument =
        CanvasDocument(
            "saved-board",
            revision = 5,
            generation = 2,
            elements =
                listOf(
                    CanvasElement(
                        "old-note",
                        author,
                        CanvasBounds(10.0, 20.0, 300.0, 200.0),
                        CanvasContent.Note("Our previous work"),
                        version = 3,
                    ),
                ),
        )
}
