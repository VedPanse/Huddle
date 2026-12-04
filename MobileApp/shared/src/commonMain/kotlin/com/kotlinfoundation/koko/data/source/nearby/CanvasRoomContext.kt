package com.kotlinfoundation.koko.data.source.nearby

import com.kotlinfoundation.koko.domain.model.drawing.Participant

/** Immutable admission context read only while the bridge owns its session mutex. */
internal data class CanvasRoomContext(
    val activityId: String,
    val selfId: String,
    val owner: Participant,
    val members: Map<String, Participant>,
    val hostEndpoint: String?,
    val isHost: Boolean,
    val hostProfileId: String? = null,
    val generation: Long = 0,
    val ancestorDocumentIds: List<String> = emptyList(),
) {
    fun participant(actor: String): Participant = if (actor == selfId) owner else members.values.first { it.id == actor }

    fun isAllowed(endpoint: String): Boolean = if (isHost) endpoint in members else endpoint == hostEndpoint

    fun requireHost(endpoint: String) {
        require(!isHost && endpoint == hostEndpoint) { "Only the admitted host can update this canvas." }
    }

    fun peerId(endpoint: String): String? = if (isHost) members[endpoint]?.id else hostProfileId?.takeIf { endpoint == hostEndpoint }
}

/** A bounded, session-tagged logical transfer queued by the bridge after admission checks. */
internal data class CanvasRoomTransfer(
    val endpoint: String,
    val activityId: String,
    val kind: String,
    val metadata: String,
    // Session-tagged queue records retain buffer identity equality and generated copy/hash behavior across copies.
    @Suppress("ArrayInDataClass")
    val bytes: ByteArray,
    val epoch: Long = 0,
    val fileTransferId: String? = null,
)
