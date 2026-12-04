package com.kotlinfoundation.koko.data.source.nearby

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.io.ByteArrayOutputStream
import java.io.EOFException
import java.io.InputStream
import java.nio.ByteBuffer
import java.nio.charset.CodingErrorAction
import java.util.Base64
import java.util.UUID

internal fun requireValidMacNearbyEndpoint(endpointId: String) {
    require(
        endpointId.isNotBlank() && endpointId.toByteArray(Charsets.UTF_8).size <= MAX_ENDPOINT_BYTES &&
            endpointId.none { it < ' ' || it == '\u007f' },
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
        requestId: String? = null,
        generation: Long? = null,
    ): ByteArray {
        val line =
            json.encodeToString(
                NativeBridgeRequest(type, endpointId, bytes?.let { Base64.getEncoder().encodeToString(it) }, requestId, generation),
            ) + "\n"
        return line.toByteArray(Charsets.UTF_8).also { require(it.size <= MAX_LINE_BYTES) }
    }

    fun readLine(input: InputStream): ByteArray? {
        val line = ByteArrayOutputStream(INITIAL_LINE_CAPACITY)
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

    fun decode(
        line: ByteArray,
        onDelivered: (String, String?) -> Unit = { _, _ -> },
    ): NearbyTransportEvent? {
        require(line.size <= MAX_LINE_BYTES)
        val text =
            Charsets.UTF_8
                .newDecoder()
                .onMalformedInput(CodingErrorAction.REPORT)
                .onUnmappableCharacter(CodingErrorAction.REPORT)
                .decode(ByteBuffer.wrap(line))
                .toString()
        val response = json.decodeFromString<NativeBridgeResponse>(text)
        return when (response.type) {
            "ready" -> {
                require(response.mode == "ble" && response.revision == SDK_REVISION && response.deliveryAck == true) {
                    "Incompatible nearby helper."
                }
                null
            }

            "send-result" -> {
                val requestId = requireNotNull(response.requestId)
                require(requestId.length == UUID_TEXT_LENGTH && UUID.fromString(requestId).toString() == requestId)
                onDelivered(requestId, response.message?.take(MAX_ERROR_CHARACTERS))
                null
            }

            else -> {
                decodeEvent(response)
            }
        }
    }

    private fun decodeEvent(response: NativeBridgeResponse): NearbyTransportEvent =
        when (response.type) {
            "discovery-ready" -> {
                NearbyTransportEvent.DiscoveryReady
            }

            "discovery-state" -> {
                NearbyTransportEvent.DiscoveryStateChanged(
                    requireNotNull(response.generation),
                    NearbyDiscoveryPhase.valueOf(requireNotNull(response.phase)),
                    response.message?.take(MAX_ERROR_CHARACTERS),
                    response.discoveryRetryable,
                )
            }

            "failure" -> {
                NearbyTransportEvent.Failure(
                    response.message?.take(MAX_ERROR_CHARACTERS)?.takeIf(String::isNotBlank) ?: "Nearby Bluetooth failed.",
                    response.endpoint?.also(::requireValidMacNearbyEndpoint),
                    response.discoveryStopped,
                    response.discoveryRetryable,
                    safeMacNearbyErrorDomain(response.nativeDomain),
                    response.nativeCode,
                )
            }

            else -> {
                decodeEndpointEvent(response)
            }
        }

    private fun decodeEndpointEvent(response: NativeBridgeResponse): NearbyTransportEvent {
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
        require(encoded.length <= ((maximum + BASE64_INPUT_BLOCK_BYTES - 1) / BASE64_INPUT_BLOCK_BYTES) * BASE64_OUTPUT_BLOCK_CHARACTERS)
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
    @SerialName("request_id") val requestId: String? = null,
    @SerialName("generation") val generation: Long? = null,
)

@Serializable
private data class NativeBridgeResponse(
    @SerialName("type") val type: String,
    @SerialName("endpoint") val endpoint: String? = null,
    @SerialName("base64") val base64: String? = null,
    @SerialName("message") val message: String? = null,
    @SerialName("mode") val mode: String? = null,
    @SerialName("revision") val revision: String? = null,
    @SerialName("request_id") val requestId: String? = null,
    @SerialName("delivery_ack") val deliveryAck: Boolean? = null,
    @SerialName("generation") val generation: Long? = null,
    @SerialName("phase") val phase: String? = null,
    @SerialName("discovery_stopped") val discoveryStopped: Boolean = false,
    @SerialName("discovery_retryable") val discoveryRetryable: Boolean = true,
    @SerialName("native_domain") val nativeDomain: String? = null,
    @SerialName("native_code") val nativeCode: Long? = null,
)

/** Only fixed OS/SDK namespaces may enter diagnostics; unknown domain text is never retained. */
internal fun safeMacNearbyErrorDomain(domain: String?): String? =
    domain?.takeIf {
        it.length <= MAX_ERROR_DOMAIN_LENGTH && it in MAC_NEARBY_ERROR_DOMAINS
    }

private val MAC_NEARBY_ERROR_DOMAINS =
    setOf(
        "com.google.nearby.connections.error",
        "com.google.nearby.ble.error",
        "CBErrorDomain",
        "CBATTErrorDomain",
        "NSCocoaErrorDomain",
        "NSPOSIXErrorDomain",
    )

private const val MAX_ENDPOINT_BYTES = 128
private const val INITIAL_LINE_CAPACITY = 1_024
private const val MAX_ERROR_CHARACTERS = 512
private const val BASE64_INPUT_BLOCK_BYTES = 3
private const val BASE64_OUTPUT_BLOCK_CHARACTERS = 4

private const val UUID_TEXT_LENGTH = 36
private const val MAX_ERROR_DOMAIN_LENGTH = 64
