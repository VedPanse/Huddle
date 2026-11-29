package com.kotlinfoundation.koko.data.source.nearby

import kotlinx.coroutines.flow.Flow

/** Native discovery/data boundary, implemented independently by Android, macOS and iOS. */
interface NearbyTransport {
    val isSupported: Boolean
    val events: Flow<NearbyTransportEvent>

    /** Start discovery and advertising, or update the announcement without dropping connections. */
    suspend fun start(endpointInfo: ByteArray)

    suspend fun connect(
        endpointId: String,
        endpointInfo: ByteArray,
    )

    suspend fun approve(endpointId: String)

    suspend fun reject(endpointId: String)

    suspend fun send(
        endpointId: String,
        bytes: ByteArray,
    )

    suspend fun disconnect(endpointId: String)

    suspend fun stopDiscovery()

    fun close()
}

/** Raw native callbacks. Public profiles and shared activities are validated by the repository. */
sealed interface NearbyTransportEvent {
    data class Found(
        val endpointId: String,
        // Native callback buffers retain identity equality and generated copy/hash behavior; distinct deliveries stay distinct.
        @Suppress("ArrayInDataClass")
        val endpointInfo: ByteArray,
    ) : NearbyTransportEvent

    data class Lost(
        val endpointId: String,
    ) : NearbyTransportEvent

    data class ConnectionRequested(
        val endpointId: String,
        // Native callback buffers retain identity equality and generated copy/hash behavior; distinct deliveries stay distinct.
        @Suppress("ArrayInDataClass")
        val endpointInfo: ByteArray,
    ) : NearbyTransportEvent

    data class Connected(
        val endpointId: String,
    ) : NearbyTransportEvent

    data class Disconnected(
        val endpointId: String,
    ) : NearbyTransportEvent

    data class BytesReceived(
        val endpointId: String,
        // Native callback buffers retain identity equality and generated copy/hash behavior; distinct deliveries stay distinct.
        @Suppress("ArrayInDataClass")
        val bytes: ByteArray,
    ) : NearbyTransportEvent

    data class Failure(
        val message: String,
    ) : NearbyTransportEvent
}

/** A stable application service identifier shared by the native platform implementations. */
object NearbyConfiguration {
    const val SERVICE_ID = "com.kotlinfoundation.koko.huddle.nearby.v3"
    const val MAX_PAYLOAD_BYTES = 24 * 1024
    const val MAX_ENDPOINT_INFO_BYTES = 120
}
