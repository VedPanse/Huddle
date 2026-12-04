package com.kotlinfoundation.koko.data.source.nearby

import io.github.aakira.napier.Napier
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
    val deliveries = MacNearbyDeliveries()

    @Volatile
    var terminalFailure: String? = null

    @Suppress("TooGenericExceptionCaught", "SwallowedException") // Malformed native input must be redacted; cancellation is rethrown.
    suspend fun readEvents(closed: AtomicBoolean, emit: suspend (NearbyTransportEvent) -> Unit, finish: suspend (String) -> Unit) {
        try {
            val input = process.inputStream.buffered()
            while (!closed.get() && terminalFailure == null) {
                val line = MacNearbyLineProtocol.readLine(input) ?: break
                val event = MacNearbyLineProtocol.decode(line, deliveries::complete)
                if (event != null) {
                    if (event is NearbyTransportEvent.Failure) {
                        Napier.i(macNearbyFailureDiagnostic(event), tag = "HuddleNearby")
                    }
                    when (event) {
                        is NearbyTransportEvent.Found -> {
                            discoveredEndpoints.add(event.endpointId)
                        }

                        is NearbyTransportEvent.Lost -> {
                            discoveredEndpoints.remove(event.endpointId)
                        }

                        is NearbyTransportEvent.Connected -> {
                            endpoints.add(event.endpointId)
                        }

                        is NearbyTransportEvent.Disconnected -> {
                            endpoints.remove(event.endpointId)
                            deliveries.disconnected(event.endpointId)
                        }

                        else -> {
                            Unit
                        }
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
        // The SDK may log peer metadata. Forward only the overlays' allowlisted diagnostic records.
        try {
            val buffer = ByteArray(2_048)
            val line = StringBuilder(INITIAL_DIAGNOSTIC_CAPACITY)
            var discarding = false
            while (true) {
                val count = process.errorStream.read(buffer)
                if (count < 0) break
                repeat(count) { index ->
                    val value = buffer[index].toInt() and DIAGNOSTIC_BYTE_MASK
                    if (value == NEWLINE_CODE) {
                        if (!discarding) macNearbyPacketMetric(line.toString())?.let { Napier.i(it, tag = "HuddleNearby") }
                        line.setLength(0)
                        discarding = false
                    } else if (!discarding) {
                        if (line.length >= MAX_DIAGNOSTIC_LENGTH || value !in FIRST_PRINTABLE_ASCII..LAST_PRINTABLE_ASCII) {
                            line.setLength(0)
                            discarding = true
                        } else {
                            line.append(value.toChar())
                        }
                    }
                }
            }
        } catch (_: IOException) {
            // Closing a child process closes its diagnostic pipe as well.
        }
    }
}

/** Typed fields are the entire log payload; peer identifiers and free-form error text stay private. */
internal fun macNearbyFailureDiagnostic(failure: NearbyTransportEvent.Failure): String =
    "native_failure domain=${safeMacNearbyErrorDomain(failure.nativeDomain) ?: "unclassified"} code=${failure.nativeCode ?: "unknown"}"

/** Exact allowlist: no surrounding SDK text, arbitrary labels, identifiers or payload data is retained. */
internal fun macNearbyPacketMetric(line: String): String? = line.takeIf { it in CHANNEL_TRIAL_RECORDS || WEAVE_PACKET_METRIC.matches(it) }

private val CHANNEL_TRIAL_RECORDS =
    setOf(
        "huddle_channel trial=baseline",
        "huddle_channel trial=candidate",
        "huddle_channel encrypted=gatt",
        "huddle_channel encrypted=l2cap",
    )

private val WEAVE_PACKET_METRIC =
    Regex(
        "huddle_weave role=(central|peripheral) phase=(negotiated|first_data|current_limit_changed) " +
            "(offered_bytes=[0-9]{1,5} )?negotiated_bytes=[0-9]{1,5} current_bytes=[0-9]{1,5}",
    )

private const val INITIAL_DIAGNOSTIC_CAPACITY = 160
private const val DIAGNOSTIC_BYTE_MASK = 0xFF
private const val NEWLINE_CODE = 10
private const val MAX_DIAGNOSTIC_LENGTH = 256
private const val FIRST_PRINTABLE_ASCII = 32
private const val LAST_PRINTABLE_ASCII = 126
