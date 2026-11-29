package com.kotlinfoundation.koko.data.source.nearby

import kotlinx.coroutines.CancellationException
import java.io.IOException
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicBoolean

/** Owns one helper process's endpoint directory and privacy-preserving pipe readers. */
internal class MacNearbySession(
    val process: Process,
) {
    val endpoints: MutableSet<String> = ConcurrentHashMap.newKeySet()
    val discoveredEndpoints: MutableSet<String> = ConcurrentHashMap.newKeySet()

    @Volatile
    var terminalFailure: String? = null

    @Suppress("TooGenericExceptionCaught", "SwallowedException") // Malformed native input must be redacted; cancellation is rethrown.
    suspend fun readEvents(closed: AtomicBoolean, emit: suspend (NearbyTransportEvent) -> Unit, finish: suspend (String) -> Unit) {
        try {
            val input = process.inputStream.buffered()
            while (!closed.get()) {
                val line = MacNearbyLineProtocol.readLine(input) ?: break
                val event = MacNearbyLineProtocol.decode(line)
                if (event != null) {
                    when (event) {
                        is NearbyTransportEvent.Found -> discoveredEndpoints.add(event.endpointId)
                        is NearbyTransportEvent.Lost -> discoveredEndpoints.remove(event.endpointId)
                        is NearbyTransportEvent.Connected -> endpoints.add(event.endpointId)
                        is NearbyTransportEvent.Disconnected -> endpoints.remove(event.endpointId)
                        else -> Unit
                    }
                    emit(event)
                }
            }
        } catch (error: CancellationException) {
            throw error
        } catch (error: Exception) {
            finish("Invalid response from Huddle's Bluetooth helper. Rebuild the helper and reopen Huddle.")
        }
    }

    fun drainDiagnostics() {
        // Drain SDK stderr continuously so verbose native logging cannot fill the process pipe.
        // Diagnostics may contain endpoint metadata; keep them out of UI and persistent storage.
        try {
            val buffer = ByteArray(2_048)
            while (process.errorStream.read(buffer) >= 0) {
                // Discard diagnostics after draining the process pipe.
            }
        } catch (_: IOException) {
            // Closing a child process closes its diagnostic pipe as well.
        }
    }
}
