package com.kotlinfoundation.koko.data.repository

import com.kotlinfoundation.koko.data.source.nearby.ActivityPhaseResponse
import com.kotlinfoundation.koko.data.source.nearby.CanvasRoomBridge
import com.kotlinfoundation.koko.data.source.nearby.NearbyHostedActivity
import com.kotlinfoundation.koko.data.source.nearby.asWireValue
import com.kotlinfoundation.koko.domain.model.PeerProfile
import com.kotlinfoundation.koko.domain.model.canvas.CanvasDocument
import com.kotlinfoundation.koko.domain.model.nearby.NearbyActivityPhase
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.time.Duration.Companion.milliseconds

/** Seeds and hands off one existing authority; the repository retains its lifetime and operation lock. */
internal class NearbyStudioOpening(
    private val directory: NearbyPeerDirectory,
    private val preparation: NearbyGroupStart,
    private val canvas: CanvasRoomBridge,
    private val changed: () -> Unit,
    private val publish: suspend () -> Unit,
    private val disconnect: suspend (String) -> Unit,
) {
    suspend fun open(
        host: NearbyHostedActivity,
        owner: PeerProfile,
        profileIds: Set<String>,
        initialDocument: CanvasDocument?,
    ) {
        if (host.studio.phase == NearbyActivityPhase.CANVAS) return
        require(profileIds.isNotEmpty() && profileIds == host.studio.profileIds) { "The invited group changed. Choose a huddle again." }
        preparation.prepare(host, owner, initialDocument)
        // Bound phase delivery to 20 s. After publishing CANVAS, finish consistency work
        // before propagating caller cancellation; snapshot/lease/game IO has its own bounds.
        withContext(NonCancellable) {
            host.studio.open()
            changed()
            val endpoints = host.endpoints.toList()
            val failed = withTimeoutOrNull(PHASE_HANDOFF_MILLIS.milliseconds) { notifyOpening(host) } ?: endpoints
            failed.forEach { disconnect(it) }
            publish()
            host.endpoints.toList().forEach { canvas.admitted(it) }
        }
    }

    private suspend fun notifyOpening(host: NearbyHostedActivity): List<String> {
        val failed = mutableListOf<String>()
        val message = ActivityPhaseResponse(host.id, NearbyActivityPhase.CANVAS.asWireValue())
        host.endpoints.toList().forEach { endpoint ->
            // Defer failure cleanup until all surviving guests received phase control: reconfiguring
            // midway could send a game/media update ahead of another guest's phase message.
            @Suppress("TooGenericExceptionCaught")
            try {
                directory.send(endpoint, message)
            } catch (error: Exception) {
                if (error is CancellationException) throw error
                failed += endpoint
            }
        }
        return failed
    }
}

private const val PHASE_HANDOFF_MILLIS = 20_000L
