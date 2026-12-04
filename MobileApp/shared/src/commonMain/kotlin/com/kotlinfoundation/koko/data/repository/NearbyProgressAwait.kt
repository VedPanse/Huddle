package com.kotlinfoundation.koko.data.repository

import kotlinx.coroutines.Deferred
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.time.Duration.Companion.milliseconds

/** Validated progress extends an idle deadline, never the absolute budget or the required acknowledgement. */
internal suspend fun <T> Deferred<T>.awaitNearbyProgress(
    idleMillis: Long,
    maximumMillis: Long,
    nowMillis: () -> Long,
    lastProgress: () -> Long,
): T =
    withTimeout(maximumMillis.milliseconds) {
        val started = nowMillis()
        var result: NearbyAwaitedValue<T>?
        do {
            val remaining = (idleMillis - (nowMillis() - maxOf(started, lastProgress()))).coerceAtLeast(1)
            result = withTimeoutOrNull(remaining.milliseconds) { NearbyAwaitedValue(await()) }
            if (result == null && nowMillis() - maxOf(started, lastProgress()) >= idleMillis) {
                // Preserve the same timeout/cancellation contract as a fixed acknowledgement deadline.
                result = NearbyAwaitedValue(withTimeout(1.milliseconds) { await() })
            }
        } while (result == null)
        result.value
    }

private class NearbyAwaitedValue<T>(
    val value: T,
)
