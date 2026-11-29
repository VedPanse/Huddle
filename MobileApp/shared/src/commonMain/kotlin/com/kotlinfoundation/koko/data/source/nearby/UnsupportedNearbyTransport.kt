package com.kotlinfoundation.koko.data.source.nearby

import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.emptyFlow

/** Explicit capability boundary for targets whose native nearby implementation is not available. */
class UnsupportedNearbyTransport : NearbyTransport {
    override val isSupported = false
    override val events: Flow<NearbyTransportEvent> = emptyFlow()

    override suspend fun start(endpointInfo: ByteArray): Unit = error("Nearby discovery is not available on this device yet.")

    override suspend fun connect(
        endpointId: String,
        endpointInfo: ByteArray,
    ): Unit = error("Nearby discovery is not available on this device yet.")

    override suspend fun approve(endpointId: String) = Unit

    override suspend fun reject(endpointId: String) = Unit

    override suspend fun send(
        endpointId: String,
        bytes: ByteArray,
    ): Unit = error("Nearby discovery is not available on this device yet.")

    override suspend fun disconnect(endpointId: String) = Unit

    override suspend fun stopDiscovery() = Unit

    override fun close() = Unit
}
