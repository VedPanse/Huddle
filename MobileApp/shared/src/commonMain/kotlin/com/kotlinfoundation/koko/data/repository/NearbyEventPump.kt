package com.kotlinfoundation.koko.data.repository

import com.kotlinfoundation.koko.data.BackgroundExecutor
import com.kotlinfoundation.koko.data.source.nearby.NearbyMessage
import com.kotlinfoundation.koko.data.source.nearby.NearbyTransportEvent
import com.kotlinfoundation.koko.data.source.nearby.PublicProfileResponse
import com.kotlinfoundation.koko.data.source.nearby.asResponse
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
    private val nativeFailure: (String) -> Unit,
    private val operations: Mutex,
    private val backgroundExecutor: BackgroundExecutor,
    private val closing: StateFlow<Boolean>,
    private val reportError: (Throwable) -> Unit,
    private val disconnectInvalid: suspend (String) -> Unit,
) {
    suspend fun consume(source: Flow<NearbyTransportEvent>) {
        source.collect { event ->
            if (closing.value) return@collect
            backgroundExecutor
                .execute {
                    operations.withLock { receive(event) }
                    Result.success(Unit)
                }.onFailure { error ->
                    val endpoint =
                        when (event) {
                            is NearbyTransportEvent.BytesReceived -> event.endpointId
                            is NearbyTransportEvent.Connected -> event.endpointId
                            is NearbyTransportEvent.ConnectionRequested -> event.endpointId
                            else -> null
                        }
                    operations.withLock {
                        reportError(error)
                        if (endpoint != null) disconnectInvalid(endpoint)
                    }
                }
        }
    }

    private suspend fun receive(event: NearbyTransportEvent) {
        when (event) {
            is NearbyTransportEvent.Found -> {
                if (people.value.isDiscovering) {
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
                    people.value.isDiscovering,
                    people.value.profile,
                )
            }

            is NearbyTransportEvent.Connected -> {
                directory.connected(event.endpointId)
                directory.send(event.endpointId, PublicProfileResponse(ownProfile().asResponse()))
            }

            is NearbyTransportEvent.Disconnected -> {
                disconnected(event.endpointId)
            }

            is NearbyTransportEvent.BytesReceived -> {
                directory.decodeFrame(event.endpointId, event.bytes)?.let { receiveMessage(event.endpointId, it) }
            }

            // Native connection rejection does not mean the advertiser/discoverer stopped.
            is NearbyTransportEvent.Failure -> {
                nativeFailure(event.message)
            }
        }
    }
}
