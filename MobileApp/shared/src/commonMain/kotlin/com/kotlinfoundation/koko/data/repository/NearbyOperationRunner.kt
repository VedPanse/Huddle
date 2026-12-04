package com.kotlinfoundation.koko.data.repository

import com.kotlinfoundation.koko.data.BackgroundExecutor
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/** Serializes mutations while allowing delivery waits to release admission ownership. */
internal class NearbyOperationRunner(
    private val backgroundExecutor: BackgroundExecutor,
    private val operations: Mutex,
    private val isClosed: () -> Boolean,
    private val publishPeople: () -> Unit,
    private val reportError: (Throwable) -> Unit,
) {
    suspend fun operation(
        onFailure: (Throwable) -> Unit = reportError,
        awaitDelivery: Boolean = false,
        afterDelivery: suspend () -> Unit = {},
        block: suspend () -> Unit,
    ): Result<Unit> =
        backgroundExecutor
            .execute {
                val deliveries = NearbyDeliveryBatch()
                var completed = false
                try {
                    suspend fun mutate() {
                        operations.withLock {
                            check(!isClosed()) { "This nearby session has closed." }
                            try {
                                block()
                            } finally {
                                publishPeople()
                            }
                        }
                    }
                    if (awaitDelivery) withContext(deliveries) { mutate() } else mutate()
                    if (awaitDelivery) deliveries.delivered()
                    operations.withLock {
                        check(!isClosed()) { "This nearby session has closed." }
                        afterDelivery()
                        publishPeople()
                    }
                    completed = true
                } finally {
                    if (!completed) deliveries.cancel()
                }
                Result.success(Unit)
            }.onFailure { error -> operations.withLock { onFailure(error) } }
}
