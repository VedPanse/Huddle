package com.kotlinfoundation.koko.nearby

import com.kotlinfoundation.koko.data.repository.NearbyPeerDirectory
import com.kotlinfoundation.koko.data.source.nearby.NearbyProtocol
import com.kotlinfoundation.koko.data.source.nearby.NearbyTransport
import com.kotlinfoundation.koko.data.source.nearby.NearbyTransportEvent
import com.kotlinfoundation.koko.domain.model.PeerProfile
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** Public channels must converge despite asymmetric scanning without changing activity consent. */
class NearbyPeerDiscoveryMaintenanceTest {
    @Test
    fun `higher profile eventually dials when only it sees the peer`() =
        runTest {
            val fixture = Fixture("person-z")
            fixture.found("person-a")
            assertTrue(fixture.transport.requests.isEmpty())
            fixture.now = 2_999
            fixture.retry()
            assertTrue(fixture.transport.requests.isEmpty())
            fixture.now = 3_000
            fixture.retry()
            assertEquals(listOf(ENDPOINT), fixture.transport.requests)
            assertTrue(fixture.directory.people.isEmpty(), "A transport request never admits or invents a public profile.")
        }

    @Test
    fun `incoming handshake suppresses delayed reverse connection`() =
        runTest {
            val fixture = Fixture("person-z")
            fixture.found("person-a")
            fixture.directory.requested(ENDPOINT, announcement("person-a"), true, fixture.owner)
            fixture.now = 3_000
            fixture.retry()
            assertEquals(listOf(ENDPOINT), fixture.transport.approvals)
            assertTrue(fixture.transport.requests.isEmpty())
        }

    @Test
    fun `scan loss during handshake does not disconnect the peer`() =
        runTest {
            val fixture = Fixture("person-a")
            fixture.found("person-z")
            fixture.directory.lost(ENDPOINT)
            assertTrue(fixture.transport.disconnections.isEmpty())
            fixture.directory.connected(ENDPOINT)
            fixture.directory.publicProfile(ENDPOINT, PeerProfile("person-z", "Nearby"), fixture.owner.id)
            assertEquals(1, fixture.directory.people.size)
            fixture.now = 90_000
            fixture.retry()
            assertTrue(fixture.transport.disconnections.isEmpty())
            assertEquals(1, fixture.transport.requests.size)
        }

    @Test
    fun `a changed scan announcement cannot overwrite a connected channel identity`() =
        runTest {
            val fixture = Fixture("person-a")
            fixture.found("person-z")
            fixture.directory.connected(ENDPOINT)
            fixture.found("person-q")
            assertEquals(ENDPOINT, fixture.directory.announcedEndpoint("person-z"))
            assertNull(fixture.directory.announcedEndpoint("person-q"))
            fixture.directory.publicProfile(ENDPOINT, PeerProfile("person-z", "Nearby"), fixture.owner.id)
            assertEquals(
                "person-z",
                fixture.directory.people
                    .single()
                    .profile.id,
            )
        }

    @Test
    fun `silent handshake expires and retries only after a delay`() =
        runTest {
            val fixture = Fixture("person-a")
            fixture.found("person-z")
            fixture.now = 19_999
            fixture.retry()
            assertTrue(fixture.transport.disconnections.isEmpty())
            fixture.now = 20_000
            fixture.retry()
            assertEquals(listOf(ENDPOINT), fixture.transport.disconnections)
            assertEquals(1, fixture.transport.requests.size)
            fixture.directory.disconnected(ENDPOINT)
            fixture.now = 20_999
            fixture.retry()
            assertEquals(1, fixture.transport.requests.size)
            fixture.now = 21_000
            fixture.retry()
            assertEquals(2, fixture.transport.requests.size)
        }

    @Test
    fun `expired incoming handshake without a scan result releases its announcement`() =
        runTest {
            val fixture = Fixture("person-z")
            fixture.directory.requested(ENDPOINT, announcement("person-a"), true, fixture.owner)
            fixture.now = 20_000
            fixture.retry()
            assertEquals(listOf(ENDPOINT), fixture.transport.disconnections)
            assertNull(fixture.directory.announcedEndpoint("person-a"))
            fixture.now = 90_000
            fixture.retry()
            assertTrue(fixture.transport.requests.isEmpty())
            assertEquals(1, fixture.transport.disconnections.size)
        }

    @Test
    fun `expired handshake lost by scanner releases its announcement`() =
        runTest {
            val fixture = Fixture("person-a")
            fixture.found("person-z")
            fixture.directory.lost(ENDPOINT)
            fixture.now = 20_000
            fixture.retry()
            assertNull(fixture.directory.announcedEndpoint("person-z"))
            assertEquals(listOf(ENDPOINT), fixture.transport.disconnections)
        }

    @Test
    fun `failed public connection retries with backoff without duplicate found`() =
        runTest {
            val fixture = Fixture("person-a")
            fixture.transport.failConnect = true
            assertFailsWith<IllegalStateException> { fixture.found("person-z") }
            fixture.now = 999
            fixture.retry()
            assertEquals(1, fixture.transport.requests.size)
            fixture.now = 1_000
            fixture.retry()
            assertEquals(2, fixture.transport.requests.size)
            fixture.now = 2_999
            fixture.retry()
            assertEquals(2, fixture.transport.requests.size)
            fixture.now = 3_000
            fixture.transport.failConnect = false
            fixture.retry()
            assertEquals(3, fixture.transport.requests.size)
            assertEquals(1, fixture.errors.size)
        }

    @Test
    fun `failed incoming approval does not strand pending state`() =
        runTest {
            val fixture = Fixture("person-z")
            fixture.found("person-a")
            fixture.transport.failApprove = true
            assertFailsWith<IllegalStateException> {
                fixture.directory.requested(ENDPOINT, announcement("person-a"), true, fixture.owner)
            }
            fixture.now = 1_000
            fixture.retry()
            assertEquals(listOf(ENDPOINT), fixture.transport.requests)
        }

    @Test
    fun `stopping discovery prevents maintenance from reconnecting public peers`() =
        runTest {
            val fixture = Fixture("person-z")
            fixture.found("person-a")
            fixture.directory.stopDiscovery(emptyList()) { fixture.directory.disconnected(it) }
            fixture.now = 90_000
            fixture.retry()
            assertTrue(fixture.transport.requests.isEmpty())
        }

    @Test
    fun `maintenance preserves cancellation rather than reporting a retry failure`() =
        runTest {
            val fixture = Fixture("person-z")
            fixture.found("person-a")
            fixture.now = 3_000
            fixture.transport.cancelConnect = true
            assertFailsWith<CancellationException> { fixture.retry() }
            assertTrue(fixture.errors.isEmpty())
        }

    private class Fixture(
        id: String,
    ) {
        var now = 0L
        val owner = PeerProfile(id, "Owner")
        val transport = Transport()
        val directory = NearbyPeerDirectory(transport, clock = { now })
        val errors = mutableListOf<Throwable>()

        suspend fun found(profileId: String) = directory.found(ENDPOINT, announcement(profileId), owner)

        suspend fun retry() = directory.retryDiscovery(owner, errors::add)
    }

    private class Transport : NearbyTransport {
        val requests = mutableListOf<String>()
        val approvals = mutableListOf<String>()
        val disconnections = mutableListOf<String>()
        var failConnect = false
        var failApprove = false
        var cancelConnect = false
        override val events = emptyFlow<NearbyTransportEvent>()
        override val isSupported = true

        override suspend fun start(endpointInfo: ByteArray) = Unit

        override suspend fun connect(
            endpointId: String,
            endpointInfo: ByteArray,
        ) {
            requests += endpointId
            if (cancelConnect) throw CancellationException("Cancelled connection")
            check(!failConnect) { "Connection failed" }
        }

        override suspend fun approve(endpointId: String) {
            approvals += endpointId
            check(!failApprove) { "Approval failed" }
        }

        override suspend fun reject(endpointId: String) = Unit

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

    private companion object {
        const val ENDPOINT = "native-peer"

        fun announcement(profileId: String): ByteArray = NearbyProtocol.announcement(profileId)
    }
}
