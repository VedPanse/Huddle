package com.kotlinfoundation.koko.data.repository

import com.kotlinfoundation.koko.data.BackgroundExecutor
import com.kotlinfoundation.koko.data.source.nearby.NearbyMessage
import com.kotlinfoundation.koko.data.source.nearby.NearbyTransportEvent
import com.kotlinfoundation.koko.domain.model.PeerProfile
import com.kotlinfoundation.koko.domain.model.nearby.NearbyPeopleState
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/** Pumps native signals through the repository's lock and preserves peer-specific failure cleanup. */
internal class NearbyEventPump(
    private val directory: NearbyPeerDirectory,
    private val people: StateFlow<NearbyPeopleState>,
    private val ownProfile: () -> PeerProfile,
    private val receiveMessage: suspend (String, NearbyMessage) -> Unit,
    private val disconnected: suspend (String) -> Unit,
    private val nativeFailure: (NearbyTransportEvent.Failure) -> Unit,
    private val discoveryReady: () -> Unit,
    private val operations: Mutex,
    private val backgroundExecutor: BackgroundExecutor,
    private val closing: StateFlow<Boolean>,
    private val reportError: (Throwable) -> Unit,
    private val disconnectInvalid: suspend (String) -> Unit,
    private val isActivityEndpoint: (String) -> Boolean,
    private val isDiscoveryRequested: () -> Boolean,
    private val publicEffects: suspend (PublicProfileEffects) -> Unit = {},
    private val discoveryStateChanged: (NearbyTransportEvent.DiscoveryStateChanged) -> Unit = {},
    private val diagnostic: (NearbyDiagnosticEvent) -> Unit = {},
) {
    suspend fun consume(source: Flow<NearbyTransportEvent>) {
        source.collect { event ->
            if (closing.value) return@collect
            val arrival =
                kotlin.time.TimeSource.Monotonic
                    .markNow()
            var decodedPacket = false
            backgroundExecutor
                .execute {
                    operations.withLock {
                        val wait = arrival.elapsedNow().inWholeMilliseconds
                        if (wait >= RECEIVE_WAIT_LOG_THRESHOLD_MILLIS && NearbySessionTrace.sample("receive_wait")) {
                            NearbySessionTrace.log("stage=receive_wait event=${event::class.simpleName} wait_ms=$wait")
                        }
                        receive(event) { decodedPacket = true }
                    }
                    Result.success(Unit)
                }.onFailure { error -> handleFailure(event, decodedPacket, error) }
        }
    }

    private suspend fun handleFailure(
        event: NearbyTransportEvent,
        decodedPacket: Boolean,
        error: Throwable,
    ) {
        if (event is NearbyTransportEvent.BytesReceived) {
            diagnostic(if (decodedPacket) NearbyDiagnosticEvent.PACKET_REJECTED else NearbyDiagnosticEvent.FRAME_REJECTED)
        }
        val endpoint =
            when (event) {
                is NearbyTransportEvent.Found -> event.endpointId
                is NearbyTransportEvent.BytesReceived -> event.endpointId
                is NearbyTransportEvent.Connected -> event.endpointId
                is NearbyTransportEvent.ConnectionRequested -> event.endpointId
                else -> null
            }
        operations.withLock {
            if (endpoint == null || isActivityEndpoint(endpoint)) reportError(error)
            if (endpoint != null) {
                if (directory.hasPublicCommandDispatcher) {
                    directory.disconnectPublic(endpoint)
                    disconnected(endpoint)
                } else {
                    disconnectInvalid(endpoint)
                }
            }
        }
    }

    private suspend fun receive(
        event: NearbyTransportEvent,
        packetDecoded: () -> Unit,
    ) {
        when (event) {
            NearbyTransportEvent.DiscoveryReady -> {
                discoveryReady()
            }

            is NearbyTransportEvent.DiscoveryStateChanged -> {
                discoveryStateChanged(event)
            }

            is NearbyTransportEvent.Found -> {
                if (isDiscoveryRequested()) {
                    diagnostic(NearbyDiagnosticEvent.NATIVE_FOUND)
                    directory.found(event.endpointId, event.endpointInfo, ownProfile())
                }
            }

            is NearbyTransportEvent.Lost -> {
                directory.lost(event.endpointId)
            }

            is NearbyTransportEvent.ConnectionRequested -> {
                directory.requested(
                    event.endpointId,
                    event.endpointInfo,
                    isDiscoveryRequested(),
                    people.value.profile,
                )
            }

            is NearbyTransportEvent.Connected -> {
                diagnostic(NearbyDiagnosticEvent.NATIVE_CONNECTED)
                if (directory.connected(event.endpointId)) publicEffects(directory.beginPublicProfile(event.endpointId, ownProfile()))
            }

            is NearbyTransportEvent.Disconnected -> {
                diagnostic(NearbyDiagnosticEvent.NATIVE_DISCONNECTED)
                disconnected(event.endpointId)
            }

            is NearbyTransportEvent.BytesReceived -> {
                receiveBytes(event, packetDecoded)
            }

            // Native connection rejection does not mean the advertiser/discoverer stopped.
            is NearbyTransportEvent.Failure -> {
                if (event.endpointId == null || isActivityEndpoint(event.endpointId)) nativeFailure(event)
            }
        }
    }

    private suspend fun receiveBytes(
        event: NearbyTransportEvent.BytesReceived,
        packetDecoded: () -> Unit,
    ) {
        directory.decodeFrame(event.endpointId, event.bytes)?.let { message ->
            packetDecoded()
            val started =
                kotlin.time.TimeSource.Monotonic
                    .markNow()
            val trace = NearbySessionTrace.describe(message)
            NearbySessionTrace.packet(trace, "decoded") { "" }
            val effects = directory.receivePublicProfile(event.endpointId, message, ownProfile())
            if (effects != null) {
                publicEffects(effects)
            } else {
                receiveMessage(event.endpointId, message)
                directory.publicProgress(event.endpointId)
            }
            NearbySessionTrace.packet(trace, "handled") { "handle_ms=${started.elapsedNow().inWholeMilliseconds}" }
        }
    }
}

private const val RECEIVE_WAIT_LOG_THRESHOLD_MILLIS = 100
