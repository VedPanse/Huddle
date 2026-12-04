package com.kotlinfoundation.koko.nearby

import com.kotlinfoundation.koko.data.BackgroundExecutor
import com.kotlinfoundation.koko.data.repository.NearbyRoomRepository
import com.kotlinfoundation.koko.data.repository.PeerProfileRepository
import com.kotlinfoundation.koko.data.source.nearby.NearbyDiscoveryPhase
import com.kotlinfoundation.koko.data.source.nearby.NearbyTransport
import com.kotlinfoundation.koko.data.source.nearby.NearbyTransportEvent
import com.kotlinfoundation.koko.domain.model.nearby.NearbyDiscoveryStatus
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
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** Exercises the real repository with native lifecycle evidence, without starting a radio. */
@OptIn(ExperimentalCoroutinesApi::class)
class NearbyRepositoryDiscoveryLifecycleTest {
    @Test
    fun `waiting for permission outlives the startup deadline without restarting or losing intent`() =
        runTest {
            val fixture = Fixture(this, NearbyDiscoveryPhase.WAITING_PERMISSION)
            try {
                fixture.start()
                val generation =
                    fixture.transport.starts
                        .single()
                        .generation
                assertEquals(NearbyDiscoveryStatus.WAITING_PERMISSION, fixture.repository.peopleState.value.discoveryStatus)
                advanceTimeBy(120_000)
                runCurrent()
                assertEquals(1, fixture.transport.starts.size)
                assertEquals(0, fixture.transport.refreshes)
                assertFalse(fixture.repository.peopleState.value.isDiscovering)
                assertTrue(fixture.repository.peopleState.value.isRestartingDiscovery)
                fixture.transport.phase(generation, NearbyDiscoveryPhase.STARTING)
                runCurrent()
                advanceTimeBy(9_999)
                runCurrent()
                assertEquals(1, fixture.transport.starts.size)
                fixture.transport.phase(generation, NearbyDiscoveryPhase.READY)
                runCurrent()
                assertTrue(fixture.repository.peopleState.value.isDiscovering)
                assertFalse(fixture.repository.peopleState.value.isRestartingDiscovery)
                assertEquals(generation, fixture.repository.peopleState.value.discoveryGeneration)
                assertNull(fixture.repository.peopleState.value.error)
            } finally {
                fixture.repository.close()
            }
        }

    @Test
    fun `radio power recovery accepts starting and ready for the retained generation`() =
        runTest {
            val fixture = Fixture(this, NearbyDiscoveryPhase.READY)
            try {
                fixture.start()
                val generation =
                    fixture.transport.starts
                        .single()
                        .generation
                fixture.transport.phase(generation, NearbyDiscoveryPhase.WAITING_RADIO, "Turn on Bluetooth.", retryable = false)
                runCurrent()
                assertEquals(NearbyDiscoveryStatus.WAITING_RADIO, fixture.repository.peopleState.value.discoveryStatus)
                assertFalse(fixture.repository.peopleState.value.isDiscovering)
                advanceTimeBy(45_000)
                runCurrent()
                assertEquals(1, fixture.transport.starts.size)
                fixture.transport.phase(generation, NearbyDiscoveryPhase.STARTING)
                runCurrent()
                assertEquals(NearbyDiscoveryStatus.STARTING, fixture.repository.peopleState.value.discoveryStatus)
                fixture.transport.phase(generation, NearbyDiscoveryPhase.READY)
                runCurrent()
                assertEquals(NearbyDiscoveryStatus.READY, fixture.repository.peopleState.value.discoveryStatus)
                assertEquals(generation, fixture.repository.peopleState.value.discoveryGeneration)
                assertTrue(fixture.repository.peopleState.value.isDiscovering)
                assertNull(fixture.repository.peopleState.value.error)
                assertEquals(1, fixture.transport.starts.size, "Power recovery resumes the existing foreground request.")
                assertEquals(0, fixture.transport.refreshes)
            } finally {
                fixture.repository.close()
            }
        }

    @Test
    fun `obsolete generation readiness and failure cannot change stopped or newer discovery`() =
        runTest {
            val fixture = Fixture(this, NearbyDiscoveryPhase.STARTING)
            try {
                fixture.start()
                val previous =
                    fixture.transport.starts
                        .single()
                        .generation
                fixture.repository.stopDiscovery().getOrThrow()
                val stopped = fixture.repository.peopleState.value.discoveryGeneration
                fixture.transport.phase(previous, NearbyDiscoveryPhase.READY)
                fixture.transport.phase(previous, NearbyDiscoveryPhase.FAILED, "Obsolete startup failed.")
                runCurrent()
                advanceTimeBy(30_000)
                runCurrent()
                assertEquals(NearbyDiscoveryStatus.STOPPED, fixture.repository.peopleState.value.discoveryStatus)
                assertEquals(stopped, fixture.repository.peopleState.value.discoveryGeneration)
                assertFalse(fixture.repository.peopleState.value.isDiscovering)
                assertEquals(1, fixture.transport.starts.size)
                assertNull(fixture.repository.peopleState.value.error)

                fixture.repository.startDiscovery().getOrThrow()
                runCurrent()
                val current =
                    fixture.transport.starts
                        .last()
                        .generation
                assertTrue(current > stopped)
                fixture.transport.phase(previous, NearbyDiscoveryPhase.READY)
                fixture.transport.phase(previous, NearbyDiscoveryPhase.FAILED, "An old failure must stay invisible.", retryable = false)
                runCurrent()
                assertEquals(NearbyDiscoveryStatus.STARTING, fixture.repository.peopleState.value.discoveryStatus)
                assertEquals(current, fixture.repository.peopleState.value.discoveryGeneration)
                assertFalse(fixture.repository.peopleState.value.isDiscovering)
                assertNull(fixture.repository.peopleState.value.error)

                fixture.transport.phase(current, NearbyDiscoveryPhase.READY)
                runCurrent()
                fixture.transport.phase(previous, NearbyDiscoveryPhase.FAILED, "Still obsolete.")
                runCurrent()
                advanceTimeBy(60_000)
                runCurrent()
                assertEquals(NearbyDiscoveryStatus.READY, fixture.repository.peopleState.value.discoveryStatus)
                assertTrue(fixture.repository.peopleState.value.isDiscovering)
                assertEquals(2, fixture.transport.starts.size)
                assertNull(fixture.repository.peopleState.value.error)
            } finally {
                fixture.repository.close()
            }
        }

    @Test
    fun `silent authorized startup hits its watchdog then retries with bounded exponential backoff`() =
        runTest {
            val fixture = Fixture(this, NearbyDiscoveryPhase.STARTING)
            try {
                fixture.start()
                advanceTimeBy(9_999)
                runCurrent()
                assertEquals(1, fixture.transport.starts.size)
                assertEquals(NearbyDiscoveryStatus.STARTING, fixture.repository.peopleState.value.discoveryStatus)
                advanceTimeBy(1)
                runCurrent()
                assertEquals(NearbyDiscoveryStatus.RETRYING, fixture.repository.peopleState.value.discoveryStatus)
                assertFalse(fixture.repository.peopleState.value.isDiscovering)
                assertEquals(1, fixture.transport.starts.size)

                fixture.transport.initialPhase = NearbyDiscoveryPhase.FAILED
                advanceTimeBy(999)
                runCurrent()
                assertEquals(1, fixture.transport.starts.size)
                advanceTimeBy(1)
                runCurrent()
                assertEquals(
                    11_000L,
                    fixture.transport.starts
                        .last()
                        .atMillis,
                )
                var count = 2
                for (delay in listOf(2_000L, 4_000L, 8_000L, 16_000L, 30_000L, 30_000L)) {
                    advanceTimeBy(delay - 1)
                    runCurrent()
                    assertEquals(count, fixture.transport.starts.size)
                    advanceTimeBy(1)
                    runCurrent()
                    count += 1
                    assertEquals(count, fixture.transport.starts.size)
                }
                assertEquals(
                    fixture.transport.starts.size,
                    fixture.transport.starts
                        .map { it.generation }
                        .distinct()
                        .size,
                )
                assertEquals(0, fixture.transport.refreshes)
                fixture.transport.phase(
                    fixture.transport.starts
                        .last()
                        .generation,
                    NearbyDiscoveryPhase.READY,
                )
                runCurrent()
                advanceTimeBy(60_000)
                runCurrent()
                assertEquals(count, fixture.transport.starts.size)
                assertTrue(fixture.repository.peopleState.value.isDiscovering)
                assertNull(fixture.repository.peopleState.value.error)
            } finally {
                fixture.repository.close()
            }
        }

    @Test
    fun `search again while ready preserves the healthy scanner and current generation`() =
        runTest {
            val fixture = Fixture(this, NearbyDiscoveryPhase.READY)
            try {
                fixture.start()
                val generation =
                    fixture.transport.starts
                        .single()
                        .generation
                repeat(3) {
                    fixture.repository.startDiscovery().getOrThrow()
                    runCurrent()
                }
                advanceTimeBy(120_000)
                runCurrent()
                assertEquals(1, fixture.transport.starts.size)
                assertEquals(0, fixture.transport.refreshes)
                assertEquals(0, fixture.transport.stops)
                assertEquals(generation, fixture.repository.peopleState.value.discoveryGeneration)
                assertTrue(fixture.repository.peopleState.value.isDiscovering)
            } finally {
                fixture.repository.close()
            }
        }

    @Test
    fun `stop cancels a scheduled startup retry and ignores late recovery callbacks`() =
        runTest {
            val fixture = Fixture(this, NearbyDiscoveryPhase.FAILED)
            try {
                fixture.start()
                val generation =
                    fixture.transport.starts
                        .single()
                        .generation
                assertEquals(NearbyDiscoveryStatus.RETRYING, fixture.repository.peopleState.value.discoveryStatus)
                fixture.repository.stopDiscovery().getOrThrow()
                fixture.transport.phase(generation, NearbyDiscoveryPhase.STARTING)
                fixture.transport.phase(generation, NearbyDiscoveryPhase.READY)
                runCurrent()
                advanceTimeBy(120_000)
                runCurrent()
                assertEquals(1, fixture.transport.starts.size)
                assertEquals(NearbyDiscoveryStatus.STOPPED, fixture.repository.peopleState.value.discoveryStatus)
                assertFalse(fixture.repository.peopleState.value.isDiscovering)
                assertFalse(fixture.repository.peopleState.value.isRestartingDiscovery)
                assertEquals(1, fixture.transport.stops)
            } finally {
                fixture.repository.close()
            }
        }

    private class Fixture(
        private val scope: TestScope,
        phase: NearbyDiscoveryPhase,
    ) {
        private val dispatcher = StandardTestDispatcher(scope.testScheduler)
        private val executor = BackgroundExecutor(dispatcher, reportError = {})
        val transport = LifecycleTransport(phase) { scope.testScheduler.currentTime }
        val repository =
            NearbyRoomRepository(
                transport,
                PeerProfileRepository(FakePeerProfileDao(), executor),
                dispatcher,
                executor,
                recoveryClock = { scope.testScheduler.currentTime },
            )

        suspend fun start() {
            repository.saveProfile("Alex", emptyList()).getOrThrow()
            repository.startDiscovery().getOrThrow()
            scope.runCurrent()
        }
    }

    private class LifecycleTransport(
        var initialPhase: NearbyDiscoveryPhase,
        private val clock: () -> Long,
    ) : NearbyTransport {
        data class Start(
            val generation: Long,
            val atMillis: Long,
        )

        private val callbacks = Channel<NearbyTransportEvent>(64)
        override val isSupported = true
        override val awaitsDiscoveryReady = true
        override val events = callbacks.receiveAsFlow()
        val starts = mutableListOf<Start>()
        var refreshes = 0
        var stops = 0

        override suspend fun start(endpointInfo: ByteArray) {
            error("The generation-aware startup API must be used.")
        }

        override suspend fun startDiscovery(
            endpointInfo: ByteArray,
            generation: Long,
        ) {
            starts += Start(generation, clock())
            phase(generation, initialPhase, if (initialPhase == NearbyDiscoveryPhase.FAILED) "Native startup failed." else null)
        }

        fun phase(
            generation: Long,
            phase: NearbyDiscoveryPhase,
            message: String? = null,
            retryable: Boolean = true,
        ) {
            callbacks.trySend(NearbyTransportEvent.DiscoveryStateChanged(generation, phase, message, retryable)).getOrThrow()
        }

        override suspend fun refreshDiscovery() {
            refreshes += 1
        }

        override suspend fun stopDiscovery() {
            stops += 1
        }

        override suspend fun connect(
            endpointId: String,
            endpointInfo: ByteArray,
        ) = Unit

        override suspend fun approve(endpointId: String) = Unit

        override suspend fun reject(endpointId: String) = Unit

        override suspend fun send(
            endpointId: String,
            bytes: ByteArray,
        ) = Unit

        override suspend fun disconnect(endpointId: String) = Unit

        override fun close() {
            callbacks.close()
        }
    }
}
