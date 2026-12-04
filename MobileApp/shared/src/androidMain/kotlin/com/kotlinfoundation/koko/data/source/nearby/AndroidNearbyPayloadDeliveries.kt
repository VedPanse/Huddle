package com.kotlinfoundation.koko.data.source.nearby

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.selects.select
import kotlinx.coroutines.withTimeoutOrNull
import java.io.IOException
import kotlin.time.Duration.Companion.milliseconds

/** SDK enqueue and terminal payload delivery are separate acknowledgements; both must succeed. */
internal class AndroidNearbyPayloadDeliveries(
    private val cancelPayload: (Long) -> Unit,
    private val timeoutMillis: Long = 15_000,
) {
    private val lock = Any()
    private val pending = linkedMapOf<Long, Delivery>()
    private val retired = linkedSetOf<Pair<String, Long>>()
    private var closed = false

    /** Registers before calling the SDK, including SDKs that synchronously report a terminal update. */
    suspend fun send(
        endpointId: String,
        payloadId: Long,
        deliveryId: String = payloadId.toString(),
        enqueue: suspend () -> Unit,
    ) {
        val delivery =
            synchronized(lock) {
                check(!closed) { "Nearby transport is closed." }
                check(pending.size < MAX_PENDING) { "Nearby deliveries are busy. Wait before sending again." }
                check(payloadId !in pending && endpointId to payloadId !in retired) { "This nearby payload was already sent." }
                check(pending.values.none { it.deliveryId == deliveryId }) { "This nearby delivery is already pending." }
                Delivery(endpointId, payloadId, deliveryId).also { pending[payloadId] = it }
            }
        try {
            val delivered =
                withTimeoutOrNull(timeoutMillis.milliseconds) {
                    coroutineScope {
                        val enqueued = async { enqueue() }
                        select {
                            enqueued.onAwait { delivery.complete.await() }
                            delivery.complete.onAwait { enqueued.await() }
                        }
                    }
                    true
                }
            if (delivered != true) throw IOException("A nearby message took too long to deliver. Reconnect before continuing.")
        } finally {
            val abandoned =
                synchronized(lock) {
                    if (pending[payloadId] === delivery) {
                        pending.remove(payloadId)
                        retire(delivery)
                        true
                    } else {
                        false
                    }
                }
            if (abandoned) {
                delivery.complete.cancel()
                cancelNative(payloadId)
            }
        }
    }

    /** Only the exact endpoint/payload completes a send; retired updates cannot affect a newer operation. */
    fun complete(
        endpointId: String,
        payloadId: Long,
        failure: IOException? = null,
    ): Boolean {
        val delivery =
            synchronized(lock) {
                val candidate = pending[payloadId]
                if (candidate?.endpointId != endpointId) return endpointId to payloadId in retired
                pending.remove(payloadId)
                retire(candidate)
                candidate
            }
        if (failure == null) delivery.complete.complete(Unit) else delivery.complete.completeExceptionally(failure)
        return true
    }

    fun cancel(
        endpointId: String,
        deliveryId: String,
    ): Boolean {
        val delivery =
            synchronized(lock) {
                val match = pending.values.firstOrNull { it.endpointId == endpointId && it.deliveryId == deliveryId } ?: return false
                pending.remove(match.payloadId)
                retire(match)
                match
            }
        delivery.complete.completeExceptionally(IOException("Nearby delivery was cancelled."))
        cancelNative(delivery.payloadId)
        return true
    }

    fun disconnected(endpointId: String) {
        clear(IOException("The nearby connection was lost before delivery.")) { it.endpointId == endpointId }
    }

    fun overflow() {
        clear(IOException("Nearby input exceeded its safe queue. Reconnect before continuing.")) { true }
    }

    fun close() {
        synchronized(lock) { closed = true }
        clear(CancellationException("Nearby transport was closed.")) { true }
    }

    private fun clear(
        failure: Exception,
        matches: (Delivery) -> Boolean,
    ) {
        val abandoned =
            synchronized(lock) {
                pending.values.filter(matches).onEach {
                    pending.remove(it.payloadId)
                    retire(it)
                }
            }
        abandoned.forEach {
            it.complete.completeExceptionally(failure)
            cancelNative(it.payloadId)
        }
    }

    /** Called with lock ownership, before SDK cancellation can synchronously echo its terminal callback. */
    private fun retire(delivery: Delivery) {
        while (retired.size >= MAX_RETIRED) retired.remove(retired.first())
        retired += delivery.endpointId to delivery.payloadId
    }

    private fun cancelNative(payloadId: Long) {
        try {
            cancelPayload(payloadId)
        } catch (_: SecurityException) {
            // A revoked Bluetooth permission cannot interrupt pending-send cleanup.
        }
    }

    private class Delivery(
        val endpointId: String,
        val payloadId: Long,
        val deliveryId: String,
    ) {
        val complete = CompletableDeferred<Unit>()
    }

    private companion object {
        const val MAX_PENDING = 16
        const val MAX_RETIRED = 64
    }
}
