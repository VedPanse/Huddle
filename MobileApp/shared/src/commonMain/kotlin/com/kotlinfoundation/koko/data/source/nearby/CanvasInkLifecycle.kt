package com.kotlinfoundation.koko.data.source.nearby

import com.kotlinfoundation.koko.domain.model.canvas.CanvasInkPhase

internal fun CanvasInkEnvelope.phaseValue(): CanvasInkPhase = when (phase) {
    "update" -> CanvasInkPhase.UPDATE
    "finished" -> CanvasInkPhase.FINISHED
    "cancelled" -> CanvasInkPhase.CANCELLED
    else -> throw IllegalArgumentException("Unsupported ink lifecycle.")
}

internal fun CanvasInkPhase.wireValue(): String = name.lowercase()

/** Metadata-only high water marks. Geometry remains solely in CanvasRoomTransients' bounded map. */
internal class CanvasInkLifecycle {
    private val streams = mutableMapOf<Pair<String, String?>, Stream>()

    fun clear() = streams.clear()

    fun removeActor(actor: String) {
        streams.keys.removeAll { it.first == actor }
    }

    fun removeGame(gameId: String) {
        streams.keys.removeAll { it.second == gameId }
    }

    fun tracks(actor: String, gameId: String?): Boolean = (actor to gameId) in streams

    val nextExpiryAtMillis: Long?
        get() = streams.values.filterNot { it.cancelled || it.expired }.mapNotNull {
            it.finishedAt?.let { time -> time + FINISHED_HOLD_MILLIS } ?: it.lastUpdate?.let { time -> time + ACTIVE_IDLE_MILLIS }
        }.minOrNull()

    fun expire(now: Long) {
        streams.values.forEach { stream ->
            val deadline = stream.finishedAt?.let { it + FINISHED_HOLD_MILLIS } ?: stream.lastUpdate?.let { it + ACTIVE_IDLE_MILLIS }
            if (deadline != null && now >= deadline) stream.expired = true
        }
    }

    fun accept(actor: String, gameId: String?, ink: CanvasInkEnvelope, now: Long): Boolean {
        require(ink.gestureId.length in 1..128 && ink.gestureOrdinal > 0 && ink.sequence > 0) { "Invalid ink gesture." }
        val phase = ink.phaseValue()
        val key = actor to gameId
        var stream = streams[key]
        if (stream != null && stream.scope != ink.scope) {
            // The caller validates private admission before authorizing a new connection scope.
            stream = null
            streams.remove(key)
        }
        if (stream != null && ink.gestureOrdinal < stream.ordinal) return false
        if (stream == null || ink.gestureOrdinal > stream.ordinal) {
            require(key in streams || streams.size < MAX_STREAMS) { "Too many active ink streams." }
            stream = Stream(ink.scope, ink.gestureId, ink.gestureOrdinal)
            streams[key] = stream
        }
        if (stream.id != ink.gestureId || stream.cancelled || stream.expired) return false
        if (stream.finishedAt?.let { now - it >= FINISHED_HOLD_MILLIS } == true) {
            stream.expired = true
            return false
        }
        when (phase) {
            CanvasInkPhase.UPDATE -> {
                if (ink.sequence <= stream.sequence || stream.finalSequence?.let { ink.sequence > it } == true) return false
                stream.sequence = ink.sequence
                stream.lastUpdate = now
            }
            CanvasInkPhase.FINISHED -> {
                if (stream.finishedAt != null) return false
                if (ink.sequence < stream.sequence) return false
                stream.finalSequence = ink.sequence
                stream.finishedAt = now
            }
            CanvasInkPhase.CANCELLED -> {
                stream.cancelled = true
            }
        }
        return true
    }

    fun visible(actor: String, gameId: String?, id: String, now: Long): Boolean {
        val stream = streams[actor to gameId] ?: return true
        if (stream.id != id || stream.cancelled || stream.expired) return false
        val deadline = stream.finishedAt?.let { it + FINISHED_HOLD_MILLIS }
            ?: stream.lastUpdate?.let { it + ACTIVE_IDLE_MILLIS }
        if (deadline != null && now >= deadline) {
            stream.expired = true
            return false
        }
        return true
    }

    fun canonical(actor: String, gameId: String?, id: String) {
        streams[actor to gameId]?.takeIf { it.id == id }?.expired = true
    }

    private class Stream(val scope: CanvasInkScope, val id: String, val ordinal: Long) {
        var sequence = 0L
        var finalSequence: Long? = null
        var lastUpdate: Long? = null
        var finishedAt: Long? = null
        var cancelled = false
        var expired = false
    }

    internal companion object {
        const val ACTIVE_IDLE_MILLIS = 2_000L
        const val FINISHED_HOLD_MILLIS = 5_000L
        private const val MAX_STREAMS = 512
    }
}
