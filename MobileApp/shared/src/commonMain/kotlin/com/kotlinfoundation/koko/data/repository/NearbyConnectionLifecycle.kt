package com.kotlinfoundation.koko.data.repository

import com.kotlinfoundation.koko.data.source.nearby.ActivityHostResponse
import com.kotlinfoundation.koko.data.source.nearby.CanvasRoomBridge
import com.kotlinfoundation.koko.data.source.nearby.NearbyHostedActivity
import com.kotlinfoundation.koko.data.source.nearby.NearbyMessage
import com.kotlinfoundation.koko.data.source.nearby.NearbyTransport
import com.kotlinfoundation.koko.domain.model.nearby.NearbyInvitationStatus
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/** Ends native work only after the last accepted checkpoint has been flushed. */
internal class NearbyConnectionLifecycle(
    private val closing: MutableStateFlow<Boolean>,
    private val profileDiscovery: NearbyProfileDiscovery,
    private val outbound: NearbyOutboundScheduler,
    private val history: NearbyHistoryCheckpoint,
    private val recovery: () -> NearbyCrashRecovery?,
    private val scope: CoroutineScope,
    private val handoff: NearbyHostHandoff,
    private val transport: NearbyTransport,
    private val operations: Mutex,
    private val queueHistoryCheckpoint: () -> Unit,
    private val showError: (Throwable) -> Unit,
    private val canvasBridge: CanvasRoomBridge,
    private val client: () -> NearbyClientActivity?,
    private val hosted: () -> NearbyHostedActivity?,
    private val invitations: NearbyInvitations,
    private val directory: NearbyPeerDirectory,
    private val publicDelivery: NearbyPublicDelivery,
    private val clientConnection: NearbyClientConnection,
    private val clearClient: () -> Unit,
    private val publishHostedState: suspend () -> Unit,
    private val broadcast: suspend (ActivityHostResponse) -> Unit,
    private val publishPeople: () -> Unit,
) {
    fun close() {
        if (!closing.compareAndSet(expect = false, update = true)) return
        profileDiscovery.cancelMaintenance()
        outbound.close()
        if (!history.isEnabled) {
            recovery()?.close()
            scope.cancel()
            handoff.clear()
            transport.close()
            return
        }
        // The flush owns the final cancellation: cancelling the scope first loses queued writes.
        scope.launch {
            try {
                withContext(NonCancellable) {
                    operations.withLock {
                        queueHistoryCheckpoint()
                        history.flushNow().onFailure(showError)
                        handoff.clear()
                        recovery()?.close()
                    }
                }
            } finally {
                transport.close()
                scope.cancel()
            }
        }
    }

    suspend fun disconnected(endpointId: String) {
        recovery()?.disconnected(endpointId)
        handoff.disconnected(endpointId)
        canvasBridge.disconnected(endpointId)
        if (client()?.takeIf { it.credential.isNotEmpty() }?.hostEndpoint == endpointId || endpointId in hosted()?.endpoints.orEmpty()) {
            queueHistoryCheckpoint()
            history.flushNow().onFailure(showError)
        }
        invitations.outbox.pending.filter { it.endpointId == endpointId }.forEach { invitation ->
            hosted()?.takeIf { it.id == invitation.activityId }?.studio?.mark(
                invitation.person.profile.id,
                NearbyInvitationStatus.UNAVAILABLE,
            )
        }
        directory.disconnected(endpointId)
        publicDelivery.disconnect(endpointId)
        invitations.forgetEndpoint(endpointId)
        client()?.takeIf { it.hostEndpoint == endpointId }?.let {
            clientConnection.disconnected(it, clearClient)
        }
        hosted()?.let {
            if (it.remove(endpointId, revoke = false)) {
                publishHostedState()
                broadcast(it.membership)
            }
        }
        publishPeople()
    }

    suspend fun safeSend(
        endpointId: String,
        message: NearbyMessage,
    ) {
        // Admission/send boundary must clean up or reject any transport failure; cancellation remains rethrown.
        @Suppress("TooGenericExceptionCaught")
        try {
            directory.send(endpointId, message)
        } catch (error: Exception) {
            if (error is CancellationException) throw error
            directory.disconnectPublic(endpointId)
            disconnected(endpointId)
        }
    }
}
