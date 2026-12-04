package com.kotlinfoundation.koko.nearby

import com.kotlinfoundation.koko.data.BackgroundExecutor
import com.kotlinfoundation.koko.data.repository.HuddleHistoryRepository
import com.kotlinfoundation.koko.data.repository.NearbyRoomRepository
import com.kotlinfoundation.koko.data.repository.PeerProfileRepository
import com.kotlinfoundation.koko.data.source.nearby.NearbyProtocol
import com.kotlinfoundation.koko.data.source.nearby.NearbyTransport
import com.kotlinfoundation.koko.data.source.nearby.NearbyTransportEvent
import com.kotlinfoundation.koko.domain.model.canvas.CanvasBounds
import com.kotlinfoundation.koko.domain.model.canvas.CanvasCommand
import com.kotlinfoundation.koko.domain.model.canvas.CanvasContent
import com.kotlinfoundation.koko.domain.model.canvas.CanvasElement
import com.kotlinfoundation.koko.domain.model.drawing.DrawingPoint
import com.kotlinfoundation.koko.domain.model.drawing.DrawingStroke
import com.kotlinfoundation.koko.domain.model.drawing.RoomConnectionStatus
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** Exercises actual repositories and framing with native radio callbacks replaced by bounded channels. */
@OptIn(ExperimentalCoroutinesApi::class)
class NearbyRoomRepositoryTest {
    @Test
    fun `rich world objects remain private until admission then converge across the native protocol`() =
        runTest {
            val network = FakeNearbyNetwork()
            val dispatcher = StandardTestDispatcher(testScheduler)
            val host = network.repository("host", dispatcher)
            val guest = network.repository("guest", dispatcher)
            val observer = network.repository("observer", dispatcher)
            try {
                listOf(host to "Ved", guest to "Mia", observer to "Sam").forEach { (repo, name) ->
                    repo.saveProfile(name, emptyList()).getOrThrow()
                    repo.startDiscovery().getOrThrow()
                }
                runCurrent()
                host.invite("guest").getOrThrow()
                host.createHuddle().getOrThrow()
                val note = worldNote(host.state.value.participantId)
                host.submitCanvas(CanvasCommand.Add(note)).getOrThrow()
                runCurrent()
                assertPrivateWorldObjects(guest, observer)
                guest.acceptInvitation(requireNotNull(guest.peopleState.value.invitation).id).getOrThrow()
                advanceTimeBy(20)
                runCurrent()
                assertEquals(host.canvasState.value.document, guest.canvasState.value.document)
                assertEquals(
                    12_000.0,
                    guest.canvasState.value.document.elements
                        .single()
                        .bounds.x,
                )
                assertGuestCanEdit(host, guest, observer)
            } finally {
                host.close()
                guest.close()
                observer.close()
            }
        }

    @Test
    fun `public discovery exchanges real profiles but only explicit acceptance admits drawing`() =
        runTest {
            val network = FakeNearbyNetwork()
            val dispatcher = StandardTestDispatcher(testScheduler)
            val alex = network.repository("a", dispatcher)
            val sam = network.repository("b", dispatcher)
            try {
                alex.initialize().getOrThrow()
                assertNull(alex.peopleState.value.profile)
                assertFalse(alex.peopleState.value.isLoadingProfile)
                alex.saveProfile("Alex", jpegHeader(100, 100)).getOrThrow()
                sam.saveProfile("Sam", emptyList()).getOrThrow()
                alex.startDiscovery().getOrThrow()
                sam.startDiscovery().getOrThrow()
                runCurrent()

                assertDiscoveredProfiles(alex, sam)
                alex.invite("b").getOrThrow()
                runCurrent()
                val invitation = assertNotNull(sam.peopleState.value.invitation)
                assertEquals("Alex", invitation.from.profile.displayName)
                assertEquals(RoomConnectionStatus.IDLE, sam.state.value.status)

                sam.acceptInvitation(invitation.id).getOrThrow()
                runCurrent()
                assertEquals(RoomConnectionStatus.CONNECTED, alex.state.value.status)
                assertEquals(RoomConnectionStatus.CONNECTED, sam.state.value.status)
                assertTrue(alex.state.value.isHost)
                assertFalse(sam.state.value.isHost)
                assertEquals(2, sam.state.value.participants.size)
                assertTrue(
                    alex.state.value.inviteLinks
                        .isEmpty(),
                )
                assertTrue(sam.sendStroke(stroke("stroke", sam.state.value.participantId), 0).isFailure)
                alex.createHuddle().getOrThrow()
                runCurrent()
                assertTrue(sam.sendStroke(stroke("stroke", sam.state.value.participantId), 0).isSuccess)
                runCurrent()
                assertEquals(alex.state.value.board, sam.state.value.board)
                assertEquals(
                    sam.state.value.participantId,
                    alex.state.value.board.strokes
                        .single()
                        .authorId,
                )
            } finally {
                alex.close()
                sam.close()
            }
        }

    private fun assertDiscoveredProfiles(
        alex: NearbyRoomRepository,
        sam: NearbyRoomRepository,
    ) {
        assertEquals(
            "Sam",
            alex.peopleState.value.people
                .single()
                .profile.displayName,
        )
        assertEquals(
            jpegHeader(100, 100),
            sam.peopleState.value.people
                .single()
                .profile.photoBytes,
        )
        assertEquals(RoomConnectionStatus.IDLE, alex.state.value.status)
        assertEquals(RoomConnectionStatus.IDLE, sam.state.value.status)
    }

    @Test
    fun `late joining reconnecting clearing and leaving keep the host snapshot authoritative`() =
        runTest {
            val network = FakeNearbyNetwork()
            val dispatcher = StandardTestDispatcher(testScheduler)
            val host = network.repository("a", dispatcher)
            val first = network.repository("b", dispatcher)
            val second = network.repository("c", dispatcher)
            try {
                listOf(host to "Alex", first to "Sam", second to "Mia").forEach { (repo, name) ->
                    repo.saveProfile(name, emptyList()).getOrThrow()
                    repo.startDiscovery().getOrThrow()
                }
                runCurrent()
                host.invite("b").getOrThrow()
                runCurrent()
                acceptCurrentInvitation(first)
                host.createHuddle().getOrThrow()
                runCurrent()
                first.sendStroke(stroke("one", first.state.value.participantId), 0).getOrThrow()
                runCurrent()

                host.invite("c").getOrThrow()
                runCurrent()
                acceptCurrentInvitation(second)
                assertEquals(host.state.value.board, second.state.value.board)
                assertEquals(3, second.state.value.participants.size)
                assertTrue(first.clearBoard().isFailure)

                assertReconnect(network, host, first)

                host.clearBoard().getOrThrow()
                runCurrent()
                assertTrue(
                    first.state.value.board.strokes
                        .isEmpty(),
                )
                assertEquals(1L, first.state.value.board.generation)
                first.sendStroke(stroke("stale", first.state.value.participantId), 0).getOrThrow()
                runCurrent()
                assertTrue(
                    host.state.value.board.strokes
                        .isEmpty(),
                )
                assertNotNull(first.state.value.error)
                first.leave().getOrThrow()
                runCurrent()
                assertEquals(RoomConnectionStatus.IDLE, first.state.value.status)
                assertEquals(2, host.state.value.participants.size)
                host.leave().getOrThrow()
                runCurrent()
                assertEquals(RoomConnectionStatus.IDLE, second.state.value.status)
            } finally {
                host.close()
                first.close()
                second.close()
            }
        }

    @Test
    fun `declining preserves public profiles and malformed frames remove only the offending peer`() =
        runTest {
            val network = FakeNearbyNetwork()
            val dispatcher = StandardTestDispatcher(testScheduler)
            val alex = network.repository("a", dispatcher)
            val sam = network.repository("b", dispatcher)
            val mia = network.repository("c", dispatcher)
            try {
                listOf(alex to "Alex", sam to "Sam", mia to "Mia").forEach { (repo, name) ->
                    repo.saveProfile(name, emptyList()).getOrThrow()
                    repo.startDiscovery().getOrThrow()
                }
                runCurrent()
                alex.invite("b").getOrThrow()
                runCurrent()
                sam
                    .declineInvitation(
                        sam.peopleState.value.invitation!!
                            .id,
                    ).getOrThrow()
                runCurrent()
                assertNull(sam.peopleState.value.invitation)
                assertEquals(2, alex.peopleState.value.people.size)
                assertEquals(RoomConnectionStatus.CONNECTED, alex.state.value.status)
                network.send("b", "a", byteArrayOf(1))
                runCurrent()
                assertTrue(
                    alex.peopleState.value.people
                        .none { it.endpointId == "b" },
                )
                assertTrue(
                    alex.peopleState.value.people
                        .any { it.endpointId == "c" },
                )
                alex.invite("c").getOrThrow()
                runCurrent()
                mia
                    .acceptInvitation(
                        mia.peopleState.value.invitation!!
                            .id,
                    ).getOrThrow()
                runCurrent()
                assertEquals(RoomConnectionStatus.CONNECTED, mia.state.value.status)
            } finally {
                alex.close()
                sam.close()
                mia.close()
            }
        }

    @Test
    fun `healthy discovery retries retain the scanner and stopped callbacks cannot reopen public channels`() =
        runTest {
            val network = FakeNearbyNetwork()
            val dispatcher = StandardTestDispatcher(testScheduler)
            val alex = network.repository("a", dispatcher)
            val sam = network.repository("b", dispatcher)
            try {
                alex.saveProfile("Alex", emptyList()).getOrThrow()
                sam.saveProfile("Sam", emptyList()).getOrThrow()
                alex.startDiscovery().getOrThrow()
                alex.startDiscovery().getOrThrow()
                assertEquals(1, network.startCalls)
                sam.startDiscovery().getOrThrow()
                runCurrent()
                network.emit("a", NearbyTransportEvent.Failure("A single peer rejected its connection.", endpointId = "b"))
                runCurrent()
                assertTrue(alex.peopleState.value.isDiscovering)
                alex.startDiscovery().getOrThrow()
                runCurrent()
                assertEquals(2, network.startCalls)
                assertNull(alex.peopleState.value.error)
                alex.stopDiscovery().getOrThrow()
                runCurrent()
                val announcement =
                    NearbyProtocol.announcement(
                        sam.peopleState.value.profile!!
                            .id,
                    )
                network.emit("a", NearbyTransportEvent.Found("b", announcement))
                network.emit("a", NearbyTransportEvent.ConnectionRequested("b", announcement))
                runCurrent()
                assertFalse(alex.peopleState.value.isDiscovering)
                assertTrue(
                    alex.peopleState.value.people
                        .isEmpty(),
                )
                assertFalse(network.isConnected("a", "b"))
            } finally {
                alex.close()
                sam.close()
            }
        }

    private fun assertPrivateWorldObjects(
        guest: NearbyRoomRepository,
        observer: NearbyRoomRepository,
    ) {
        assertTrue(
            guest.canvasState.value.document.elements
                .isEmpty(),
        )
        assertTrue(
            observer.canvasState.value.document.elements
                .isEmpty(),
        )
    }

    private suspend fun TestScope.assertGuestCanEdit(
        host: NearbyRoomRepository,
        guest: NearbyRoomRepository,
        observer: NearbyRoomRepository,
    ) {
        val text = guestText(guest.state.value.participantId)
        guest.submitCanvas(CanvasCommand.Add(text)).getOrThrow()
        runCurrent()
        assertEquals(2, host.canvasState.value.document.elements.size)
        assertEquals(host.canvasState.value.document, guest.canvasState.value.document)
        assertTrue(
            observer.canvasState.value.document.elements
                .isEmpty(),
        )
        assertEquals(
            setOf(host.state.value.participantId, guest.state.value.participantId),
            host.canvasState.value.document.elements
                .map { it.authorId }
                .toSet(),
        )
    }

    private suspend fun TestScope.assertReconnect(
        network: FakeNearbyNetwork,
        host: NearbyRoomRepository,
        first: NearbyRoomRepository,
    ) {
        network.disconnect("a", "b")
        runCurrent()
        assertEquals(RoomConnectionStatus.DISCONNECTED, first.state.value.status)
        first.reconnect().getOrThrow()
        advanceTimeBy(20)
        runCurrent()
        assertEquals(RoomConnectionStatus.CONNECTED, first.state.value.status)
        assertTrue(first.canvasState.value.ready)
        assertEquals(host.state.value.board, first.state.value.board)
    }

    private fun worldNote(authorId: String) =
        CanvasElement(
            "world-note",
            authorId,
            CanvasBounds(12_000.0, -4_000.0, 300.0, 220.0),
            CanvasContent.Note("Far beyond the original board"),
        )

    private fun guestText(authorId: String) =
        CanvasElement(
            "guest-text",
            authorId,
            CanvasBounds(-800.0, 2_000.0, 200.0, 80.0),
            CanvasContent.Text("Hello, offline"),
        )

    private suspend fun TestScope.acceptCurrentInvitation(repository: NearbyRoomRepository) {
        repository
            .acceptInvitation(
                repository.peopleState.value.invitation!!
                    .id,
            ).getOrThrow()
        runCurrent()
    }

    private fun stroke(
        id: String,
        author: String,
    ) = DrawingStroke(id, author, 0xffa9f4c5, 0.006f, listOf(DrawingPoint(0.3f, 0.7f)))
}

internal class FakeNearbyNetwork {
    private val nodes = mutableMapOf<String, FakeTransport>()
    private val announcements = mutableMapOf<String, ByteArray>()
    private val connections = mutableSetOf<Set<String>>()
    var startCalls = 0
        private set
    var beforeStart: suspend (String) -> Unit = {}
    var reportFoundOnStart = true
    var awaitsDiscoveryReady = false
    var rejectNextConnection = false
    var connectionRequests = 0
        private set

    fun emit(
        id: String,
        event: NearbyTransportEvent,
    ) {
        nodes.getValue(id).emit(event)
    }

    fun isConnected(
        first: String,
        second: String,
    ): Boolean = setOf(first, second) in connections

    fun repository(
        id: String,
        dispatcher: CoroutineDispatcher,
        historyRepository: HuddleHistoryRepository? = null,
        recoveryClock: () -> Long =
            kotlin.time.TimeSource.Monotonic
                .markNow()
                .let { mark -> { mark.elapsedNow().inWholeMilliseconds } },
    ): NearbyRoomRepository {
        val transport = FakeTransport(id, this).also { nodes[id] = it }
        val executor = BackgroundExecutor(dispatcher, reportError = {})
        return NearbyRoomRepository(
            transport,
            PeerProfileRepository(FakePeerProfileDao(), executor),
            dispatcher,
            executor,
            historyRepository,
            recoveryClock = recoveryClock,
        )
    }

    suspend fun start(
        id: String,
        info: ByteArray,
    ) {
        startCalls += 1
        beforeStart(id)
        announcements[id] = info.copyOf()
        if (!reportFoundOnStart) return
        announcements.filterKeys { it != id }.forEach { (other, otherInfo) ->
            nodes.getValue(id).emit(NearbyTransportEvent.Found(other, otherInfo.copyOf()))
            nodes.getValue(other).emit(NearbyTransportEvent.Found(id, info.copyOf()))
        }
    }

    fun request(
        from: String,
        to: String,
        info: ByteArray,
    ) {
        connectionRequests += 1
        if (rejectNextConnection) {
            rejectNextConnection = false
            nodes.getValue(from).emit(NearbyTransportEvent.Failure("Bluetooth connection failed. Try again.", to))
            nodes.getValue(from).emit(NearbyTransportEvent.Disconnected(to))
            return
        }
        if (setOf(from, to) !in connections) nodes.getValue(to).emit(NearbyTransportEvent.ConnectionRequested(from, info.copyOf()))
    }

    fun approve(
        receiver: String,
        initiator: String,
    ) {
        if (!connections.add(setOf(receiver, initiator))) return
        nodes.getValue(receiver).emit(NearbyTransportEvent.Connected(initiator))
        nodes.getValue(initiator).emit(NearbyTransportEvent.Connected(receiver))
    }

    fun send(
        from: String,
        to: String,
        bytes: ByteArray,
    ) {
        check(setOf(from, to) in connections)
        nodes.getValue(to).emit(NearbyTransportEvent.BytesReceived(from, bytes.copyOf()))
    }

    fun disconnect(
        first: String,
        second: String,
    ) {
        if (!connections.remove(setOf(first, second))) return
        nodes.getValue(first).emit(NearbyTransportEvent.Disconnected(second))
        nodes.getValue(second).emit(NearbyTransportEvent.Disconnected(first))
    }

    fun stop(id: String) {
        announcements.remove(id)
        nodes.filterKeys { it != id }.values.forEach { it.emit(NearbyTransportEvent.Lost(id)) }
    }

    fun close(id: String) {
        connections.filter { id in it }.toList().forEach { connection -> disconnect(id, connection.first { it != id }) }
        stop(id)
    }

    private class FakeTransport(
        private val id: String,
        private val network: FakeNearbyNetwork,
    ) : NearbyTransport {
        private val callbacks = Channel<NearbyTransportEvent>(256)
        override val isSupported = true
        override val awaitsDiscoveryReady: Boolean get() = network.awaitsDiscoveryReady
        override val events = callbacks.receiveAsFlow()

        fun emit(event: NearbyTransportEvent) {
            callbacks.trySend(event).getOrThrow()
        }

        override suspend fun start(endpointInfo: ByteArray) {
            network.start(id, endpointInfo)
        }

        override suspend fun connect(
            endpointId: String,
            endpointInfo: ByteArray,
        ) {
            network.request(id, endpointId, endpointInfo)
        }

        override suspend fun approve(endpointId: String) {
            network.approve(id, endpointId)
        }

        override suspend fun reject(endpointId: String) = Unit

        override suspend fun send(
            endpointId: String,
            bytes: ByteArray,
        ) {
            network.send(id, endpointId, bytes)
        }

        override suspend fun disconnect(endpointId: String) {
            network.disconnect(id, endpointId)
        }

        override suspend fun stopDiscovery() {
            network.stop(id)
        }

        override fun close() {
            network.close(id)
        }
    }
}
