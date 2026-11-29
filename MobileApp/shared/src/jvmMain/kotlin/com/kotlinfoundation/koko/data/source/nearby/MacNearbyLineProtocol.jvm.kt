package com.kotlinfoundation.koko.data.source.nearby

import kotlinx.coroutines.CancellableContinuation
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.channels.ClosedSendChannelException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.decodeFromString
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.io.ByteArrayOutputStream
import java.io.EOFException
import java.io.IOException
import java.io.InputStream
import java.nio.ByteBuffer
import java.nio.charset.CodingErrorAction
import java.nio.file.Files
import java.nio.file.Path
import java.util.Base64
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.ScheduledThreadPoolExecutor
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

internal fun requireValidMacNearbyEndpoint(endpointId: String) {
    require(
        endpointId.isNotBlank() && endpointId.toByteArray(Charsets.UTF_8).size <= 128 && endpointId.none { it < ' ' || it == '\u007f' },
    ) { "Invalid nearby endpoint." }
}

/** Internal only so protocol bounds can be tested without starting a native radio or child process. */
internal object MacNearbyLineProtocol {
    const val MAX_LINE_BYTES = 65_536
    private const val SDK_REVISION = "a2ba4a485152f4ea648e56ab09d4a1a27311487b"
    private val json = Json { ignoreUnknownKeys = true }

    fun encode(
        type: String,
        endpointId: String?,
        bytes: ByteArray?,
    ): ByteArray =
        (
            json.encodeToString(
                NativeBridgeRequest(type, endpointId, bytes?.let { Base64.getEncoder().encodeToString(it) }),
            ) + "\n"
        ).toByteArray(Charsets.UTF_8).also { require(it.size <= MAX_LINE_BYTES) }

    fun readLine(input: InputStream): ByteArray? {
        val line = ByteArrayOutputStream(1_024)
        while (true) {
            val byte = input.read()
            if (byte < 0) {
                if (line.size() == 0) return null
                throw EOFException("Incomplete nearby JSON line.")
            }
            if (byte == '\n'.code) return line.toByteArray()
            require(line.size() < MAX_LINE_BYTES) { "Nearby JSON line exceeds its byte limit." }
            line.write(byte)
        }
    }

    fun decode(line: ByteArray): NearbyTransportEvent? {
        require(line.size <= MAX_LINE_BYTES)
        val text =
            Charsets.UTF_8
                .newDecoder()
                .onMalformedInput(CodingErrorAction.REPORT)
                .onUnmappableCharacter(CodingErrorAction.REPORT)
                .decode(ByteBuffer.wrap(line))
                .toString()
        val response = json.decodeFromString<NativeBridgeResponse>(text)
        if (response.type == "ready") {
            require(response.mode == "ble" && response.revision == SDK_REVISION) { "Incompatible nearby helper." }
            return null
        }
        if (response.type == "failure") {
            return NearbyTransportEvent.Failure(response.message?.take(512)?.takeIf(String::isNotBlank) ?: "Nearby Bluetooth failed.")
        }
        val endpoint = requireNotNull(response.endpoint).also(::requireValidMacNearbyEndpoint)
        return when (response.type) {
            "found" -> {
                NearbyTransportEvent.Found(endpoint, decodeBytes(response.base64, NearbyConfiguration.MAX_ENDPOINT_INFO_BYTES, false))
            }

            "lost" -> {
                NearbyTransportEvent.Lost(endpoint)
            }

            "connection-requested" -> {
                NearbyTransportEvent.ConnectionRequested(
                    endpoint,
                    decodeBytes(response.base64, NearbyConfiguration.MAX_ENDPOINT_INFO_BYTES, false),
                )
            }

            "connected" -> {
                NearbyTransportEvent.Connected(endpoint)
            }

            "disconnected" -> {
                NearbyTransportEvent.Disconnected(endpoint)
            }

            "bytes" -> {
                NearbyTransportEvent.BytesReceived(endpoint, decodeBytes(response.base64, NearbyConfiguration.MAX_PAYLOAD_BYTES, true))
            }

            else -> {
                throw IllegalArgumentException("Unknown nearby bridge event.")
            }
        }
    }

    private fun decodeBytes(
        encoded: String?,
        maximum: Int,
        allowEmpty: Boolean,
    ): ByteArray {
        requireNotNull(encoded)
        require(encoded.length <= ((maximum + 2) / 3) * 4)
        return Base64.getDecoder().decode(encoded).also {
            require(it.size <= maximum && (allowEmpty || it.isNotEmpty())) { "Invalid nearby payload size." }
        }
    }
}

@Serializable
private data class NativeBridgeRequest(
    @SerialName("type") val type: String,
    @SerialName("endpoint") val endpoint: String? = null,
    @SerialName("base64") val base64: String? = null,
)

@Serializable
private data class NativeBridgeResponse(
    @SerialName("type") val type: String,
    @SerialName("endpoint") val endpoint: String? = null,
    @SerialName("base64") val base64: String? = null,
    @SerialName("message") val message: String? = null,
    @SerialName("mode") val mode: String? = null,
    @SerialName("revision") val revision: String? = null,
)
