package com.kotlinfoundation.koko.data.source.nearby

import kotlinx.coroutines.flow.Flow

/** Native discovery/data boundary, implemented independently by Android, macOS and iOS. */
interface NearbyTransport : NearbyDiscoveryTransport {
    /** Bounds native dispatch before the SDK's hidden byte queue; completion still means terminal delivery. */
    val maximumConcurrentSends: Int get() = 16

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

    /** A delivery identity remains unique for this adapter lifetime, including cancelled sends. */
    suspend fun send(
        endpointId: String,
        bytes: ByteArray,
        deliveryId: String,
    ) = send(endpointId, bytes)

    /** Cancels one payload and invalidates only its peer channel if terminal delivery is uncertain. */
    suspend fun cancelSend(
        endpointId: String,
        deliveryId: String,
    ) = disconnect(endpointId)

    suspend fun disconnect(endpointId: String)

    fun close()
}

/** Foreground discovery/readiness capability; refreshing it preserves the separate peer data channels. */
interface NearbyDiscoveryTransport {
    val isSupported: Boolean

    /** False only after this adapter has irreversibly closed; restarting requires a new app session. */
    val canRestartDiscovery: Boolean get() = true

    /** Native adapters acknowledge startup only after advertising and scanner callbacks confirm readiness. */
    val awaitsDiscoveryReady: Boolean get() = false
    val events: Flow<NearbyTransportEvent>

    /** Start discovery and advertising, or update the announcement without dropping connections. */
    suspend fun start(endpointInfo: ByteArray)

    /** Retains this foreground request through radio changes. Events belong only to [generation]. */
    suspend fun startDiscovery(
        endpointInfo: ByteArray,
        generation: Long,
    ) = start(endpointInfo)

    /** Refresh only the native scanner, retaining advertisements, data channels and pending admission. */
    suspend fun refreshDiscovery() = Unit

    suspend fun stopDiscovery()
}

/** A native startup blocked by OS consent or radio state; retry requires the user to resolve it. */
class NearbyDiscoveryBlockedException(
    message: String,
) : IllegalStateException(message)

/** Native readiness distinguishes a pending system sheet from an SDK startup that can time out. */
enum class NearbyDiscoveryPhase { WAITING_PERMISSION, WAITING_RADIO, STARTING, READY, FAILED, STOPPED }

/** Raw native callbacks. Public profiles and shared activities are validated by the repository. */
sealed interface NearbyTransportEvent {
    data class DiscoveryStateChanged(
        val generation: Long,
        val phase: NearbyDiscoveryPhase,
        val message: String? = null,
        val retryable: Boolean = true,
    ) : NearbyTransportEvent

    /** Native advertising and scanning are confirmed ready after any required OS approval. */
    data object DiscoveryReady : NearbyTransportEvent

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
        val endpointId: String? = null,
        val discoveryStopped: Boolean = false,
        val discoveryRetryable: Boolean = true,
        val nativeDomain: String? = null,
        val nativeCode: Long? = null,
    ) : NearbyTransportEvent
}

/** A stable application service identifier shared by the native platform implementations. */
object NearbyConfiguration {
    const val SERVICE_ID = "com.kotlinfoundation.koko.huddle.nearby.v3"
    const val MAX_PAYLOAD_BYTES = 24 * 1024
    const val MAX_ENDPOINT_INFO_BYTES = 120
}
