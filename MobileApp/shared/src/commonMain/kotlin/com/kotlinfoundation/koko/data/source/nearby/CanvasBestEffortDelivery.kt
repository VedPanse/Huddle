package com.kotlinfoundation.koko.data.source.nearby

import kotlinx.coroutines.CancellationException

/**
 * Display hints and receipts cannot revoke a separately accepted/queued intention when their radio
 * delivery fails. Snapshots repair missing receipts; cancellation still stops the owning operation.
 */
@Suppress("TooGenericExceptionCaught")
internal suspend fun canvasBestEffortDelivery(deliver: suspend () -> Unit) {
    try {
        deliver()
    } catch (error: Exception) {
        if (error is CancellationException) throw error
    }
}
