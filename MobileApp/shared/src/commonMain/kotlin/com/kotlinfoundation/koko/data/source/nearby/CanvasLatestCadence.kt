package com.kotlinfoundation.koko.data.source.nearby

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.getAndUpdate
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.time.TimeSource

/**
 * One replaceable value and one delivery wait. A trailing timer publishes the last input even if
 * no further event arrives; dropping pending work never cancels a native payload already in flight.
 */
internal class CanvasLatestCadence<T>(
    scope: CoroutineScope,
    private val intervalMillis: Long,
    private val send: suspend (T) -> Unit,
    private val nowMillis: () -> Long = monotonicCanvasMillis(),
) {
    private val pending = MutableStateFlow<Pending<T>?>(null)
    private val wake = Channel<Unit>(Channel.CONFLATED)
    private val job: Job
    private var nextAt = 0L

    init {
        require(intervalMillis > 0)
        job =
            scope.launch {
                for (ignored in wake) {
                    while (pending.value != null) {
                        val wait = nextAt - nowMillis()
                        if (wait > 0) {
                            withTimeoutOrNull(wait) { wake.receiveCatching() }
                        } else {
                            val value = pending.getAndUpdate { null }
                            if (value != null) {
                                nextAt = nowMillis() + intervalMillis
                                send(value.value)
                            }
                        }
                    }
                }
            }
    }

    fun offer(value: T) {
        pending.value = Pending(value)
        wake.trySend(Unit)
    }

    fun clear() {
        pending.value = null
    }

    fun close() {
        clear()
        wake.close()
        job.cancel()
    }

    private class Pending<T>(
        val value: T,
    )
}

internal fun monotonicCanvasMillis(): () -> Long {
    val start = TimeSource.Monotonic.markNow()
    return { start.elapsedNow().inWholeMilliseconds }
}
