package com.kotlinfoundation.koko.nearby

import com.kotlinfoundation.koko.data.source.nearby.NearbyTransportEvent
import com.kotlinfoundation.koko.domain.model.drawing.RoomConnectionStatus
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.async
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

@OptIn(ExperimentalCoroutinesApi::class)
class NearbyDiscoveryRetryTest {
    @Test
    fun `retry reconnects a visible peer when native discovery suppresses duplicate found callbacks`() =
        runTest {
            val network = FakeNearbyNetwork()
            val dispatcher = StandardTestDispatcher(testScheduler)
            val first = network.repository("a", dispatcher)
            val second = network.repository("b", dispatcher)
            try {
                first.saveProfile("Alex", emptyList()).getOrThrow()
                second.saveProfile("Sam", emptyList()).getOrThrow()
                network.rejectNextConnection = true
                first.startDiscovery().getOrThrow()
                second.startDiscovery().getOrThrow()
                runCurrent()
                assertEquals(1, network.connectionRequests)
                assertFalse(network.isConnected("a", "b"))
                assertTrue(
                    first.peopleState.value.people
                        .isEmpty(),
                )
                assertTrue(
                    second.peopleState.value.people
                        .isEmpty(),
                )
                network.reportFoundOnStart = false
                val initiator = listOf(first, second).minBy { assertNotNull(it.peopleState.value.profile).id }
                initiator.startDiscovery().getOrThrow()
                runCurrent()
                assertEquals(2, network.connectionRequests)
                assertTrue(network.isConnected("a", "b"))
                assertEquals(1, first.peopleState.value.people.size)
                assertEquals(1, second.peopleState.value.people.size)
                assertEquals(RoomConnectionStatus.IDLE, first.state.value.status)
                assertEquals(RoomConnectionStatus.IDLE, second.state.value.status)
                initiator.startDiscovery().getOrThrow()
                runCurrent()
                assertEquals(2, network.connectionRequests)
            } finally {
                first.close()
                second.close()
            }
        }

    @Test
    fun `stopped discovery restarts after a later profile load cleared the native error`() =
        runTest {
            val network = FakeNearbyNetwork()
            val repository = network.repository("a", StandardTestDispatcher(testScheduler))
            try {
                repository.saveProfile("Alex", emptyList()).getOrThrow()
                repository.startDiscovery().getOrThrow()
                network.emit(
                    "a",
                    NearbyTransportEvent.Failure("Bluetooth discovery failed.", discoveryStopped = true, discoveryRetryable = false),
                )
                runCurrent()
                assertFalse(repository.peopleState.value.isDiscovering)
                repository.initialize().getOrThrow()
                assertNull(repository.peopleState.value.error)
                repository.startDiscovery().getOrThrow()
                assertEquals(2, network.startCalls)
                assertTrue(repository.peopleState.value.isDiscovering)
            } finally {
                repository.close()
            }
        }

    @Test
    fun `retry keeps the previous error until native success and leaves failed starts stopped`() =
        runTest {
            val network = FakeNearbyNetwork()
            val repository = network.repository("a", StandardTestDispatcher(testScheduler))
            try {
                repository.saveProfile("Alex", emptyList()).getOrThrow()
                repository.startDiscovery().getOrThrow()
                network.emit(
                    "a",
                    NearbyTransportEvent.Failure("Bluetooth was unavailable.", discoveryStopped = true, discoveryRetryable = false),
                )
                runCurrent()
                val failure = CompletableDeferred<Unit>()
                network.beforeStart = { failure.await() }
                val failed = async { repository.startDiscovery() }
                runCurrent()
                assertEquals("Bluetooth was unavailable.", repository.peopleState.value.error)
                assertFalse(repository.peopleState.value.isDiscovering)
                failure.completeExceptionally(IllegalStateException("Bluetooth is still unavailable."))
                runCurrent()
                assertTrue(failed.await().isFailure)
                assertFalse(repository.peopleState.value.isDiscovering)
                val success = CompletableDeferred<Unit>()
                network.beforeStart = { success.await() }
                val retry = async { repository.startDiscovery() }
                runCurrent()
                assertEquals("Bluetooth is still unavailable.", repository.peopleState.value.error)
                success.complete(Unit)
                runCurrent()
                retry.await().getOrThrow()
                assertTrue(repository.peopleState.value.isDiscovering)
                assertNull(repository.peopleState.value.error)
            } finally {
                repository.close()
            }
        }

    @Test
    fun `profile changes and discovery retry preserve an admitted canvas and its native channel`() =
        runTest {
            val network = FakeNearbyNetwork()
            val dispatcher = StandardTestDispatcher(testScheduler)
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
                guest.acceptInvitation(assertNotNull(guest.peopleState.value.invitation).id).getOrThrow()
                runCurrent()
                host.createHuddle().getOrThrow()
                advanceTimeBy(100)
                runCurrent()
                val document = host.canvasState.value.document
                host.saveProfile("Alex updated", emptyList()).getOrThrow()
                assertEquals(2, network.startCalls)
                host.startDiscovery().getOrThrow()
                runCurrent()
                assertEquals(2, network.startCalls)
                assertTrue(network.isConnected("a", "b"))
                assertEquals(RoomConnectionStatus.CONNECTED, host.state.value.status)
                assertEquals(RoomConnectionStatus.CONNECTED, guest.state.value.status)
                assertEquals(document, host.canvasState.value.document)
                assertEquals(document, guest.canvasState.value.document)
                assertEquals(
                    "Alex updated",
                    guest.peopleState.value.people
                        .single()
                        .profile.displayName,
                )
            } finally {
                host.close()
                guest.close()
            }
        }
}
