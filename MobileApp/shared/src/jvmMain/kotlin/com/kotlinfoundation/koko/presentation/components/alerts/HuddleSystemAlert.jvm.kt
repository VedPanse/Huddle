package com.kotlinfoundation.koko.presentation.components.alerts

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import com.kotlinfoundation.koko.data.source.nearby.findMacNearbyHelperPath
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.awt.GraphicsEnvironment
import java.awt.Window
import java.io.IOException
import java.nio.file.Files
import java.nio.file.Path
import javax.swing.JOptionPane
import javax.swing.SwingUtilities
import kotlin.coroutines.resume

@Composable
actual fun rememberHuddleSystemAlertPresenter(): HuddleSystemAlertPresenter = remember { DesktopSystemAlertPresenter() }

/** UI-only helper invocation: this mode exits before native radio initialization. */
internal class DesktopSystemAlertPresenter(
    private val helperCommand: List<String> = listOf(findMacNearbyHelperPath().toAbsolutePath().toString()),
    private val isMac: Boolean = System.getProperty("os.name").startsWith("Mac", ignoreCase = true),
) : HuddleSystemAlertPresenter {
    override suspend fun present(alert: HuddleSystemAlert): HuddleAlertResult =
        presentations.withLock {
            if (isMac) presentMac(alert) else presentSwing(alert)
        }

    private suspend fun presentMac(alert: HuddleSystemAlert): HuddleAlertResult {
        require(Files.isExecutable(Path.of(helperCommand.first()))) { "Huddle's native alert helper is unavailable." }
        val request = MacSystemAlertProtocol.encode(alert)
        val windows =
            withContext(NonCancellable) {
                onAwt { Window.getWindows().filter { it.isVisible && it.isEnabled }.onEach { it.isEnabled = false } }
            }
        try {
            return withContext(Dispatchers.IO) {
                coroutineScope {
                    val process =
                        ProcessBuilder(helperCommand + "--show-system-alert")
                            .redirectError(ProcessBuilder.Redirect.DISCARD)
                            .start()
                    try {
                        process.outputStream.use { it.write(request) }
                        val response =
                            async(Dispatchers.IO) {
                                process.inputStream.use { it.readNBytes(MacSystemAlertProtocol.MAX_RESPONSE_BYTES + 1) }
                            }.await()
                        if (process.waitFor() != 0) throw IOException("Huddle's native alert could not be displayed.")
                        MacSystemAlertProtocol.decode(response)
                    } finally {
                        // Closing/cancelling a screen cannot leave an orphan modal window or blocked reader.
                        process.destroyForcibly()
                    }
                }
            }
        } finally {
            withContext(NonCancellable) {
                onAwt { windows.filter { it.isDisplayable }.forEach { it.isEnabled = true } }
            }
        }
    }

    private suspend fun presentSwing(alert: HuddleSystemAlert): HuddleAlertResult {
        if (GraphicsEnvironment.isHeadless()) return HuddleAlertResult.SECONDARY
        return suspendCancellableCoroutine { continuation ->
            SwingUtilities.invokeLater {
                if (!continuation.isActive) return@invokeLater
                val options = arrayOf(alert.primaryLabel, alert.secondaryLabel)
                val pane =
                    JOptionPane(alert.message, JOptionPane.INFORMATION_MESSAGE, JOptionPane.DEFAULT_OPTION, null, options, options[0])
                val dialog = pane.createDialog(alert.title)
                continuation.invokeOnCancellation { SwingUtilities.invokeLater { dialog.dispose() } }
                if (continuation.isActive) dialog.isVisible = true
                val result = if (pane.value == options[0]) HuddleAlertResult.PRIMARY else HuddleAlertResult.SECONDARY
                dialog.dispose()
                if (continuation.isActive) continuation.resume(result)
            }
        }
    }

    private suspend fun <T> onAwt(action: () -> T): T =
        suspendCancellableCoroutine { pending ->
            SwingUtilities.invokeLater {
                if (pending.isActive) {
                    val result = runCatching(action)
                    val failure = result.exceptionOrNull()
                    if (failure != null && failure !is Exception) throw failure
                    pending.resumeWith(result)
                }
            }
        }

    private companion object {
        val presentations = Mutex()
    }
}
