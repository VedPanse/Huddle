package com.kotlinfoundation.koko.nearby

import com.kotlinfoundation.koko.data.source.nearby.ActivityPhaseResponse
import com.kotlinfoundation.koko.data.source.nearby.CanvasWireMessage
import com.kotlinfoundation.koko.domain.model.canvas.CanvasBounds
import com.kotlinfoundation.koko.domain.model.canvas.CanvasCommand
import com.kotlinfoundation.koko.domain.model.canvas.CanvasContent
import com.kotlinfoundation.koko.domain.model.canvas.CanvasDocument
import com.kotlinfoundation.koko.domain.model.canvas.CanvasElement
import com.kotlinfoundation.koko.domain.model.drawing.RoomConnectionStatus
import com.kotlinfoundation.koko.domain.model.nearby.NearbyActivityPhase
import com.kotlinfoundation.koko.domain.model.nearby.NearbyInvitationStatus
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** Actual shared repositories/framing, exercising both host roles without claiming physical radio evidence. */
@OptIn(ExperimentalCoroutinesApi::class)
class NearbyStudioTest {
    @Test
    fun `immediate invitations admit waiting guests and the host choice opens everyone without reinviting`() =
        runTest {
            for ((hostName, guestName) in listOf("phone" to "mac", "mac" to "phone")) {
                val network = GroupNearbyFixture(StandardTestDispatcher(testScheduler))
                val host = network.node(hostName)
                val guest = network.node(guestName)
                val later = network.node("later")
                try {
                    listOf(host, guest, later).forEach { it.discover() }
                    runCurrent()
                    host.repository.invite(guest.endpoint).getOrThrow()
                    runCurrent()
                    assertNotNull(guest.repository.peopleState.value.invitation)
                    assertEquals(
                        NearbyActivityPhase.WAITING,
                        host.repository.peopleState.value.activity
                            ?.phase,
                    )
                    guest.repository.acceptInvitation(assertNotNull(guest.repository.peopleState.value.invitation).id).getOrThrow()
                    runCurrent()
                    assertWaiting(host, guest)
                    host.repository.invite(later.endpoint).getOrThrow()
                    runCurrent()
                    advanceTimeBy(21_000)
                    runCurrent()
                    assertWaiting(host, guest)
                    assertTrue(network.packets.none { it.message is CanvasWireMessage })
                    openAndJoinLater(network, host, guest, later)
                } finally {
                    network.close()
                }
            }
        }

    @Test
    fun `declined expired and failed invitations keep the intended group until explicit removal`() =
        runTest {
            val network = GroupNearbyFixture(StandardTestDispatcher(testScheduler))
            val host = network.node("host")
            val guest = network.node("guest")
            try {
                listOf(host, guest).forEach { it.discover() }
                runCurrent()
                host.repository.invite(guest.endpoint).getOrThrow()
                runCurrent()
                val first = assertNotNull(guest.repository.peopleState.value.invitation)
                guest.repository.declineInvitation(first.id).getOrThrow()
                runCurrent()
                assertStatus(host, guest.id, NearbyInvitationStatus.DECLINED)
                host.repository.retryInvitation(guest.id).getOrThrow()
                runCurrent()
                assertNotEquals(
                    first.id,
                    guest.repository.peopleState.value.invitation
                        ?.id,
                )
                advanceTimeBy(60_001)
                runCurrent()
                assertStatus(host, guest.id, NearbyInvitationStatus.EXPIRED)
                assertNull(guest.repository.peopleState.value.invitation)
                network.inviteDelivery = { error("Native send failed") }
                assertTrue(host.repository.retryInvitation(guest.id).isFailure)
                runCurrent()
                assertStatus(host, guest.id, NearbyInvitationStatus.FAILED)
                network.inviteDelivery = null
                host.repository.removeInvitee(guest.id).getOrThrow()
                runCurrent()
                assertNull(host.repository.peopleState.value.activity)
                assertNull(guest.repository.peopleState.value.activity)
                assertTrue(network.packets.none { it.message is CanvasWireMessage })
            } finally {
                network.close()
            }
        }

    @Test
    fun `removing an accepted waiting member revokes admission and ends an empty studio`() =
        runTest {
            val network = GroupNearbyFixture(StandardTestDispatcher(testScheduler))
            val host = network.node("host")
            val guest = network.node("guest")
            try {
                listOf(host, guest).forEach { it.discover() }
                runCurrent()
                host.repository.invite(guest.endpoint).getOrThrow()
                runCurrent()
                guest.repository.acceptInvitation(assertNotNull(guest.repository.peopleState.value.invitation).id).getOrThrow()
                runCurrent()
                assertWaiting(host, guest)
                host.repository.removeInvitee(guest.id).getOrThrow()
                runCurrent()
                assertNull(host.repository.peopleState.value.activity)
                assertNull(guest.repository.peopleState.value.activity)
                assertEquals(RoomConnectionStatus.IDLE, guest.repository.state.value.status)
                assertTrue(guest.repository.submitCanvas(CanvasCommand.Clear).isFailure)
            } finally {
                network.close()
            }
        }

    @Test
    fun `a failed board preflight and an obsolete target set leave all accepted guests waiting`() =
        runTest {
            val network = GroupNearbyFixture(StandardTestDispatcher(testScheduler))
            val host = network.node("host")
            val guest = network.node("guest")
            try {
                listOf(host, guest).forEach { it.discover() }
                runCurrent()
                host.repository.invite(guest.endpoint).getOrThrow()
                runCurrent()
                guest.repository.acceptInvitation(assertNotNull(guest.repository.peopleState.value.invitation).id).getOrThrow()
                runCurrent()
                val activity = assertNotNull(host.repository.peopleState.value.activity)
                assertTrue(host.repository.openHostedCanvas(activity.id, setOf("someone-else"), savedBoard()).isFailure)
                val invalid =
                    savedBoard().copy(
                        elements = listOf(savedBoard().elements.single().copy(content = CanvasContent.Photo("missing-photo"))),
                    )
                assertTrue(host.repository.openHostedCanvas(activity.id, setOf(guest.id), invalid).isFailure)
                assertWaiting(host, guest)
                assertTrue(network.packets.none { it.message is CanvasWireMessage })
                host.repository.openHostedCanvas(activity.id, setOf(guest.id), savedBoard()).getOrThrow()
                advanceTimeBy(30)
                runCurrent()
                assertEquals(host.repository.canvasState.value.document, guest.repository.canvasState.value.document)
            } finally {
                network.close()
            }
        }

    @Test
    fun `a public observer cannot open another hosts waiting studio`() =
        runTest {
            val network = GroupNearbyFixture(StandardTestDispatcher(testScheduler))
            val host = network.node("host")
            val guest = network.node("guest")
            val observer = network.node("observer")
            try {
                listOf(host, guest, observer).forEach { it.discover() }
                runCurrent()
                host.repository.invite(guest.endpoint).getOrThrow()
                runCurrent()
                guest.repository.acceptInvitation(assertNotNull(guest.repository.peopleState.value.invitation).id).getOrThrow()
                runCurrent()
                val activity = assertNotNull(host.repository.peopleState.value.activity)
                network.send(observer.endpoint, guest.endpoint, ActivityPhaseResponse(activity.id, "canvas"))
                runCurrent()
                assertWaiting(host, guest)
                assertTrue(
                    guest.repository.canvasState.value.document.elements
                        .isEmpty(),
                )
                assertTrue(host.repository.openHostedCanvas(activity.id, setOf(guest.id), savedBoard()).isSuccess)
                advanceTimeBy(30)
                runCurrent()
                assertEquals(host.repository.canvasState.value.document, guest.repository.canvasState.value.document)
            } finally {
                network.close()
            }
        }

    @Test
    fun `reconnecting a waiting guest preserves admission and can later open the canvas`() =
        runTest {
            val network = GroupNearbyFixture(StandardTestDispatcher(testScheduler))
            val host = network.node("host")
            val guest = network.node("guest")
            try {
                listOf(host, guest).forEach { it.discover() }
                runCurrent()
                host.repository.invite(guest.endpoint).getOrThrow()
                runCurrent()
                guest.repository.acceptInvitation(assertNotNull(guest.repository.peopleState.value.invitation).id).getOrThrow()
                runCurrent()
                guest.transport.disconnect(host.endpoint)
                runCurrent()
                assertEquals(RoomConnectionStatus.DISCONNECTED, guest.repository.state.value.status)
                guest.repository.reconnect().getOrThrow()
                runCurrent()
                assertWaiting(host, guest)
                val activity = assertNotNull(host.repository.peopleState.value.activity)
                host.repository.openHostedCanvas(activity.id, setOf(guest.id), savedBoard()).getOrThrow()
                advanceTimeBy(30)
                runCurrent()
                assertEquals(host.repository.canvasState.value.document, guest.repository.canvasState.value.document)
            } finally {
                network.close()
            }
        }

    @Test
    fun `rediscovering the admitted host resumes the same canvas without a manual reconnect`() =
        runTest {
            val network = GroupNearbyFixture(StandardTestDispatcher(testScheduler))
            val host = network.node("host")
            val guest = network.node("guest")
            try {
                listOf(host, guest).forEach { it.discover() }
                runCurrent()
                host.repository.invite(guest.endpoint).getOrThrow()
                runCurrent()
                guest.repository.acceptInvitation(assertNotNull(guest.repository.peopleState.value.invitation).id).getOrThrow()
                runCurrent()
                val activity = assertNotNull(host.repository.peopleState.value.activity)
                host.repository.openHostedCanvas(activity.id, setOf(guest.id), savedBoard()).getOrThrow()
                advanceTimeBy(30)
                runCurrent()
                guest.transport.disconnect(host.endpoint)
                runCurrent()
                assertEquals(RoomConnectionStatus.DISCONNECTED, guest.repository.state.value.status)
                host.transport.refreshDiscovery()
                advanceTimeBy(5_000)
                runCurrent()
                assertEquals(RoomConnectionStatus.CONNECTED, guest.repository.state.value.status)
                assertEquals(
                    activity.id,
                    guest.repository.peopleState.value.activity
                        ?.id,
                )
                assertEquals(
                    NearbyActivityPhase.CANVAS,
                    guest.repository.peopleState.value.activity
                        ?.phase,
                )
                assertEquals(host.repository.canvasState.value.document, guest.repository.canvasState.value.document)
            } finally {
                network.close()
            }
        }

    private suspend fun TestScope.openAndJoinLater(
        network: GroupNearbyFixture,
        host: GroupNearbyFixture.Node,
        guest: GroupNearbyFixture.Node,
        later: GroupNearbyFixture.Node,
    ) {
        val targetIds = setOf(guest.id, later.id)
        val activity = assertNotNull(host.repository.peopleState.value.activity)
        val seed = savedBoard()
        host.repository.openHostedCanvas(activity.id, targetIds, seed).getOrThrow()
        advanceTimeBy(30)
        runCurrent()
        assertEquals(2, network.invites().size)
        assertNotEquals(seed.id, activity.id)
        assertEquals(seed.copy(id = activity.id), guest.repository.canvasState.value.document)
        assertEquals(
            NearbyActivityPhase.CANVAS,
            guest.repository.peopleState.value.activity
                ?.phase,
        )
        assertTrue(
            later.repository.canvasState.value.document.elements
                .isEmpty(),
        )
        later.repository.acceptInvitation(assertNotNull(later.repository.peopleState.value.invitation).id).getOrThrow()
        advanceTimeBy(30)
        runCurrent()
        assertEquals(host.repository.canvasState.value.document, later.repository.canvasState.value.document)
        assertEquals(
            NearbyActivityPhase.CANVAS,
            later.repository.peopleState.value.activity
                ?.phase,
        )
        network.send(host.endpoint, guest.endpoint, ActivityPhaseResponse(activity.id, "waiting"))
        network.send(host.endpoint, guest.endpoint, ActivityPhaseResponse(activity.id, "canvas"))
        runCurrent()
        assertEquals(seed.copy(id = activity.id), guest.repository.canvasState.value.document)
        assertEquals(
            NearbyActivityPhase.CANVAS,
            guest.repository.peopleState.value.activity
                ?.phase,
        )
    }

    private fun assertWaiting(
        host: GroupNearbyFixture.Node,
        guest: GroupNearbyFixture.Node,
    ) {
        listOf(host, guest).forEach {
            assertEquals(RoomConnectionStatus.CONNECTED, it.repository.state.value.status)
            assertEquals(
                NearbyActivityPhase.WAITING,
                it.repository.peopleState.value.activity
                    ?.phase,
            )
            assertTrue(
                it.repository.canvasState.value.document.elements
                    .isEmpty(),
            )
        }
    }

    private fun assertStatus(
        host: GroupNearbyFixture.Node,
        guestId: String,
        status: NearbyInvitationStatus,
    ) {
        val selected = assertNotNull(host.repository.peopleState.value.activity).invitees.single()
        assertEquals(guestId, selected.profile.id)
        assertEquals(status, selected.status)
    }

    private fun savedBoard() =
        CanvasDocument(
            id = "old-larger-group",
            revision = 1,
            elements =
                listOf(
                    CanvasElement(
                        "old-note",
                        "former-participant",
                        CanvasBounds(0.0, 0.0, 250.0, 100.0),
                        content = CanvasContent.Note("Shared work"),
                    ),
                ),
        )
}
