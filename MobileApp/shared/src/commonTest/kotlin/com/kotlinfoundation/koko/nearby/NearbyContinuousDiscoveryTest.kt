package com.kotlinfoundation.koko.nearby

import com.kotlinfoundation.koko.data.source.nearby.NearbyTransportEvent
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

@OptIn(ExperimentalCoroutinesApi::class)
class NearbyContinuousDiscoveryTest {
    @Test
    fun `asynchronous startup waits for native readiness and stopped discovery ignores late readiness`() =
        runTest {
            val network = FakeNearbyNetwork().apply { awaitsDiscoveryReady = true }
            val repository = network.repository("a", StandardTestDispatcher(testScheduler), recoveryClock = { testScheduler.currentTime })
            try {
                repository.saveProfile("Alex", emptyList()).getOrThrow()
                repository.startDiscovery().getOrThrow()
                assertFalse(repository.peopleState.value.isDiscovering)
                assertTrue(repository.peopleState.value.isRestartingDiscovery)
                assertNull(repository.peopleState.value.error)
                advanceTimeBy(10_000)
                runCurrent()
                assertEquals(1, network.startCalls)
                network.emit("a", NearbyTransportEvent.DiscoveryReady)
                runCurrent()
                assertTrue(repository.peopleState.value.isDiscovering)
                assertFalse(repository.peopleState.value.isRestartingDiscovery)
                repository.stopDiscovery().getOrThrow()
                network.emit("a", NearbyTransportEvent.DiscoveryReady)
                runCurrent()
                assertFalse(repository.peopleState.value.isDiscovering)
                assertFalse(repository.peopleState.value.isRestartingDiscovery)
            } finally {
                repository.close()
            }
        }

    @Test
    fun `failed starts recover with bounded backoff without restarting a healthy scanner`() =
        runTest {
            val network = FakeNearbyNetwork()
            val repository = network.repository("a", StandardTestDispatcher(testScheduler), recoveryClock = { testScheduler.currentTime })
            try {
                repository.saveProfile("Alex", emptyList()).getOrThrow()
                var remainingFailures = 8
                network.beforeStart = { if (remainingFailures-- > 0) error("Advertising temporarily failed.") }
                assertTrue(repository.startDiscovery().isFailure)
                assertFalse(repository.peopleState.value.isDiscovering)
                assertTrue(repository.peopleState.value.isRestartingDiscovery)
                var attempts = 1
                for (delay in listOf(1_000L, 2_000L, 4_000L, 8_000L, 16_000L, 30_000L, 30_000L, 30_000L)) {
                    advanceTimeBy(delay - 1)
                    runCurrent()
                    assertEquals(attempts, network.startCalls)
                    advanceTimeBy(1)
                    runCurrent()
                    attempts += 1
                    assertEquals(attempts, network.startCalls)
                }
                assertTrue(repository.peopleState.value.isDiscovering)
                assertFalse(repository.peopleState.value.isRestartingDiscovery)
                assertNull(repository.peopleState.value.error)
                advanceTimeBy(60_000)
                runCurrent()
                assertEquals(attempts, network.startCalls)
            } finally {
                repository.close()
            }
        }

    @Test
    fun `stopping cancels automatic startup recovery and manual retry overrides its deadline`() =
        runTest {
            val network = FakeNearbyNetwork()
            val repository = network.repository("a", StandardTestDispatcher(testScheduler), recoveryClock = { testScheduler.currentTime })
            try {
                repository.saveProfile("Alex", emptyList()).getOrThrow()
                network.beforeStart = { error("Advertising temporarily failed.") }
                assertTrue(repository.startDiscovery().isFailure)
                assertTrue(repository.startDiscovery().isFailure)
                assertEquals(2, network.startCalls)
                repository.stopDiscovery().getOrThrow()
                advanceTimeBy(60_000)
                runCurrent()
                assertEquals(2, network.startCalls)
                assertFalse(repository.peopleState.value.isRestartingDiscovery)
            } finally {
                repository.close()
            }
        }

    @Test
    fun `recoverable scanner failures restart automatically but permission failures wait for approval`() =
        runTest {
            val network = FakeNearbyNetwork()
            val repository = network.repository("a", StandardTestDispatcher(testScheduler), recoveryClock = { testScheduler.currentTime })
            try {
                repository.saveProfile("Alex", emptyList()).getOrThrow()
                repository.startDiscovery().getOrThrow()
                network.emit("a", NearbyTransportEvent.Failure("Scanning stopped.", discoveryStopped = true))
                runCurrent()
                assertFalse(repository.peopleState.value.isDiscovering)
                assertTrue(repository.peopleState.value.isRestartingDiscovery)
                advanceTimeBy(1_000)
                runCurrent()
                assertEquals(2, network.startCalls)
                assertTrue(repository.peopleState.value.isDiscovering)
                assertNull(repository.peopleState.value.error)
                network.emit(
                    "a",
                    NearbyTransportEvent.Failure(
                        "Allow Bluetooth for Huddle in Settings.",
                        discoveryStopped = true,
                        discoveryRetryable = false,
                    ),
                )
                runCurrent()
                advanceTimeBy(60_000)
                runCurrent()
                assertEquals(2, network.startCalls)
                assertFalse(repository.peopleState.value.isDiscovering)
                assertFalse(repository.peopleState.value.isRestartingDiscovery)
                assertEquals("Allow Bluetooth for Huddle in Settings.", repository.peopleState.value.error)
                network.emit("a", NearbyTransportEvent.DiscoveryReady)
                runCurrent()
                assertTrue(repository.peopleState.value.isDiscovering)
                assertNull(repository.peopleState.value.error)
            } finally {
                repository.close()
            }
        }

    @Test
    fun `passive peer failure remains invisible and retries while an invited peer failure is reported`() =
        runTest {
            val network = FakeNearbyNetwork()
            val dispatcher = StandardTestDispatcher(testScheduler)
            val first = network.repository("a", dispatcher, recoveryClock = { testScheduler.currentTime })
            val second = network.repository("b", dispatcher, recoveryClock = { testScheduler.currentTime })
            try {
                first.saveProfile("Alex", emptyList()).getOrThrow()
                second.saveProfile("Sam", emptyList()).getOrThrow()
                network.rejectNextConnection = true
                first.startDiscovery().getOrThrow()
                second.startDiscovery().getOrThrow()
                runCurrent()
                assertNull(first.peopleState.value.error)
                assertNull(second.peopleState.value.error)
                advanceTimeBy(1_000)
                runCurrent()
                assertEquals(1, first.peopleState.value.people.size)
                assertEquals(1, second.peopleState.value.people.size)
                assertEquals(2, network.startCalls)
                first.invite("b").getOrThrow()
                runCurrent()
                network.emit("a", NearbyTransportEvent.Failure("Invitation delivery failed.", "b"))
                runCurrent()
                assertEquals("Invitation delivery failed.", first.peopleState.value.error)
                assertTrue(first.peopleState.value.isDiscovering)
            } finally {
                first.close()
                second.close()
            }
        }
}
