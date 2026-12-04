package com.kotlinfoundation.koko.presentation.components.alerts

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import java.nio.file.Files
import java.nio.file.Path
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** A radio-free process double proves the alert mode, bounded copy and cancellation ownership. */
class MacSystemAlertTest {
    private val alert = HuddleSystemAlert("permission", "Allow Bluetooth for Huddle", "Open Settings.", "Open Settings", "Not now")

    @Test
    fun `alert copy is JSON data and only exact known button results are accepted`() {
        val encoded =
            MacSystemAlertProtocol
                .encode(alert.copy(message = "Quoted \"copy\"\nwith unicode → and literal ${'$'}HOME"))
                .decodeToString()
        assertTrue(encoded.contains("\\\"copy\\\""))
        assertTrue(encoded.contains("\\n"))
        assertEquals(HuddleAlertResult.PRIMARY, MacSystemAlertProtocol.decode("""{"action":"primary"}""".encodeToByteArray()))
        assertEquals(HuddleAlertResult.SECONDARY, MacSystemAlertProtocol.decode("""{"action":"secondary"}""".encodeToByteArray()))
        assertFailsWith<IllegalStateException> { MacSystemAlertProtocol.decode("""{"action":"approve-permission"}""".encodeToByteArray()) }
        assertFailsWith<IllegalArgumentException> { MacSystemAlertProtocol.encode(alert.copy(message = "x".repeat(4097))) }
        assertFailsWith<IllegalArgumentException> { MacSystemAlertProtocol.decode(ByteArray(513)) }
    }

    @Test
    fun `desktop dispatches the separate alert mode without enabling a radio`() =
        runBlocking {
            val presenter = DesktopSystemAlertPresenter(helperCommand(), isMac = true)
            assertEquals(HuddleAlertResult.PRIMARY, withTimeout(5_000) { presenter.present(alert) })
        }

    @Test
    fun `cancellation terminates the owned helper while it waits for a user decision`() =
        runBlocking {
            val folder = Files.createTempDirectory("huddle-alert-cancel")
            val marker = folder.resolve("running")
            try {
                val helper = helperCommand() + marker.toString()
                withTimeout(5_000) {
                    val waiting = async { DesktopSystemAlertPresenter(helper, isMac = true).present(alert) }
                    while (!withContext(Dispatchers.IO) { Files.exists(marker) }) delay(10)
                    val pid = withContext(Dispatchers.IO) { Files.readString(marker).toLong() }
                    waiting.cancelAndJoin()
                    while (ProcessHandle.of(pid).map { it.isAlive }.orElse(false)) delay(10)
                    assertFalse(ProcessHandle.of(pid).map { it.isAlive }.orElse(false))
                }
            } finally {
                folder.toFile().deleteRecursively()
            }
        }

    private fun helperCommand(): List<String> {
        val binary = if (System.getProperty("os.name").startsWith("Windows")) "java.exe" else "java"
        val java = Path.of(System.getProperty("java.home"), "bin", binary)
        val fixture = AlertProcessFixture::class.java
        val location = fixture.protectionDomain.codeSource.location
        return listOf(java.toString(), "-cp", Path.of(location.toURI()).toString(), fixture.name)
    }
}
