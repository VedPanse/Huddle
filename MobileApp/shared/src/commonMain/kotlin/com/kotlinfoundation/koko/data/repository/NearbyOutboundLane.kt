package com.kotlinfoundation.koko.data.repository

import com.kotlinfoundation.koko.data.source.nearby.CanvasBlobResponse
import com.kotlinfoundation.koko.data.source.nearby.CanvasOperationRequest
import com.kotlinfoundation.koko.data.source.nearby.CanvasPresenceRequest
import com.kotlinfoundation.koko.data.source.nearby.CanvasPresenceResponse
import com.kotlinfoundation.koko.data.source.nearby.CanvasPreviewRequest
import com.kotlinfoundation.koko.data.source.nearby.CanvasPreviewResponse
import com.kotlinfoundation.koko.data.source.nearby.CanvasWireMessage
import com.kotlinfoundation.koko.data.source.nearby.HostHandoffDocumentPart
import com.kotlinfoundation.koko.data.source.nearby.HostHandoffMessage
import com.kotlinfoundation.koko.data.source.nearby.NearbyCrashRecoveryMessage
import com.kotlinfoundation.koko.data.source.nearby.NearbyMessage
import com.kotlinfoundation.koko.data.source.nearby.ProfilePhotoChunk
import com.kotlinfoundation.koko.data.source.nearby.ProfilePhotoRequest
import com.kotlinfoundation.koko.data.source.nearby.RecoveryPart
import com.kotlinfoundation.koko.data.source.nearby.replaceable

internal enum class NearbyOutboundLane { CONTROL, CANONICAL, TRANSIENT, BULK }

internal fun outboundLane(message: NearbyMessage): NearbyOutboundLane =
    when (message) {
        is RecoveryPart -> {
            NearbyOutboundLane.CANONICAL
        }

        is CanvasBlobResponse -> {
            if (message.kind in
                setOf("document", "lineage", "game_document", "game_projection")
            ) {
                NearbyOutboundLane.CANONICAL
            } else {
                NearbyOutboundLane.BULK
            }
        }

        is ProfilePhotoRequest, is ProfilePhotoChunk, is HostHandoffDocumentPart -> {
            NearbyOutboundLane.BULK
        }

        is CanvasPresenceRequest, is CanvasPresenceResponse -> {
            NearbyOutboundLane.TRANSIENT
        }

        is CanvasPreviewRequest -> {
            if (isReplaceableOutbound(message)) NearbyOutboundLane.TRANSIENT else NearbyOutboundLane.CANONICAL
        }

        is CanvasPreviewResponse -> {
            if (isReplaceableOutbound(message)) NearbyOutboundLane.TRANSIENT else NearbyOutboundLane.CANONICAL
        }

        is CanvasWireMessage -> {
            NearbyOutboundLane.CANONICAL
        }

        else -> {
            NearbyOutboundLane.CONTROL
        }
    }

internal fun isReplaceableOutbound(message: NearbyMessage): Boolean =
    when (message) {
        is CanvasPresenceRequest, is CanvasPresenceResponse -> true
        is CanvasPreviewRequest -> message.ink?.replaceable ?: (message.element != null)
        is CanvasPreviewResponse -> message.ink?.replaceable ?: (message.element != null)
        else -> false
    }

internal fun outboundStream(message: NearbyMessage): String =
    when (message) {
        is CanvasWireMessage -> canvasStream(message)
        is RecoveryPart -> "recovery:${message.groupId}:${message.requestId}"
        is ProfilePhotoRequest, is ProfilePhotoChunk -> "profile-photo"
        is HostHandoffMessage -> "handoff:${message.proposalId}"
        is NearbyCrashRecoveryMessage -> "recovery:${message.groupId}"
        else -> "control"
    }

private fun canvasStream(message: CanvasWireMessage): String =
    when (message) {
        is CanvasOperationRequest -> {
            message.submittedInk?.let { "submitted:${message.activityId}:${it.authorId}" } ?: "canvas:${message.activityId}"
        }

        is CanvasPreviewRequest -> {
            "ink:${message.activityId}:self"
        }

        is CanvasPreviewResponse -> {
            "ink:${message.activityId}:${message.personId}"
        }

        is CanvasPresenceRequest -> {
            "presence:${message.activityId}:self"
        }

        is CanvasPresenceResponse -> {
            "presence:${message.activityId}:${message.personId}"
        }

        is CanvasBlobResponse -> {
            "blob:${message.transferId}"
        }

        else -> {
            "canvas:${message.activityId}"
        }
    }
