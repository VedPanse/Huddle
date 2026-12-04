package com.kotlinfoundation.koko.data.repository

import com.kotlinfoundation.koko.domain.model.nearby.NearbyDiscoveryStatus
import io.github.aakira.napier.Napier
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlin.time.TimeSource

/** Local counters contain neither endpoint/profile IDs, credentials, text, nor document/photo bytes. */
enum class NearbyDiagnosticEvent {
    DELIVERED,
    DELIVERY_FAILED,
    PREVIEW_COALESCED,
    IDENTITY_READY,
    PROFILE_EXPIRED,
    DISCOVERY_RESTART,
    NATIVE_FOUND,
    NATIVE_CONNECTED,
    NATIVE_DISCONNECTED,
    FRAME_REJECTED,
    PACKET_REJECTED,
    DELIVERY_TIMED_OUT,
}

enum class NearbyDiagnosticMetric { QUEUE_WAIT, NATIVE_DELIVERY, NATIVE_FRAME_DELIVERY, PUBLIC_IDENTITY, CANONICAL_CONFIRMATION }

data class NearbyDiagnosticSnapshot(
    val counters: Map<NearbyDiagnosticEvent, Long> = emptyMap(),
    val peakQueuedBytes: Int = 0,
    val peakQueuedMessages: Int = 0,
    val queuedBytes: Int = 0,
    val queuedMessages: Int = 0,
    val deliveredNativeBytes: Long = 0,
    val recentDurationsMillis: Map<NearbyDiagnosticMetric, List<Long>> = emptyMap(),
)

internal class NearbyDiagnostics {
    private val mutable = MutableStateFlow(NearbyDiagnosticSnapshot())
    val state = mutable.asStateFlow()
    private val started = TimeSource.Monotonic.markNow()
    private val lastFrameLog = MutableStateFlow(0L)

    fun record(event: NearbyDiagnosticEvent) {
        mutable.update { it.copy(counters = it.counters + (event to ((it.counters[event] ?: 0) + 1))) }
        if (event != NearbyDiagnosticEvent.DELIVERED && event != NearbyDiagnosticEvent.PREVIEW_COALESCED) {
            Napier.i("event=$event count=${mutable.value.counters[event]}", tag = "HuddleNearby")
        }
    }

    fun phase(
        status: NearbyDiscoveryStatus,
        generation: Long,
    ) {
        Napier.i("phase=$status generation=$generation", tag = "HuddleNearby")
    }

    fun queue(
        bytes: Int,
        messages: Int,
    ) {
        mutable.update {
            it.copy(
                peakQueuedBytes = maxOf(it.peakQueuedBytes, bytes),
                peakQueuedMessages = maxOf(it.peakQueuedMessages, messages),
                queuedBytes = bytes,
                queuedMessages = messages,
            )
        }
    }

    /** At most one payload-size/timing summary per second; never logs peer IDs or payload content. */
    fun frame(
        bytes: Int,
        millis: Long,
    ) {
        measure(NearbyDiagnosticMetric.NATIVE_FRAME_DELIVERY, millis)
        mutable.update { it.copy(deliveredNativeBytes = it.deliveredNativeBytes + bytes) }
        val now = started.elapsedNow().inWholeMilliseconds
        val previous = lastFrameLog.value
        if (now - previous >= FRAME_LOG_INTERVAL_MILLIS && lastFrameLog.compareAndSet(previous, now)) {
            val snapshot = mutable.value
            Napier.i(
                "transport t_ms=$now total_bytes=${snapshot.deliveredNativeBytes} frame_bytes=$bytes frame_ms=$millis " +
                    "queued_messages=${snapshot.queuedMessages} queued_bytes=${snapshot.queuedBytes}",
                tag = "HuddleNearby",
            )
        }
    }

    /** A fixed-size ring per metric permits local percentiles without retaining message contents or identities. */
    fun measure(
        metric: NearbyDiagnosticMetric,
        millis: Long,
    ) {
        mutable.update {
            val recent = (it.recentDurationsMillis[metric].orEmpty().takeLast(MAX_SAMPLES - 1) + millis.coerceAtLeast(0))
            it.copy(recentDurationsMillis = it.recentDurationsMillis + (metric to recent))
        }
    }

    private companion object {
        const val MAX_SAMPLES = 128
    }
}

private const val FRAME_LOG_INTERVAL_MILLIS = 1_000
