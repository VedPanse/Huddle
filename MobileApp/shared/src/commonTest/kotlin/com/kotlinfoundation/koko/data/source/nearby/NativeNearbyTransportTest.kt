package com.kotlinfoundation.koko.data.source.nearby

import com.kotlinfoundation.koko.data.BackgroundExecutor
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** Exercises the shared callback boundary without a native SDK, platform permissions or radios. */
@OptIn(ExperimentalCoroutinesApi::class)
class NativeNearbyTransportTest {
    @Test
    fun `construction registers callbacks without starting native operations`() =
        runTest {
            val driver = FakeNativeNearbyDriver()
            val transport = NativeNearbyTransport(driver, StandardTestDispatcher(testScheduler))

            assertTrue(transport.isSupported)
            assertNotNull(driver.callbacks)
            assertTrue(driver.calls.isEmpty())
            assertEquals(0, driver.closeCount)

            transport.close()
            transport.close()
            assertNull(driver.callbacks)
            assertEquals(1, driver.closeCount)
            assertTrue(transport.events.toList().isEmpty())
        }

    @Test
    fun `invalid announcements endpoint ids and payloads never reach the driver`() =
        runTest {
            val driver = FakeNativeNearbyDriver(autoComplete = true)
            val transport = NativeNearbyTransport(driver, StandardTestDispatcher(testScheduler))
            try {
                listOf(byteArrayOf(), ByteArray(NearbyConfiguration.MAX_ENDPOINT_INFO_BYTES + 1)).forEach { info ->
                    assertFailsWith<IllegalArgumentException> { transport.start(info) }
                    assertFailsWith<IllegalArgumentException> { transport.connect("peer", info) }
                }
                listOf("", " ", "a".repeat(129), "é".repeat(65), "peer\n", "peer\u0000", "peer\u007f").forEach { endpoint ->
                    val operations =
                        listOf<suspend () -> Unit>(
                            { transport.connect(endpoint, announcement()) },
                            { transport.approve(endpoint) },
                            { transport.reject(endpoint) },
                            { transport.send(endpoint, byteArrayOf(1)) },
                            { transport.disconnect(endpoint) },
                        )
                    operations.forEach { operation -> assertFailsWith<IllegalArgumentException> { operation() } }
                }
                assertFailsWith<IllegalArgumentException> {
                    transport.send("peer", ByteArray(NearbyConfiguration.MAX_PAYLOAD_BYTES + 1))
                }
                assertTrue(driver.calls.isEmpty())
                assertEquals(0, driver.closeCount)

                val maximumAnnouncement = ByteArray(NearbyConfiguration.MAX_ENDPOINT_INFO_BYTES) { 1 }
                val maximumPayload = ByteArray(NearbyConfiguration.MAX_PAYLOAD_BYTES) { 2 }
                transport.start(maximumAnnouncement)
                transport.connect("é".repeat(64), maximumAnnouncement)
                transport.send("peer", maximumPayload)
                assertEquals(3, driver.calls.size)
                assertContentEquals(maximumAnnouncement, driver.calls[1].bytes)
                assertContentEquals(maximumPayload, driver.calls[2].bytes)
            } finally {
                transport.close()
            }
        }

    @Test
    fun `concurrent commands wait for each native completion and preserve their order`() =
        runTest {
            val driver = FakeNativeNearbyDriver()
            val transport = NativeNearbyTransport(driver, StandardTestDispatcher(testScheduler))
            try {
                val start = async { transport.start(announcement()) }
                val connect = async { transport.connect("peer", announcement()) }
                val send = async { transport.send("peer", byteArrayOf(7)) }
                runCurrent()
                assertEquals(listOf(NativeNearbyCommand.START), driver.calls.map { it.command })
                assertFalse(start.isCompleted)
                assertFalse(connect.isCompleted)
                assertFalse(send.isCompleted)

                driver.complete(0)
                runCurrent()
                assertTrue(start.isCompleted)
                assertEquals(listOf(NativeNearbyCommand.START, NativeNearbyCommand.CONNECT), driver.calls.map { it.command })
                assertFalse(connect.isCompleted)

                driver.complete(1)
                runCurrent()
                assertTrue(connect.isCompleted)
                assertEquals(
                    listOf(NativeNearbyCommand.START, NativeNearbyCommand.CONNECT, NativeNearbyCommand.SEND),
                    driver.calls.map { it.command },
                )
                assertFalse(send.isCompleted)
                driver.complete(2)
                runCurrent()
                start.await()
                connect.await()
                send.await()
            } finally {
                transport.close()
            }
        }

    @Test
    fun `a native command error releases the command lane without closing discovery`() =
        runTest {
            val driver = FakeNativeNearbyDriver()
            val transport = NativeNearbyTransport(driver, StandardTestDispatcher(testScheduler))
            try {
                val failed = async { runCatching { transport.connect("missing-peer", announcement()) } }
                val next = async { transport.start(announcement()) }
                runCurrent()
                driver.complete(0, "The nearby endpoint is no longer available.")
                runCurrent()

                val error = assertIs<IllegalStateException>(failed.await().exceptionOrNull())
                assertEquals("The nearby endpoint is no longer available.", error.message)
                assertEquals(NativeNearbyCommand.START, driver.calls[1].command)
                assertEquals(0, driver.closeCount)
                assertNotNull(driver.callbacks)
                driver.complete(1)
                runCurrent()
                next.await()
            } finally {
                transport.close()
            }
        }

    @Test
    fun `callback order and byte ownership survive native buffer reuse`() =
        runTest {
            val driver = FakeNativeNearbyDriver(autoComplete = true)
            val transport = NativeNearbyTransport(driver, StandardTestDispatcher(testScheduler))
            val listener = assertNotNull(driver.callbacks)
            val profile = announcement()
            val payload = byteArrayOf(7, 8, 9)
            val originalProfile = profile.copyOf()
            listener.found("peer", profile)
            listener.connectionRequested("peer", profile)
            listener.connected("peer")
            listener.bytesReceived("peer", payload)
            listener.lost("peer")
            listener.disconnected("peer")
            profile.fill(0)
            payload.fill(0)
            transport.close()

            val events = transport.events.toList()
            assertEquals(6, events.size)
            val found = assertIs<NearbyTransportEvent.Found>(events[0])
            val requested = assertIs<NearbyTransportEvent.ConnectionRequested>(events[1])
            assertContentEquals(originalProfile, found.endpointInfo)
            assertContentEquals(originalProfile, requested.endpointInfo)
            found.endpointInfo.fill(0)
            assertContentEquals(originalProfile, requested.endpointInfo)
            assertEquals(NearbyTransportEvent.Connected("peer"), events[2])
            val received = assertIs<NearbyTransportEvent.BytesReceived>(events[3])
            assertContentEquals(byteArrayOf(7, 8, 9), received.bytes)
            assertEquals(NearbyTransportEvent.Lost("peer"), events[4])
            assertEquals(NearbyTransportEvent.Disconnected("peer"), events[5])
        }

    @Test
    fun `native commands receive private copies of caller byte arrays`() =
        runTest {
            val driver = FakeNativeNearbyDriver()
            val transport = NativeNearbyTransport(driver, StandardTestDispatcher(testScheduler))
            val profile = announcement()
            val original = profile.copyOf()
            val operation = async { transport.start(profile) }
            runCurrent()

            val nativeBytes = assertNotNull(driver.calls.single().bytes)
            nativeBytes.fill(0)
            assertContentEquals(original, profile)
            profile.fill(4)
            assertContentEquals(ByteArray(original.size), nativeBytes)
            driver.complete(0)
            runCurrent()
            operation.await()
            transport.close()
        }

    @Test
    fun `a queued payload retains the bytes present when send was requested`() =
        runTest {
            val driver = FakeNativeNearbyDriver()
            val transport = NativeNearbyTransport(driver, StandardTestDispatcher(testScheduler))
            val payload = byteArrayOf(7, 8, 9)
            val start = async { transport.start(announcement()) }
            val send = async { transport.send("peer", payload) }
            runCurrent()
            assertEquals(1, driver.calls.size)
            payload.fill(0)

            driver.complete(0)
            runCurrent()
            assertEquals(NativeNearbyCommand.SEND, driver.calls[1].command)
            assertContentEquals(byteArrayOf(7, 8, 9), driver.calls[1].bytes)
            driver.complete(1)
            runCurrent()
            start.await()
            send.await()
            transport.close()
        }

    @Test
    fun `lost endpoints release discovery budget as people move away`() =
        runTest {
            val dispatcher = StandardTestDispatcher(testScheduler)
            val driver = FakeNativeNearbyDriver()
            val transport = NativeNearbyTransport(driver, dispatcher)
            val events = mutableListOf<NearbyTransportEvent>()
            val collector = backgroundScope.launch(dispatcher) { transport.events.toList(events) }
            val listener = assertNotNull(driver.callbacks)
            runCurrent()

            repeat(160) { index ->
                listener.found("peer-$index", announcement())
                listener.lost("peer-$index")
                runCurrent()
            }

            assertEquals(0, driver.closeCount)
            assertEquals(160, events.filterIsInstance<NearbyTransportEvent.Found>().size)
            assertEquals(160, events.filterIsInstance<NearbyTransportEvent.Lost>().size)
            assertTrue(events.none { it is NearbyTransportEvent.Failure })
            transport.close()
            runCurrent()
            assertTrue(collector.isCompleted)
        }

    @Test
    fun `queue overflow preserves the accepted prefix then reports failure and disconnects`() =
        runTest {
            val driver = FakeNativeNearbyDriver()
            val transport = NativeNearbyTransport(driver, StandardTestDispatcher(testScheduler))
            val listener = assertNotNull(driver.callbacks)
            listener.found("peer", announcement())
            listener.connected("peer")
            repeat(256) { index -> listener.bytesReceived("peer", byteArrayOf(index.toByte())) }

            assertEquals(1, driver.closeCount)
            assertNull(driver.callbacks)
            val events = transport.events.toList()
            assertIs<NearbyTransportEvent.Found>(events[0])
            assertEquals(NearbyTransportEvent.Connected("peer"), events[1])
            val payloads = events.filterIsInstance<NearbyTransportEvent.BytesReceived>()
            assertTrue(payloads.isNotEmpty())
            assertTrue(payloads.size < 256)
            assertEquals(payloads.indices.toList(), payloads.map { it.bytes.single().toInt() and 0xff })
            assertTerminalDisconnect(events, "peer")
            transport.close()
            assertEquals(1, driver.closeCount)
        }

    @Test
    fun `malformed native callbacks close safely and release every observed endpoint`() =
        runTest {
            val invalidCallbacks =
                listOf<(NativeNearbyListener) -> Unit>(
                    { it.found("peer", byteArrayOf()) },
                    { it.found("peer", ByteArray(NearbyConfiguration.MAX_ENDPOINT_INFO_BYTES + 1)) },
                    { it.connectionRequested("peer", byteArrayOf()) },
                    { it.connectionRequested("bad\n", announcement()) },
                    { it.lost("bad\u0000") },
                    { it.connected(" ") },
                    { it.disconnected("é".repeat(65)) },
                    { it.bytesReceived("bad\u007f", byteArrayOf(1)) },
                    { it.bytesReceived("peer", ByteArray(NearbyConfiguration.MAX_PAYLOAD_BYTES + 1)) },
                )
            invalidCallbacks.forEach { callback ->
                val driver = FakeNativeNearbyDriver()
                val transport = NativeNearbyTransport(driver, StandardTestDispatcher(testScheduler))
                val listener = assertNotNull(driver.callbacks)
                listener.found("peer", announcement())
                listener.connected("peer")

                callback(listener)

                assertEquals(1, driver.closeCount)
                assertNull(driver.callbacks)
                assertTerminalDisconnect(transport.events.toList(), "peer")
                transport.close()
                assertEquals(1, driver.closeCount)
            }
        }

    @Test
    fun `cancellation closes once ignores late native completion and rejects later commands`() =
        runTest {
            val driver = FakeNativeNearbyDriver()
            val transport = NativeNearbyTransport(driver, StandardTestDispatcher(testScheduler))
            val listener = assertNotNull(driver.callbacks)
            listener.found("peer", announcement())
            listener.connected("peer")
            val operation = launch { transport.send("peer", byteArrayOf(1)) }
            runCurrent()
            assertEquals(1, driver.calls.size)
            operation.cancel()
            runCurrent()
            operation.join()

            assertEquals(1, driver.closeCount)
            assertNull(driver.callbacks)
            driver.complete(0)
            driver.complete(0, "Late duplicate completion")
            listener.found("late-peer", announcement())
            listener.bytesReceived("late-peer", byteArrayOf(2))
            listener.failure("Late error")
            val events = transport.events.toList()
            assertTerminalDisconnect(events, "peer")
            assertEquals(1, events.filterIsInstance<NearbyTransportEvent.Failure>().size)
            assertFalse(events.any { it is NearbyTransportEvent.Found && it.endpointId == "late-peer" })

            val operations =
                listOf<suspend () -> Unit>(
                    { transport.start(announcement()) },
                    { transport.connect("peer", announcement()) },
                    { transport.approve("peer") },
                    { transport.reject("peer") },
                    { transport.send("peer", byteArrayOf(1)) },
                    { transport.disconnect("peer") },
                    { transport.stopDiscovery() },
                )
            operations.forEach { action -> assertFailsWith<IllegalStateException> { action() } }
            transport.close()
            assertEquals(1, driver.calls.size)
            assertEquals(1, driver.closeCount)
        }

    @Test
    fun `native command deadline fails closed rather than blocking the command lane forever`() =
        runTest {
            val driver = FakeNativeNearbyDriver()
            val transport = NativeNearbyTransport(driver, StandardTestDispatcher(testScheduler), commandTimeoutMillis = 100)
            val listener = assertNotNull(driver.callbacks)
            listener.found("peer", announcement())
            listener.connected("peer")
            val operation = async { runCatching { transport.send("peer", byteArrayOf(1)) } }
            runCurrent()
            advanceTimeBy(99)
            runCurrent()
            assertFalse(operation.isCompleted)
            assertEquals(0, driver.closeCount)

            advanceTimeBy(1)
            runCurrent()
            assertIs<TimeoutCancellationException>(operation.await().exceptionOrNull())
            assertEquals(1, driver.closeCount)
            assertNull(driver.callbacks)
            driver.complete(0)
            listener.connected("late-peer")
            assertTerminalDisconnect(transport.events.toList(), "peer")
            assertFailsWith<IllegalStateException> { transport.stopDiscovery() }
            transport.close()
            assertEquals(1, driver.calls.size)
            assertEquals(1, driver.closeCount)
        }

    @Test
    fun `closing a session immediately releases a command whose driver never completes`() =
        runTest {
            val driver = FakeNativeNearbyDriver()
            val transport = NativeNearbyTransport(driver, StandardTestDispatcher(testScheduler))
            val operation = async { runCatching { transport.start(announcement()) } }
            runCurrent()
            assertEquals(1, driver.calls.size)

            transport.close()
            runCurrent()

            assertTrue(operation.isCompleted)
            assertIs<IllegalStateException>(operation.await().exceptionOrNull())
            assertEquals(1, driver.closeCount)
            assertNull(driver.callbacks)
            driver.complete(0)
            driver.complete(0, "Late native failure")
            assertTrue(transport.events.toList().isEmpty())
            assertFailsWith<IllegalStateException> { transport.stopDiscovery() }
            transport.close()
            assertEquals(1, driver.closeCount)
        }

    @Test
    fun `terminal native failure leaves an awaiting event collector able to process teardown`() =
        runTest {
            val failureTriggers =
                listOf<(NativeNearbyListener) -> Unit>(
                    { it.bytesReceived("peer", ByteArray(NearbyConfiguration.MAX_PAYLOAD_BYTES + 1)) },
                    { listener -> repeat(256) { listener.bytesReceived("peer", byteArrayOf(it.toByte())) } },
                )
            listOf(NativeNearbyCommand.APPROVE, NativeNearbyCommand.SEND).forEach { command ->
                failureTriggers.forEach { triggerFailure ->
                    val dispatcher = StandardTestDispatcher(testScheduler)
                    val driver = FakeNativeNearbyDriver()
                    val transport = NativeNearbyTransport(driver, dispatcher)
                    val events = mutableListOf<NearbyTransportEvent>()
                    val reportedErrors = mutableListOf<Exception>()
                    val executor = BackgroundExecutor(dispatcher, reportError = { reportedErrors.add(it) })
                    var operationStarted = false
                    var commandResult: Result<Unit>? = null
                    val collector =
                        backgroundScope.launch(dispatcher) {
                            transport.events.collect { event ->
                                events.add(event)
                                val shouldExecute =
                                    when (command) {
                                        NativeNearbyCommand.APPROVE -> event is NearbyTransportEvent.ConnectionRequested
                                        NativeNearbyCommand.SEND -> event is NearbyTransportEvent.BytesReceived
                                        else -> false
                                    }
                                if (!operationStarted && shouldExecute) {
                                    operationStarted = true
                                    commandResult =
                                        executor.execute {
                                            when (command) {
                                                NativeNearbyCommand.APPROVE -> transport.approve("peer")
                                                NativeNearbyCommand.SEND -> transport.send("peer", byteArrayOf(7))
                                                else -> error("Unexpected regression-test command")
                                            }
                                            Result.success(Unit)
                                        }
                                }
                            }
                        }
                    val listener = assertNotNull(driver.callbacks)
                    listener.found("peer", announcement())
                    listener.connected("peer")
                    if (command == NativeNearbyCommand.APPROVE) {
                        listener.connectionRequested("peer", announcement())
                    } else {
                        listener.bytesReceived("peer", byteArrayOf(1))
                    }
                    runCurrent()
                    assertEquals(command, driver.calls.single().command)
                    assertNull(commandResult)
                    assertFalse(collector.isCompleted)

                    triggerFailure(listener)
                    runCurrent()

                    assertFailureTeardown(driver, transport, listener, collector, events, reportedErrors, commandResult)
                }
            }
        }

    private fun TestScope.assertFailureTeardown(
        driver: FakeNativeNearbyDriver,
        transport: NativeNearbyTransport,
        listener: NativeNearbyListener,
        collector: Job,
        events: MutableList<NearbyTransportEvent>,
        reportedErrors: List<Exception>,
        commandResult: Result<Unit>?,
    ) {
        val error = assertIs<IllegalStateException>(assertNotNull(commandResult).exceptionOrNull())
        assertEquals(1, reportedErrors.size)
        assertEquals(error.message, events.filterIsInstance<NearbyTransportEvent.Failure>().single().message)
        assertTerminalDisconnect(events, "peer")
        assertTrue(collector.isCompleted)
        assertFalse(collector.isCancelled)
        assertEquals(1, driver.closeCount)
        assertNull(driver.callbacks)
        val eventCount = events.size
        driver.complete(0)
        listener.failure("Late native failure")
        runCurrent()
        assertEquals(eventCount, events.size)
        transport.close()
        assertEquals(1, driver.closeCount)
    }

    private fun assertTerminalDisconnect(
        events: List<NearbyTransportEvent>,
        endpointId: String,
    ) {
        assertIs<NearbyTransportEvent.Failure>(events[events.lastIndex - 2])
        assertEquals(NearbyTransportEvent.Lost(endpointId), events[events.lastIndex - 1])
        assertEquals(NearbyTransportEvent.Disconnected(endpointId), events.last())
    }

    private fun announcement() = "HDL4:profile-id".encodeToByteArray()

    private class FakeNativeNearbyDriver(
        private val autoComplete: Boolean = false,
    ) : NativeNearbyDriver {
        var callbacks: NativeNearbyListener? = null
            private set
        val calls = mutableListOf<Call>()
        var closeCount = 0
            private set

        override fun setListener(listener: NativeNearbyListener?) {
            callbacks = listener
        }

        override fun execute(
            command: NativeNearbyCommand,
            endpointId: String?,
            bytes: ByteArray?,
            completion: (String?) -> Unit,
        ) {
            calls.add(Call(command, endpointId, bytes, completion))
            if (autoComplete) completion(null)
        }

        override fun close() {
            closeCount++
        }

        fun complete(
            index: Int,
            error: String? = null,
        ) = calls[index].completion(error)

        data class Call(
            val command: NativeNearbyCommand,
            val endpointId: String?,
            val bytes: ByteArray?,
            val completion: (String?) -> Unit,
        )
    }
}
