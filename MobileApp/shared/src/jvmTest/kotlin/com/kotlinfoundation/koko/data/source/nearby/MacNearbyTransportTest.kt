package com.kotlinfoundation.koko.data.source.nearby

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import java.io.ByteArrayInputStream
import java.io.EOFException
import java.io.File
import java.io.IOException
import java.nio.charset.CharacterCodingException
import java.nio.file.Path
import java.util.Base64
import java.util.UUID
import java.util.concurrent.TimeUnit
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** Protocol fixtures never launch a helper or instantiate a Bluetooth manager. */
class MacNearbyTransportTest {
    @Test
    fun `native discovery states preserve request generation and reject unknown phases`() {
        assertEquals(
            NearbyTransportEvent.DiscoveryStateChanged(71, NearbyDiscoveryPhase.WAITING_PERMISSION),
            MacNearbyLineProtocol.decode("""{"type":"discovery-state","generation":71,"phase":"WAITING_PERMISSION"}""".encodeToByteArray()),
        )
        assertEquals(
            NearbyTransportEvent.DiscoveryStateChanged(71, NearbyDiscoveryPhase.WAITING_RADIO, "Turn on Bluetooth.", false),
            MacNearbyLineProtocol.decode(
                """{"type":"discovery-state","generation":71,"phase":"WAITING_RADIO","message":"Turn on Bluetooth.","discovery_retryable":false}"""
                    .encodeToByteArray(),
            ),
        )
        assertFailsWith<IllegalArgumentException> {
            MacNearbyLineProtocol.decode("""{"type":"discovery-state","generation":71,"phase":"UNKNOWN"}""".encodeToByteArray())
        }
    }

    @Test
    fun `helper readiness and scoped failures retain their recovery evidence`() {
        assertEquals(
            NearbyTransportEvent.DiscoveryReady,
            MacNearbyLineProtocol.decode("""{"type":"discovery-ready"}""".toByteArray()),
        )
        assertEquals(
            NearbyTransportEvent.Failure("Bluetooth connection failed.", "failed-peer"),
            MacNearbyLineProtocol.decode(
                """{"type":"failure","endpoint":"failed-peer","message":"Bluetooth connection failed."}""".toByteArray(),
            ),
        )
        assertFailsWith<IllegalArgumentException> {
            MacNearbyLineProtocol.decode("""{"type":"failure","endpoint":""}""".toByteArray())
        }
    }

    @Test
    fun `discovery and byte callbacks preserve binary payloads`() {
        val announcement = byteArrayOf(0, 1, -1, 42)
        val found = assertIs<NearbyTransportEvent.Found>(decode("found", announcement))
        assertEquals("test-endpoint", found.endpointId)
        assertContentEquals(announcement, found.endpointInfo)

        val bytes = ByteArray(NearbyConfiguration.MAX_PAYLOAD_BYTES) { it.toByte() }
        val received = assertIs<NearbyTransportEvent.BytesReceived>(decode("bytes", bytes))
        assertContentEquals(bytes, received.bytes)
    }

    @Test
    fun `oversized or empty announcements and invalid base64 are rejected`() {
        assertFailsWith<IllegalArgumentException> {
            decode("found", ByteArray(NearbyConfiguration.MAX_ENDPOINT_INFO_BYTES + 1))
        }
        assertFailsWith<IllegalArgumentException> { decode("connection-requested", byteArrayOf()) }
        assertFailsWith<IllegalArgumentException> {
            MacNearbyLineProtocol.decode("""{"type":"bytes","endpoint":"test","base64":"%%%"}""".toByteArray())
        }
        assertFailsWith<IllegalArgumentException> {
            decode("bytes", ByteArray(NearbyConfiguration.MAX_PAYLOAD_BYTES + 1))
        }
    }

    @Test
    fun `malformed UTF8 unknown events and invalid endpoints are rejected`() {
        assertFailsWith<CharacterCodingException> { MacNearbyLineProtocol.decode(byteArrayOf(-1)) }
        assertFailsWith<IllegalArgumentException> {
            MacNearbyLineProtocol.decode("""{"type":"unknown","endpoint":"test"}""".toByteArray())
        }
        assertFailsWith<IllegalArgumentException> {
            MacNearbyLineProtocol.decode("""{"type":"connected","endpoint":""}""".toByteArray())
        }
    }

    @Test
    fun `bounded reader rejects an oversized line and a truncated final event`() {
        val oversized = ByteArray(MacNearbyLineProtocol.MAX_LINE_BYTES + 1) { 'a'.code.toByte() }
        assertFailsWith<IllegalArgumentException> { MacNearbyLineProtocol.readLine(ByteArrayInputStream(oversized)) }
        assertFailsWith<EOFException> { MacNearbyLineProtocol.readLine(ByteArrayInputStream("{\"type\":".toByteArray())) }
        assertNull(MacNearbyLineProtocol.readLine(ByteArrayInputStream(byteArrayOf())))
        assertContentEquals("{}".toByteArray(), MacNearbyLineProtocol.readLine(ByteArrayInputStream("{}\n".toByteArray())))
    }

    @Test
    fun `helper handshake must identify the pinned SDK and enabled BLE mode`() {
        val revision = "a2ba4a485152f4ea648e56ab09d4a1a27311487b"
        assertNull(
            MacNearbyLineProtocol.decode(
                """{"type":"ready","mode":"ble","revision":"$revision","delivery_ack":true}""".toByteArray(),
            ),
        )
        assertFailsWith<IllegalArgumentException> {
            MacNearbyLineProtocol.decode("""{"type":"ready","mode":"ble","revision":"$revision"}""".toByteArray())
        }
        assertFailsWith<IllegalArgumentException> {
            MacNearbyLineProtocol.decode("""{"type":"ready","mode":"dry-run","revision":"$revision"}""".toByteArray())
        }
        assertFailsWith<IllegalArgumentException> {
            MacNearbyLineProtocol.decode("""{"type":"ready","mode":"ble","revision":"outdated"}""".toByteArray())
        }
    }

    @Test
    fun `missing executable never reports nearby support`() {
        val transport = MacNearbyTransport(Dispatchers.Unconfined, Path.of("/tmp/huddle-helper-missing-${UUID.randomUUID()}"))
        assertFalse(transport.isSupported)
        transport.close()
        transport.close()
    }

    @Test
    fun `stalled command pipe forcibly terminates child and returns an actionable failure`() =
        runBlocking {
            val child = nonReadingChild()
            val writer = MacNearbyCommandWriter(Dispatchers.IO, timeoutMillis = 100)
            try {
                val failure =
                    assertFailsWith<IOException> {
                        withTimeout(5_000) {
                            // Fill the real OS pipe while the child deliberately never reads it.
                            repeat(256) { writer.write(child, ByteArray(MacNearbyLineProtocol.MAX_LINE_BYTES)) }
                        }
                    }
                assertTrue(failure.message.orEmpty().contains("retry nearby discovery"))
                assertTrue(child.waitFor(5, TimeUnit.SECONDS), "The owned child must be terminated by the IPC watchdog.")
                assertFalse(child.isAlive)
            } finally {
                writer.close()
                child.destroyForcibly()
            }
        }

    @Test
    fun `cancelling a command releases the blocked pipe without waiting for its deadline`() =
        runBlocking {
            val child = nonReadingChild()
            val writer = MacNearbyCommandWriter(Dispatchers.IO, timeoutMillis = 30_000)
            try {
                val sending =
                    launch {
                        repeat(256) { writer.write(child, ByteArray(MacNearbyLineProtocol.MAX_LINE_BYTES)) }
                    }
                delay(100)
                withTimeout(5_000) { sending.cancelAndJoin() }
                assertTrue(sending.isCancelled)
                assertTrue(child.waitFor(5, TimeUnit.SECONDS), "Cancellation must terminate the owned child and unblock its pipe.")
                assertFalse(child.isAlive)
            } finally {
                writer.close()
                child.destroyForcibly()
            }
        }

    private fun nonReadingChild(): Process {
        val executable = if (System.getProperty("os.name").startsWith("Windows")) "java.exe" else "java"
        val classpath =
            listOf(MacNearbyNonReadingChild::class.java, Unit::class.java).joinToString(File.pathSeparator) {
                Path
                    .of(
                        it.protectionDomain.codeSource.location
                            .toURI(),
                    ).toString()
            }
        return ProcessBuilder(
            Path.of(System.getProperty("java.home"), "bin", executable).toString(),
            "-cp",
            classpath,
            MacNearbyNonReadingChild::class.java.name,
        ).start()
    }

    private fun decode(
        type: String,
        bytes: ByteArray,
    ): NearbyTransportEvent? {
        val encoded = Base64.getEncoder().encodeToString(bytes)
        return MacNearbyLineProtocol.decode("""{"type":"$type","endpoint":"test-endpoint","base64":"$encoded"}""".toByteArray())
    }
}

/** Separate JVM process fixture: deliberately holds stdin open without reading it. */
internal object MacNearbyNonReadingChild {
    @JvmStatic
    fun main(arguments: Array<String>) {
        require(arguments.isEmpty())
        Thread.sleep(30_000)
    }
}
