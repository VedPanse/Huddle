package com.kotlinfoundation.koko.data.source.nearby

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

/** A moving pen replaces its unsent sample. Pen-up seals that sample in order at the same geometry cadence. */
internal class CanvasInkCadence<T : Any>(
    scope: CoroutineScope,
    private val nowMillis: () -> Long,
    private val sameGesture: (T, T) -> Boolean,
    private val seal: (sample: T, finish: T) -> T?,
    private val send: suspend (T) -> Unit,
) {
    private class Entry<T>(
        val value: T,
        val terminal: T?,
        val geometry: Boolean,
        val cancelled: Boolean,
        val expiresAt: Long,
    )

    private data class Queue<T>(
        val entries: List<Entry<T>> = emptyList(),
        val sendingSample: T? = null,
        val finishing: Boolean = false,
    )

    private val queue = MutableStateFlow(Queue<T>())
    private val samples = Channel<Unit>(Channel.CONFLATED)
    private val fences = Channel<Unit>(Channel.CONFLATED)
    private val sampleWorker = scope.launch { drain(samples, geometry = true) }
    private val fenceWorker = scope.launch { drain(fences, geometry = false) }

    fun update(value: T) {
        edit { state ->
            state.entries.filter { it.terminal != null } +
                Entry(value, null, geometry = true, cancelled = false, expiresAt = Long.MAX_VALUE)
        }
    }

    fun finish(
        value: T,
        cancelled: Boolean = false,
    ) {
        val deadline = nowMillis() + CanvasInkLifecycle.FINISHED_HOLD_MILLIS
        edit { state ->
            val entries = state.entries
            val index = entries.indexOfLast { sameGesture(it.value, value) }
            val previous = entries.getOrNull(index)
            when {
                previous?.cancelled == true || (!cancelled && previous?.terminal != null) -> {
                    entries
                }

                cancelled -> {
                    entries.filterNot { sameGesture(it.value, value) } + Entry(value, value, false, true, deadline)
                }

                previous == null -> {
                    val sample = state.sendingSample?.takeIf { sameGesture(it, value) }?.let { seal(it, value) }
                    entries + Entry(sample ?: value, value, sample != null, false, deadline)
                }

                else -> {
                    val sealed = seal(previous.value, value)
                    if (sealed == null) {
                        // A bare finish still fences missing geometry; a matching trailing update may arrive later.
                        entries.take(index) + Entry(value, value, false, false, deadline) + entries.drop(index)
                    } else {
                        entries.toMutableList().also { it[index] = Entry(sealed, value, true, false, deadline) }
                    }
                }
            }
        }
    }

    fun clear() {
        queue.update { it.copy(entries = emptyList(), sendingSample = null) }
        wake()
    }

    fun close() {
        clear()
        sampleWorker.cancel()
        fenceWorker.cancel()
        samples.close()
        fences.close()
    }

    private inline fun edit(transform: (Queue<T>) -> List<Entry<T>>) {
        queue.update { state ->
            val entries = transform(state)
            state.copy(entries = if (entries.size > MAX_PENDING) entries.takeLast(MAX_PENDING) else entries)
        }
        wake()
    }

    private fun wake() {
        samples.trySend(Unit)
        fences.trySend(Unit)
    }

    private class Delivery<T>(
        val state: Queue<T>,
        val entry: Entry<T>,
        val now: Long,
    )

    private fun nextDelivery(geometry: Boolean): Delivery<T>? {
        val state = queue.value
        if (state.finishing || state.entries.isEmpty()) return null
        val entry = state.entries.firstOrNull { it.cancelled } ?: state.entries.first()
        val now = nowMillis()
        val hasGeometry = entry.geometry && (entry.terminal == null || now < entry.expiresAt)
        return if (geometry == hasGeometry) Delivery(state, entry, now) else null
    }

    private fun reserve(
        delivery: Delivery<T>,
        geometry: Boolean,
    ): Boolean {
        val (state, entry) = delivery.state to delivery.entry
        val next =
            state.copy(
                entries = state.entries - entry,
                sendingSample = if (geometry && entry.terminal == null) entry.value else state.sendingSample,
                finishing = entry.terminal != null,
            )
        return queue.compareAndSet(state, next)
    }

    private suspend fun deliver(
        entry: Entry<T>,
        geometry: Boolean,
    ) {
        try {
            // A metadata-only clear may proceed while an ordinary live UPDATE is in flight.
            // Completed outlines and terminal fences remain FIFO across the two workers.
            wake()
            send(if (geometry) entry.value else requireNotNull(entry.terminal))
        } finally {
            if (entry.terminal != null) {
                queue.update { it.copy(finishing = false) }
            } else {
                queue.update { it.copy(sendingSample = null) }
            }
            wake()
        }
    }

    private suspend fun drain(
        signal: Channel<Unit>,
        geometry: Boolean,
    ) {
        var nextAt = 0L
        for (ignored in signal) {
            while (true) {
                val delivery = nextDelivery(geometry) ?: break
                val wait = nextAt - delivery.now
                if (geometry && wait > 0) {
                    withTimeoutOrNull(wait) { signal.receiveCatching() }
                } else if (reserve(delivery, geometry)) {
                    if (geometry) nextAt = delivery.now + CanvasRoomBridge.PREVIEW_INTERVAL_MILLIS
                    deliver(delivery.entry, geometry)
                }
            }
        }
    }

    private companion object {
        // A larger backlog cannot display before its five-second freshness deadline at five updates per second.
        const val MAX_PENDING = 32
    }
}
