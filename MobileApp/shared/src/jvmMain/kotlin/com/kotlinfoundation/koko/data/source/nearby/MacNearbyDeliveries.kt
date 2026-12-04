package com.kotlinfoundation.koko.data.source.nearby

import kotlinx.coroutines.CompletableDeferred
import java.io.IOException

/** Bounded process-local receipts let independent peers progress without blocking the event collector. */
internal class MacNearbyDeliveries {
    private val waiting = mutableMapOf<String, Delivery>()
    private var failure: IOException? = null

    @Synchronized
    fun expect(
        requestId: String,
        endpointId: String = "",
    ): CompletableDeferred<Unit> {
        failure?.let { throw it }
        check(requestId !in waiting) { "This nearby delivery is already pending." }
        if (waiting.size >= MAX_PENDING_DELIVERIES) throw IOException("Too many Bluetooth deliveries are pending.")
        return CompletableDeferred<Unit>().also { waiting[requestId] = Delivery(endpointId, it) }
    }

    @Synchronized
    fun complete(
        requestId: String,
        message: String?,
    ) {
        val pending = waiting.remove(requestId)?.completed ?: return
        if (message == null) pending.complete(Unit) else pending.completeExceptionally(MacNearbyDeliveryException(message))
    }

    @Synchronized
    fun cancel(
        requestId: String,
        endpointId: String,
    ): Boolean {
        val delivery = waiting[requestId]?.takeIf { it.endpointId == endpointId } ?: return false
        waiting.remove(requestId)
        delivery.completed.completeExceptionally(MacNearbyDeliveryException("Nearby delivery was cancelled."))
        return true
    }

    @Synchronized
    fun disconnected(endpointId: String) {
        val abandoned = waiting.filterValues { it.endpointId == endpointId }
        abandoned.forEach { (id, delivery) ->
            waiting.remove(id)
            delivery.completed.completeExceptionally(MacNearbyDeliveryException("The nearby connection was lost before delivery."))
        }
    }

    private class Delivery(
        val endpointId: String,
        val completed: CompletableDeferred<Unit>,
    )

    @Synchronized
    fun fail(message: String) {
        val error = failure ?: IOException(message).also { failure = it }
        waiting.values.forEach { it.completed.completeExceptionally(error) }
        waiting.clear()
    }
}

private const val MAX_PENDING_DELIVERIES = 64

/** A correlated peer delivery failure does not imply that the shared helper pipe has failed. */
internal class MacNearbyDeliveryException(
    message: String,
) : IOException(message)
