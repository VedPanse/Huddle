package com.kotlinfoundation.koko.data.repository

import kotlinx.coroutines.Deferred
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import kotlin.coroutines.AbstractCoroutineContextElement
import kotlin.coroutines.CoroutineContext

/** One public operation's reliable effects, captured while locked and awaited only after unlock. */
internal class NearbyDeliveryBatch : AbstractCoroutineContextElement(Key) {
    private val tickets = MutableStateFlow<List<Deferred<Unit>>>(emptyList())

    fun retain(ticket: Deferred<Unit>) {
        tickets.update { it + ticket }
    }

    suspend fun delivered() {
        try {
            tickets.value.awaitAll()
        } catch (stale: StaleNearbyDelivery) {
            throw IllegalStateException("This nearby connection changed before delivery. Try again when the person reappears.", stale)
        }
    }

    fun cancel() {
        tickets.value.forEach { if (!it.isCompleted) it.cancel() }
    }

    companion object Key : CoroutineContext.Key<NearbyDeliveryBatch>
}
