package com.kotlinfoundation.koko.data.source.nearby

import com.kotlinfoundation.koko.domain.model.canvas.CanvasBounds
import com.kotlinfoundation.koko.domain.model.canvas.CanvasPoint
import kotlinx.coroutines.flow.MutableStateFlow

/** Cursor/camera cadence is independent of transient ink delivery and canonical geometry. */
internal class CanvasPresenceTracker(
    private val state: MutableStateFlow<CanvasLiveState>,
    private val context: () -> CanvasRoomContext,
    private val nowMillis: () -> Long,
    private val ensureTicker: () -> Unit,
) {
    private var lastLocalInk: Long? = null
    private var lastPresence: Long? = null
    private var lastSentPresence: CanvasPresenceRequest? = null

    fun clear() {
        lastLocalInk = null
        lastPresence = null
        lastSentPresence = null
    }

    fun expire(now: Long) {
        val current = state.value.presence
        val visible = current.filter { now - it.seenAtMillis < PRESENCE_EXPIRY_MILLIS }
        if (visible.size != current.size) state.value = state.value.copy(presence = visible)
    }

    /** The bridge invokes this under its admission lock, retaining viewport and send ordering. */
    suspend fun send(
        cursor: CanvasPoint?,
        viewport: CanvasBounds,
        updateViewport: suspend (CanvasBounds) -> Unit,
        send: suspend (String, CanvasWireMessage) -> Unit,
        broadcast: suspend (CanvasWireMessage) -> Unit,
    ) {
        val room = context()
        if (room.activityId.isEmpty()) return
        updateViewport(viewport)
        val packet = CanvasPresenceRequest(room.activityId, cursor?.x, cursor?.y, viewport.x, viewport.y, viewport.width, viewport.height)
        if (canSendPresence(packet)) {
            if (room.isHost) {
                broadcast(CanvasPresenceResponse(room.activityId, room.selfId, packet))
            } else {
                room.hostEndpoint?.let { send(it, packet) }
            }
        }
    }

    fun noteLocalInk() {
        lastLocalInk = nowMillis()
    }

    fun canSendPresence(packet: CanvasPresenceRequest): Boolean {
        val previous = lastSentPresence
        // The stroke already locates the pen. Retain explicit cursor clears and camera changes.
        if (previous != null && redundantCursor(packet, previous)) return false
        val elapsed = lastPresence?.let { nowMillis() - it }
        val throttled =
            elapsed != null && (
                elapsed < CanvasRoomTransients.PRESENCE_INTERVAL_MILLIS ||
                    (packet == lastSentPresence && elapsed < UNCHANGED_PRESENCE_INTERVAL_MILLIS)
            )
        if (!throttled) {
            lastPresence = nowMillis()
            lastSentPresence = packet
        }
        return !throttled
    }

    private fun redundantCursor(
        packet: CanvasPresenceRequest,
        previous: CanvasPresenceRequest,
    ): Boolean {
        val samePosition = packet.viewX == previous.viewX && packet.viewY == previous.viewY
        val sameSize = packet.viewWidth == previous.viewWidth && packet.viewHeight == previous.viewHeight
        val sameCamera = samePosition && sameSize
        return packet.x != null && sameCamera &&
            lastLocalInk?.let { nowMillis() - it < CanvasRoomTransients.PRESENCE_INTERVAL_MILLIS } == true
    }

    fun lastPresenceAt(actor: String): Long? =
        state.value.presence
            .firstOrNull { it.personId == actor }
            ?.seenAtMillis

    fun acceptPresence(
        actor: String,
        packet: CanvasPresenceRequest,
    ) {
        require(packet.activityId == context().activityId && (packet.x == null) == (packet.y == null)) { "Invalid canvas presence." }
        val cursor = if (packet.x != null && packet.y != null) CanvasPoint(packet.x, packet.y) else null
        val viewport = CanvasBounds(packet.viewX, packet.viewY, packet.viewWidth, packet.viewHeight)
        val presence = CanvasRemotePresence(actor, cursor, viewport, nowMillis())
        state.value = state.value.copy(presence = state.value.presence.filterNot { it.personId == actor } + presence)
        ensureTicker()
    }
}

private const val PRESENCE_EXPIRY_MILLIS = 15_000
private const val UNCHANGED_PRESENCE_INTERVAL_MILLIS = 5_000
