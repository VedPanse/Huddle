package com.kotlinfoundation.koko.data.repository

import com.kotlinfoundation.koko.data.source.nearby.ActivityHostResponse
import com.kotlinfoundation.koko.data.source.nearby.ActivityInviteRequest
import com.kotlinfoundation.koko.data.source.nearby.ActivityStrokeRequest
import com.kotlinfoundation.koko.data.source.nearby.CanvasWireMessage
import com.kotlinfoundation.koko.data.source.nearby.NearbyCrashRecoveryMessage
import com.kotlinfoundation.koko.data.source.nearby.NearbyHostedActivity
import com.kotlinfoundation.koko.data.source.nearby.NearbyMessage
import com.kotlinfoundation.koko.domain.model.canvas.CanvasDocument

internal class NearbyOutboundAuthority(
    private val hosted: () -> NearbyHostedActivity?,
    private val client: () -> NearbyClientActivity?,
    private val preparingActivity: () -> NearbyHostedActivity?,
    private val recovery: () -> NearbyCrashRecovery?,
    private val document: () -> CanvasDocument,
    private val peerId: (String) -> String?,
    private val invitations: () -> NearbyInvitations,
    private val inkCurrent: (CanvasWireMessage, String) -> Boolean,
) {
    /** Queued work carries the exact admission/authority incarnation which authorized it. */
    fun capture(
        endpoint: String,
        message: NearbyMessage,
    ): NearbyOutboundGuard {
        val authority = captureAuthority(endpoint)
        val peer = peerId(endpoint)
        val document = document()
        val recoveryAtCapture = (message as? NearbyCrashRecoveryMessage)?.let { recovery()?.contexts?.get(it.groupId) }
        return NearbyOutboundGuard {
            when (message) {
                is CanvasWireMessage -> {
                    authority.canvasCurrent() &&
                        canvasOutboundCurrent(message, endpoint, authority.activityId, document, peer)
                }

                is ActivityHostResponse -> {
                    authority.hostCurrent()
                }

                is ActivityStrokeRequest -> {
                    authority.clientCurrent()
                }

                is ActivityInviteRequest -> {
                    invitationOutboundCurrent(message, endpoint)
                }

                is NearbyCrashRecoveryMessage -> {
                    recoveryAtCapture != null && !recoveryAtCapture.retired &&
                        recovery()?.contexts?.get(message.groupId) === recoveryAtCapture
                }

                else -> {
                    true
                }
            }
        }
    }

    private class OutboundAuthority(
        val activityId: String?,
        val hostCurrent: () -> Boolean,
        val clientCurrent: () -> Boolean,
        val canvasCurrent: () -> Boolean,
    )

    private fun captureAuthority(endpoint: String): OutboundAuthority {
        val capturedHost = hosted()
        val capturedClient = client()
        val hostCredential = capturedHost?.takeIf { endpoint in it.endpoints }?.snapshot(endpoint)?.resumeCredential
        val clientCredential = capturedClient?.credential

        fun hostCurrent(): Boolean =
            capturedHost != null && hosted() === capturedHost && endpoint in capturedHost.endpoints &&
                capturedHost.snapshot(endpoint).resumeCredential == hostCredential

        fun clientCurrent(): Boolean =
            capturedClient != null && client() === capturedClient && capturedClient.credential == clientCredential
        return OutboundAuthority(capturedHost?.id ?: capturedClient?.id, ::hostCurrent, ::clientCurrent) {
            if (capturedHost != null) hostCurrent() else clientCurrent() && capturedClient?.hostEndpoint == endpoint
        }
    }

    private fun canvasOutboundCurrent(
        message: CanvasWireMessage,
        endpoint: String,
        activityId: String?,
        capturedDocument: CanvasDocument,
        peer: String?,
    ): Boolean {
        val current = document()
        return message.activityId == activityId && current.id == capturedDocument.id && current.generation == capturedDocument.generation &&
            peerId(endpoint) == peer && inkCurrent(message, endpoint)
    }

    private fun invitationOutboundCurrent(
        message: ActivityInviteRequest,
        endpoint: String,
    ): Boolean =
        invitations().outbox[message.id]?.let {
            it.activityId == message.activityId && it.endpointId == endpoint
        } == true && (hosted()?.id == message.activityId || preparingActivity()?.id == message.activityId)
}
