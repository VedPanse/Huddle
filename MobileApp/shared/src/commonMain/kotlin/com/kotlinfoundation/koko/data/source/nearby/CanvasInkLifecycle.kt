package com.kotlinfoundation.koko.data.source.nearby

import com.kotlinfoundation.koko.domain.model.canvas.CanvasElement
import com.kotlinfoundation.koko.domain.model.canvas.CanvasInkPhase

internal fun CanvasInkEnvelope.phaseValue(): CanvasInkPhase = when (phase) {
    "update" -> CanvasInkPhase.UPDATE
    "finished" -> CanvasInkPhase.FINISHED
    "cancelled" -> CanvasInkPhase.CANCELLED
    else -> throw IllegalArgumentException("Unsupported ink lifecycle.")
}

internal fun CanvasInkPhase.wireValue(): String = name.lowercase()

/** Per-admission ordinal fences survive geometry eviction, canonical publication, cancellation and undo. */
internal class CanvasInkLifecycle {
    private data class Channel(val actor: String, val gameId: String?)
    private data class Gesture(val channel: Channel, val ordinal: Long)
    private class Stream(var scope: CanvasInkScope) {
        var ordinal = 0L
        val retiredScopes = ArrayDeque<CanvasInkScope>()
    }

    private class Stroke(val id: String, var deadline: Long) {
        var sequence = 0L
        var finalSequence: Long? = null
        var element: CanvasElement? = null
    }

    private val streams = mutableMapOf<Channel, Stream>()
    // Insertion order is display order even if a held stroke receives its trailing geometry later.
    private val strokes = linkedMapOf<Gesture, Stroke>()

    val nextExpiryAtMillis: Long? get() = strokes.values.minOfOrNull { it.deadline }

    fun clear() {
        streams.clear()
        strokes.clear()
    }

    fun removeActor(actor: String) {
        streams.keys.removeAll { it.actor == actor }
        strokes.keys.removeAll { it.channel.actor == actor }
    }

    fun removeGame(gameId: String) {
        streams.keys.removeAll { it.gameId == gameId }
        strokes.keys.removeAll { it.channel.gameId == gameId }
    }

    fun expire(now: Long) {
        strokes.entries.removeAll { it.value.deadline <= now }
    }

    fun accept(
        actor: String,
        gameId: String?,
        ink: CanvasInkEnvelope,
        now: Long,
        element: CanvasElement? = null,
    ): Boolean {
        require(ink.gestureId.length in 1..128 && ink.gestureOrdinal > 0 && ink.sequence > 0) { "Invalid ink gesture." }
        val phase = ink.phaseValue()
        val channel = Channel(actor, gameId)
        val stream = streamFor(channel, ink.scope) ?: return false
        val key = Gesture(channel, ink.gestureOrdinal)
        val isNew = ink.gestureOrdinal > stream.ordinal
        val stroke = if (isNew) {
            if (strokeFor(actor, gameId, ink.gestureId) != null) return false
            val previous = Gesture(channel, stream.ordinal)
            if (strokes[previous]?.finalSequence == null) strokes.remove(previous)
            stream.ordinal = ink.gestureOrdinal
            Stroke(ink.gestureId, now + ACTIVE_IDLE_MILLIS).also { strokes[key] = it }
        } else {
            // A missing old ordinal was superseded, cancelled, accepted, expired or evicted.
            strokes[key] ?: return false
        }
        if (stroke.id != ink.gestureId) return false
        if (now >= stroke.deadline) {
            strokes.remove(key)
            return false
        }
        when (phase) {
            CanvasInkPhase.UPDATE -> {
                if (ink.sequence <= stroke.sequence || stroke.finalSequence?.let { ink.sequence > it } == true) return false
                stroke.sequence = ink.sequence
                stroke.element = element
                if (stroke.finalSequence == null) stroke.deadline = now + ACTIVE_IDLE_MILLIS
            }
            CanvasInkPhase.FINISHED -> {
                if (stroke.finalSequence != null || ink.sequence < stroke.sequence) return false
                stroke.finalSequence = ink.sequence
                stroke.deadline = now + FINISHED_HOLD_MILLIS
            }
            CanvasInkPhase.CANCELLED -> strokes.remove(key)
        }
        if (isNew && phase != CanvasInkPhase.CANCELLED) enforceBudget(actor)
        return true
    }

    private fun streamFor(channel: Channel, scope: CanvasInkScope): Stream? {
        val stream = streams.getOrPut(channel) {
            require(streams.size < MAX_STREAMS) { "Too many active ink streams." }
            Stream(scope)
        }
        if (stream.scope != scope) {
            if (scope in stream.retiredScopes) return null
            // A recipient trusts the admitted host to relay the sender's current private binding.
            // An old relay already in flight must not switch a refreshed binding back again.
            if (stream.retiredScopes.size == MAX_RETIRED_SCOPES) stream.retiredScopes.removeFirst()
            stream.retiredScopes.addLast(stream.scope)
            stream.scope = scope
            stream.ordinal = 0L
            strokes.keys.removeAll { it.channel == channel }
        }
        return stream
    }

    private fun enforceBudget(actor: String) {
        if (strokes.size <= MAX_OUTLINES_PER_ACTOR) return
        val owned = strokes.entries.filter { it.key.channel.actor == actor }
        if (owned.size > MAX_OUTLINES_PER_ACTOR) {
            strokes.remove((owned.firstOrNull { it.value.finalSequence != null } ?: owned.first()).key)
        }
        if (strokes.size > MAX_OUTLINES) {
            strokes.remove((strokes.entries.firstOrNull { it.value.finalSequence != null } ?: strokes.entries.first()).key)
        }
    }

    fun visible(actor: String, gameId: String?, id: String, now: Long): Boolean =
        strokeFor(actor, gameId, id)?.let { now < it.deadline } == true

    fun element(actor: String, gameId: String?, id: String): CanvasElement? = strokeFor(actor, gameId, id)?.element

    private fun strokeFor(actor: String, gameId: String?, id: String): Stroke? {
        val channel = Channel(actor, gameId)
        return strokes.entries.firstOrNull { it.key.channel == channel && it.value.id == id }?.value
    }

    fun elements(gameId: String?): List<CanvasElement> =
        strokes.mapNotNull { (key, stroke) -> stroke.element.takeIf { key.channel.gameId == gameId } }

    fun gameElements(): Map<String, List<CanvasElement>> =
        strokes.keys.mapNotNull { it.channel.gameId }.distinct().associateWith(::elements).filterValues { it.isNotEmpty() }

    fun canonical(actor: String, gameId: String?, id: String) {
        val channel = Channel(actor, gameId)
        strokes.entries.removeAll { it.key.channel == channel && it.value.id == id }
    }

    fun reconcile(shouldRemove: (gameId: String?, scope: CanvasInkScope, id: String) -> Boolean) {
        strokes.entries.removeAll { (key, stroke) -> shouldRemove(key.channel.gameId, streams.getValue(key.channel).scope, stroke.id) }
    }

    internal companion object {
        const val ACTIVE_IDLE_MILLIS = 2_000L
        const val FINISHED_HOLD_MILLIS = 5_000L
        const val MAX_OUTLINES_PER_ACTOR = 24
        const val MAX_OUTLINES = 128
        private const val MAX_STREAMS = 512
        private const val MAX_RETIRED_SCOPES = 4
    }
}
