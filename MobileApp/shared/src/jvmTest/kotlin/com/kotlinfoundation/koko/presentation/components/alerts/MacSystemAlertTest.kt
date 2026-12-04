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
            val folder = Files.createTempDirectory("huddle-alert-helper")
            try {
                val helper =
                    helper(
                        folder,
                        """
                        if [ "${'$'}#" -ne 1 ] || [ "${'$'}1" != "--show-system-alert" ]; then exit 2; fi
                        cat > /dev/null
                        printf '%s' '{"action":"primary"}'
                        """.trimIndent(),
                    )
                val result = withTimeout(5_000) { DesktopSystemAlertPresenter(helper, isMac = true).present(alert) }
                assertEquals(HuddleAlertResult.PRIMARY, result)
            } finally {
                folder.toFile().deleteRecursively()
            }
        }

    @Test
    fun `cancellation terminates the owned helper while it waits for a user decision`() =
        runBlocking {
            val folder = Files.createTempDirectory("huddle-alert-cancel")
            val marker = folder.resolve("running")
            val markerQuoted = "'" + marker.toString().replace("'", "'\"'\"'") + "'"
            try {
                val helper =
                    helper(
                        folder,
                        """
                        cat > /dev/null
                        printf '%s' "${'$'}${'$'}" > $markerQuoted
                        exec /bin/sleep 60
                        """.trimIndent(),
                    )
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

    private fun helper(
        folder: Path,
        body: String,
    ): Path =
        folder.resolve("helper.sh").also { path ->
            Files.writeString(path, "#!/bin/sh\nset -eu\n$body\n")
            check(path.toFile().setExecutable(true))
        }
}
