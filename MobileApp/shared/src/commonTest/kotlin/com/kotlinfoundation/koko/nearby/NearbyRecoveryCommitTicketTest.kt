package com.kotlinfoundation.koko.nearby

import com.kotlinfoundation.koko.data.repository.NearbyCrashRecoveryConfiguration
import com.kotlinfoundation.koko.data.repository.NearbyCrashRecoveryContext
import com.kotlinfoundation.koko.data.repository.NearbyCrashRecoveryTerminal
import com.kotlinfoundation.koko.data.repository.NearbyCrashRecoveryTerminalKind
import com.kotlinfoundation.koko.data.repository.NearbyCrashRecoveryValue
import com.kotlinfoundation.koko.data.repository.NearbyPeerDirectory
import com.kotlinfoundation.koko.data.repository.NearbyRecoveryCommitTicket
import com.kotlinfoundation.koko.data.repository.captureRecoveryCommitTicket
import com.kotlinfoundation.koko.data.source.nearby.NearbyCrashRecoveryCodec
import com.kotlinfoundation.koko.data.source.nearby.NearbyFramer
import com.kotlinfoundation.koko.data.source.nearby.NearbyMessage
import com.kotlinfoundation.koko.data.source.nearby.NearbyProtocol
import com.kotlinfoundation.koko.data.source.nearby.NearbyTransport
import com.kotlinfoundation.koko.data.source.nearby.NearbyTransportEvent
import com.kotlinfoundation.koko.data.source.nearby.RecoveryCommit
import com.kotlinfoundation.koko.domain.model.CanvasRecoveryCheckpoint
import com.kotlinfoundation.koko.domain.model.CanvasRecoveryStatus
import com.kotlinfoundation.koko.domain.model.PeerProfile
import com.kotlinfoundation.koko.domain.model.canvas.CanvasDocument
import com.kotlinfoundation.koko.domain.model.drawing.Participant
import com.kotlinfoundation.koko.util.canvas.canvasSha256
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** A durable final decision may finish delivery after retirement; public rediscovery cannot refresh its proof. */
class NearbyRecoveryCommitTicketTest {
    @Test
    fun `captured end handoff and reconfiguration decisions survive local context retirement`() =
        runTest {
            NearbyCrashRecoveryTerminalKind.entries.forEach { kind ->
                val fixture = Fixture(kind).apply { bind() }
                val ticket = assertNotNull(fixture.capture())
                fixture.context.retired = true
                fixture.current = null
                assertTrue(ticket.guard.current())
                fixture.directory.enqueue(ticket.endpoint, ticket.message, ticket.guard).await()
                assertEquals(ticket.message, fixture.transport.messages.single())
            }
        }

    @Test
    fun `ordinary commits never receive the terminal retirement exception`() =
        runTest {
            val fixture = Fixture(null).apply { bind() }
            val ticket = assertNotNull(fixture.capture())
            fixture.context.retired = true
            fixture.current = null
            assertFalse(ticket.guard.current())
            assertNull(fixture.capture(), "A retired context cannot capture a fresh notification ticket.")
        }

    @Test
    fun `same endpoint and public UUID on a new native incarnation cannot reuse a captured proof`() =
        runTest {
            val fixture = Fixture().apply { bind() }
            val ticket = assertNotNull(fixture.capture())
            fixture.context.retired = true
            fixture.current = null
            fixture.directory.disconnected(ENDPOINT)
            fixture.bind()
            assertTrue(fixture.directory.connectionId(ENDPOINT) != ticket.connectionId)
            assertEquals(GUEST, fixture.directory[ENDPOINT]?.profile?.id)
            assertFalse(ticket.guard.current())
            assertNull(fixture.capture())
            assertTrue(fixture.transport.messages.isEmpty())
        }

    @Test
    fun `a different committed sequence or value invalidates the captured decision`() =
        runTest {
            val fixture = Fixture().apply { bind() }
            val ticket = assertNotNull(fixture.capture())
            val row = assertNotNull(fixture.context.row)
            fixture.context.row = row.copy(acceptedSequence = row.acceptedSequence + 1, committedSequence = row.committedSequence + 1)
            assertFalse(ticket.guard.current())
            assertNull(fixture.capture())
        }

    @Test
    fun `public identity without a current private binding cannot capture or retain a ticket`() =
        runTest {
            val fixture = Fixture().apply { bind() }
            val ticket = assertNotNull(fixture.capture())
            fixture.context.liveBindings.clear()
            assertFalse(ticket.guard.current())
            assertNull(fixture.capture())
            assertEquals(GUEST, fixture.directory[ENDPOINT]?.profile?.id)
        }

    @Test
    fun `same group replacement cannot inherit the old process proof`() =
        runTest {
            val fixture = Fixture().apply { bind() }
            val ticket = assertNotNull(fixture.capture())
            fixture.context.retired = true
            fixture.current = Fixture().context
            assertFalse(ticket.guard.current())
            assertNull(fixture.capture())
        }

    @Test
    fun `capture requires the exact durable ballot value sequence and fixed majority`() =
        runTest {
            val fixture = Fixture().apply { bind() }
            val packet = fixture.commit
            listOf(
                packet.copy(round = packet.round + 1),
                packet.copy(sequence = packet.sequence + 1),
                packet.copy(valueSha256 = "f".repeat(64)),
                packet.copy(voters = listOf(HOST)),
                packet.copy(voters = listOf(HOST, HOST)),
                packet.copy(groupId = "another-group"),
            ).forEach { assertNull(fixture.capture(it)) }
            assertNotNull(fixture.capture())
        }

    private class Fixture(
        kind: NearbyCrashRecoveryTerminalKind? = NearbyCrashRecoveryTerminalKind.ENDED,
    ) {
        val transport = RecordingTransport()
        val directory = NearbyPeerDirectory(transport)
        private val configuration =
            NearbyCrashRecoveryConfiguration("group", "board", listOf(Participant(HOST, "Host"), Participant(GUEST, "Guest")))
        private val encodedConfiguration = NearbyCrashRecoveryCodec.configuration(configuration)
        private val terminal =
            kind?.let {
                if (it == NearbyCrashRecoveryTerminalKind.RECONFIGURE) {
                    NearbyCrashRecoveryTerminal(it, configuration.copy(groupId = "next-group"), HOST, "c".repeat(64))
                } else {
                    NearbyCrashRecoveryTerminal(it)
                }
            }
        private val value = NearbyCrashRecoveryValue(CanvasDocument("board"), HOST, "final-operation", HOST, terminal = terminal)
        private val encoded = NearbyCrashRecoveryCodec.value(value)
        private val digest = canvasSha256(encoded.encodeToByteArray())
        val context =
            NearbyCrashRecoveryContext(
                configuration,
                encodedConfiguration,
                canvasSha256(encodedConfiguration.encodeToByteArray()),
                null,
                mapOf(GUEST to "1".repeat(32)),
                mapOf(GUEST to "2".repeat(32)),
                HOST,
            ).apply {
                row =
                    CanvasRecoveryCheckpoint(
                        configuration.groupId,
                        HOST,
                        encodedConfiguration,
                        configurationSha256,
                        1,
                        HOST,
                        1,
                        HOST,
                        2,
                        encoded,
                        digest,
                        2,
                        encoded,
                        digest,
                        if (kind ==
                            null
                        ) {
                            CanvasRecoveryStatus.ACTIVE
                        } else if (kind ==
                            NearbyCrashRecoveryTerminalKind.HANDOFF
                        ) {
                            CanvasRecoveryStatus.HANDOFF_COMMITTED
                        } else {
                            CanvasRecoveryStatus.TERMINAL
                        },
                        0,
                    )
                value = this@Fixture.value
                committedVoters = setOf(HOST, GUEST)
                bindings[GUEST] = ENDPOINT
                liveBindings += GUEST
            }
        var current: NearbyCrashRecoveryContext? = context
        val commit = RecoveryCommit(configuration.groupId, 1, HOST, 2, digest, listOf(HOST, GUEST))

        suspend fun bind() {
            directory.found(ENDPOINT, NearbyProtocol.announcement(GUEST), PeerProfile(HOST, "Host"))
            directory.connected(ENDPOINT)
            directory.publicProfile(ENDPOINT, PeerProfile(GUEST, "Guest"), HOST)
        }

        fun capture(message: RecoveryCommit = commit): NearbyRecoveryCommitTicket? =
            captureRecoveryCommitTicket(context, GUEST, message, directory) { current }
    }

    private class RecordingTransport : NearbyTransport {
        private val framer = NearbyFramer()
        val messages = mutableListOf<NearbyMessage>()
        override val isSupported = true
        override val events = emptyFlow<NearbyTransportEvent>()

        override suspend fun start(endpointInfo: ByteArray) = Unit

        override suspend fun connect(
            endpointId: String,
            endpointInfo: ByteArray,
        ) = Unit

        override suspend fun approve(endpointId: String) = Unit

        override suspend fun reject(endpointId: String) = Unit

        override suspend fun send(
            endpointId: String,
            bytes: ByteArray,
        ) {
            framer.accept(endpointId, bytes)?.let { messages += NearbyProtocol.decode(it) }
        }

        override suspend fun disconnect(endpointId: String) = Unit

        override suspend fun stopDiscovery() = Unit

        override fun close() = Unit
    }
}

private const val HOST = "host"
private const val GUEST = "guest"
private const val ENDPOINT = "private-guest-endpoint"
