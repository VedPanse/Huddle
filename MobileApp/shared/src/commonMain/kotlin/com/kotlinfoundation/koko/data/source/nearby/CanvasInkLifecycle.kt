package com.kotlinfoundation.koko.data.source.nearby

import com.kotlinfoundation.koko.domain.model.canvas.CanvasElement
import com.kotlinfoundation.koko.domain.model.canvas.CanvasInkPhase

internal fun CanvasInkEnvelope.phaseValue(): CanvasInkPhase =
    when (phase) {
        "update" -> CanvasInkPhase.UPDATE
        "finished" -> CanvasInkPhase.FINISHED
        "cancelled" -> CanvasInkPhase.CANCELLED
        else -> throw IllegalArgumentException("Unsupported ink lifecycle.")
    }

internal fun CanvasInkPhase.wireValue(): String = name.lowercase()

/** Per-admission ordinal fences survive geometry eviction, canonical publication, cancellation and undo. */
internal class CanvasInkLifecycle {
    private data class Channel(
        val actor: String,
        val gameId: String?,
    )

    private data class Gesture(
        val channel: Channel,
        val ordinal: Long,
    )

    private class Stream(
        var scope: CanvasInkScope,
    ) {
        var ordinal = 0L
        val retiredScopes = ArrayDeque<CanvasInkScope>()
    }

    private class Stroke(
        val id: String,
        var deadline: Long,
    ) {
        var sequence = 0L
        var finalSequence: Long? = null
        var element: CanvasElement? = null

        fun accept(
            ink: CanvasInkEnvelope,
            phase: CanvasInkPhase,
            now: Long,
            geometry: CanvasElement?,
        ): Boolean =
            when (phase) {
                CanvasInkPhase.UPDATE -> {
                    val validSequence = ink.sequence > sequence && finalSequence?.let { ink.sequence <= it } != false
                    if (validSequence) {
                        sequence = ink.sequence
                        element = geometry
                        if (finalSequence == null) deadline = now + ACTIVE_IDLE_MILLIS
                    }
                    validSequence
                }

                CanvasInkPhase.FINISHED -> {
                    val firstFinish = finalSequence == null && ink.sequence >= sequence
                    if (firstFinish) {
                        finalSequence = ink.sequence
                        deadline = now + FINISHED_HOLD_MILLIS
                    }
                    firstFinish
                }

                CanvasInkPhase.CANCELLED -> {
                    error("Cancelled ink must retire its stroke.")
                }
            }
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
        require(ink.gestureId.length in 1..MAX_GESTURE_ID_LENGTH && ink.gestureOrdinal > 0 && ink.sequence > 0) { "Invalid ink gesture." }
        val phase = ink.phaseValue()
        val channel = Channel(actor, gameId)
        val stream = streamFor(channel, ink.scope) ?: return false
        val key = Gesture(channel, ink.gestureOrdinal)
        val isNew = ink.gestureOrdinal > stream.ordinal
        val stroke = resolveStroke(actor, gameId, ink, now, stream, key)
        val accepted =
            when {
                stroke == null -> {
                    false
                }

                stroke.id != ink.gestureId -> {
                    false
                }

                now >= stroke.deadline -> {
                    strokes.remove(key)
                    false
                }

                phase == CanvasInkPhase.CANCELLED -> {
                    strokes.remove(key)
                    true
                }

                else -> {
                    stroke.accept(ink, phase, now, element)
                }
            }
        if (accepted && isNew && phase != CanvasInkPhase.CANCELLED) budget.enforce(actor)
        return accepted
    }

    private fun resolveStroke(
        actor: String,
        gameId: String?,
        ink: CanvasInkEnvelope,
        now: Long,
        stream: Stream,
        key: Gesture,
    ): Stroke? =
        if (ink.gestureOrdinal > stream.ordinal) {
            if (strokeFor(actor, gameId, ink.gestureId) == null) {
                val previous = Gesture(key.channel, stream.ordinal)
                if (strokes[previous]?.finalSequence == null) strokes.remove(previous)
                stream.ordinal = ink.gestureOrdinal
                Stroke(ink.gestureId, now + ACTIVE_IDLE_MILLIS).also { strokes[key] = it }
            } else {
                null
            }
        } else {
            // A missing old ordinal was superseded, cancelled, accepted, expired or evicted.
            strokes[key]
        }

    private fun streamFor(
        channel: Channel,
        scope: CanvasInkScope,
    ): Stream? {
        val stream =
            streams.getOrPut(channel) {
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

    private val budget = StrokeBudget()

    /** Eviction policy shares the ledger without exposing it to callers. */
    private inner class StrokeBudget {
        fun enforce(actor: String) {
            if (strokes.size <= MAX_OUTLINES_PER_ACTOR) return
            val owned = strokes.entries.filter { it.key.channel.actor == actor }
            if (owned.size > MAX_OUTLINES_PER_ACTOR) {
                strokes.remove((owned.firstOrNull { it.value.finalSequence != null } ?: owned.first()).key)
            }
            if (strokes.size > MAX_OUTLINES) {
                strokes.remove((strokes.entries.firstOrNull { it.value.finalSequence != null } ?: strokes.entries.first()).key)
            }
        }
    }

    fun visible(
        actor: String,
        gameId: String?,
        id: String,
        now: Long,
    ): Boolean = strokeFor(actor, gameId, id)?.let { now < it.deadline } == true

    private fun strokeFor(
        actor: String,
        gameId: String?,
        id: String,
    ): Stroke? {
        val channel = Channel(actor, gameId)
        return strokes.entries.firstOrNull { it.key.channel == channel && it.value.id == id }?.value
    }

    fun canonical(
        actor: String,
        gameId: String?,
        id: String,
    ) {
        val channel = Channel(actor, gameId)
        strokes.entries.removeAll { it.key.channel == channel && it.value.id == id }
    }

    fun reconcile(shouldRemove: (gameId: String?, scope: CanvasInkScope, id: String) -> Boolean) {
        strokes.entries.removeAll { (key, stroke) -> shouldRemove(key.channel.gameId, streams.getValue(key.channel).scope, stroke.id) }
    }

    /** Read-only display projection over this lifecycle's insertion-ordered stroke ledger. */
    inner class PreviewProjection internal constructor() {
        fun element(
            actor: String,
            gameId: String?,
            id: String,
        ): CanvasElement? = strokeFor(actor, gameId, id)?.element

        fun elements(gameId: String?): List<CanvasElement> =
            strokes.mapNotNull { (key, stroke) -> stroke.element.takeIf { key.channel.gameId == gameId } }

        fun gameElements(): Map<String, List<CanvasElement>> =
            strokes.keys
                .mapNotNull { it.channel.gameId }
                .distinct()
                .associateWith(::elements)
                .filterValues { it.isNotEmpty() }
    }

    val previews = PreviewProjection()

    internal companion object {
        const val ACTIVE_IDLE_MILLIS = 2_000L
        const val FINISHED_HOLD_MILLIS = 5_000L
        const val MAX_OUTLINES_PER_ACTOR = 24
        const val MAX_OUTLINES = 128
        private const val MAX_GESTURE_ID_LENGTH = 128
        private const val MAX_STREAMS = 512
        private const val MAX_RETIRED_SCOPES = 4
    }
}
