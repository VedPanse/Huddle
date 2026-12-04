package com.kotlinfoundation.koko.nearby

import com.kotlinfoundation.koko.data.repository.NearbyPeerDirectory
import com.kotlinfoundation.koko.data.repository.PublicConnectionCommand
import com.kotlinfoundation.koko.data.repository.PublicConnectionEffects
import com.kotlinfoundation.koko.data.repository.PublicConnectionWork
import com.kotlinfoundation.koko.data.source.nearby.NearbyProtocol
import com.kotlinfoundation.koko.data.source.nearby.NearbyTransport
import com.kotlinfoundation.koko.data.source.nearby.NearbyTransportEvent
import com.kotlinfoundation.koko.data.source.nearby.ProfileMetadataResponse
import com.kotlinfoundation.koko.domain.model.OrbColor
import com.kotlinfoundation.koko.domain.model.PeerProfile
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

/** Native waits run in the owning scope; discovery state and watchdogs remain synchronously available. */
@OptIn(ExperimentalCoroutinesApi::class)
class NearbyPublicConnectionCommandsTest {
    @Test
    fun `a pending native connect does not block another peer metadata exchange or its own expiry`() =
        runTest {
            val fixture = Fixture()
            val first = fixture.found("slow")
            fixture.transport.blockEndpoint = "slow"
            val waiting = launch { fixture.directory.executePublicCommand(first) }
            try {
                runCurrent()
                assertEquals(listOf("slow"), fixture.transport.connections)
                val second = fixture.found("fast")
                assertEquals(
                    listOf("slow"),
                    fixture.transport.connections,
                    "Found only captures native work while the owner holds its lock.",
                )
                fixture.directory.executePublicCommand(second)
                fixture.directory.completePublicCommand(second)
                fixture.directory.requested("fast", fixture.announcement("fast"), true, fixture.owner)
                val approval = fixture.last("fast", PublicConnectionCommand.APPROVE)
                fixture.directory.executePublicCommand(approval)
                fixture.directory.completePublicCommand(approval)
                assertTrue(fixture.directory.connected("fast"))
                val metadata =
                    fixture.directory
                        .beginPublicProfile("fast", fixture.owner)
                        .outgoing
                        .single()
                fixture.directory.receivePublicProfile(
                    "fast",
                    ProfileMetadataResponse(fixture.profileId("fast"), "Fast", OrbColor.EMERALD.id, 1),
                    fixture.owner,
                )
                fixture.directory.completePublicWork(metadata)
                assertEquals(
                    "fast",
                    fixture.directory.people
                        .single()
                        .endpointId,
                )
                assertTrue(waiting.isActive)
                fixture.now = 20_000
                fixture.directory.retryDiscovery(fixture.owner) { throw it }
                assertTrue(fixture.effects.flatMap { it.cancel }.any { it === first })
                val cleanup = fixture.last("slow", PublicConnectionCommand.DISCONNECT)
                assertFalse(fixture.directory.publicCommandCurrent(first))
                assertTrue(fixture.directory.publicCommandCurrent(cleanup))
                assertTrue(fixture.directory.connectionId("fast") != null)
            } finally {
                waiting.cancel()
                waiting.join()
            }
        }

    @Test
    fun `incoming nonce winner invalidates an outgoing completion without clearing its approval`() =
        runTest {
            val fixture = Fixture()
            val outgoing = fixture.found("peer")
            fixture.directory.requested("peer", fixture.announcement("peer"), true, fixture.owner)
            val approval = fixture.last("peer", PublicConnectionCommand.APPROVE)
            assertTrue(
                fixture.effects
                    .last()
                    .cancel
                    .any { it === outgoing },
            )
            fixture.directory.completePublicCommand(outgoing, IllegalStateException("Old outgoing attempt failed."))
            assertTrue(fixture.directory.publicCommandCurrent(approval))
            assertTrue(fixture.commands.none { it.command == PublicConnectionCommand.DISCONNECT })
            fixture.directory.executePublicCommand(approval)
            fixture.directory.completePublicCommand(approval)
            val count = fixture.commands.size
            fixture.directory.requested("peer", fixture.announcement("peer"), true, fixture.owner)
            assertEquals(count, fixture.commands.size, "Duplicate initiation callbacks cannot approve an already-approved attempt again.")
            assertTrue(fixture.directory.connected("peer"))
            assertFalse(fixture.directory.publicCommandCurrent(approval))
            fixture.directory.completePublicCommand(approval, IllegalStateException("Late approval callback."))
            assertNotNull(fixture.directory.connectionId("peer"))
        }

    @Test
    fun `watchdog cleanup blocks reverse retry until completion and stale failures cannot close the next attempt`() =
        runTest {
            val fixture = Fixture()
            val first = fixture.found("peer")
            fixture.now = 20_000
            fixture.directory.retryDiscovery(fixture.owner) { throw it }
            val cleanup = fixture.last("peer", PublicConnectionCommand.DISCONNECT)
            fixture.now = 21_000
            val beforeRetry = fixture.commands.size
            fixture.directory.retryDiscovery(fixture.owner) { throw it }
            assertEquals(beforeRetry, fixture.commands.size)
            assertFalse(fixture.directory.connected("peer"), "A closing old attempt cannot publish a fresh identity.")
            fixture.directory.executePublicCommand(cleanup)
            fixture.directory.completePublicCommand(cleanup)
            fixture.directory.retryDiscovery(fixture.owner) { throw it }
            val current = fixture.last("peer", PublicConnectionCommand.CONNECT)
            assertTrue(current.id != first.id)
            fixture.directory.completePublicCommand(first, IllegalStateException("Expired connect finally failed."))
            fixture.directory.completePublicCommand(cleanup, IllegalStateException("Expired cleanup finally failed."))
            assertTrue(fixture.directory.publicCommandCurrent(current))
            assertEquals(listOf("peer"), fixture.transport.disconnections)
        }

    @Test
    fun `stop cancels a handshake while retaining its bounded exact-peer cleanup work`() =
        runTest {
            val fixture = Fixture()
            val first = fixture.found("peer")
            fixture.directory.stopDiscovery(emptyList(), fixture.directory::disconnected)
            val cleanup = fixture.last("peer", PublicConnectionCommand.DISCONNECT)
            assertFalse(fixture.directory.publicCommandCurrent(first))
            assertTrue(fixture.directory.publicCommandCurrent(cleanup))
            assertTrue(fixture.effects.flatMap { it.cancel }.any { it === first })
            assertEquals(0, fixture.transport.disconnections.size)
            fixture.directory.executePublicCommand(cleanup)
            fixture.directory.completePublicCommand(cleanup)
            assertFalse(fixture.directory.publicCommandCurrent(cleanup))
            assertEquals(listOf("peer"), fixture.transport.disconnections)
        }

    @Test
    fun `invalid announcements are rejected outside discovery ownership and stalled cleanup expires`() =
        runTest {
            val fixture = Fixture()
            fixture.directory.requested("peer", "HDL6:old-profile".encodeToByteArray(), true, fixture.owner)
            val rejection = fixture.last("peer", PublicConnectionCommand.REJECT)
            assertTrue(fixture.transport.rejections.isEmpty())
            assertEquals(5_000L, rejection.timeoutMillis)
            fixture.directory.executePublicCommand(rejection)
            fixture.now = 5_000
            fixture.directory.retryDiscovery(fixture.owner) { throw it }
            assertFalse(fixture.directory.publicCommandCurrent(rejection))
            assertTrue(fixture.effects.flatMap { it.cancel }.any { it === rejection })
            assertEquals(listOf("peer"), fixture.transport.rejections)
        }

    private class Fixture {
        var now = 0L
        val owner = PeerProfile("person-a", "Owner")
        val transport = PendingTransport()
        val effects = mutableListOf<PublicConnectionEffects>()
        val directory = NearbyPeerDirectory(transport, clock = { now }, publicCommandEffects = { effects += it })
        val commands: List<PublicConnectionWork> get() = effects.flatMap { it.outgoing }

        fun profileId(endpoint: String): String = "person-z-$endpoint"

        fun announcement(endpoint: String): ByteArray = NearbyProtocol.announcement(profileId(endpoint))

        suspend fun found(endpoint: String): PublicConnectionWork {
            directory.found(endpoint, announcement(endpoint), owner)
            return last(endpoint, PublicConnectionCommand.CONNECT)
        }

        fun last(
            endpoint: String,
            command: PublicConnectionCommand,
        ): PublicConnectionWork =
            commands.last {
                it.endpointId == endpoint &&
                    it.command == command
            }
    }

    private class PendingTransport : NearbyTransport {
        val connections = mutableListOf<String>()
        val disconnections = mutableListOf<String>()
        val rejections = mutableListOf<String>()
        var blockEndpoint: String? = null
        private val gate = CompletableDeferred<Unit>()
        override val events = emptyFlow<NearbyTransportEvent>()
        override val isSupported = true

        override suspend fun start(endpointInfo: ByteArray) = Unit

        override suspend fun connect(
            endpointId: String,
            endpointInfo: ByteArray,
        ) {
            connections += endpointId
            if (endpointId == blockEndpoint) gate.await()
        }

        override suspend fun approve(endpointId: String) = Unit

        override suspend fun reject(endpointId: String) {
            rejections += endpointId
        }

        override suspend fun send(
            endpointId: String,
            bytes: ByteArray,
        ) = Unit

        override suspend fun disconnect(endpointId: String) {
            disconnections += endpointId
        }

        override suspend fun stopDiscovery() = Unit

        override fun close() = Unit
    }
}
