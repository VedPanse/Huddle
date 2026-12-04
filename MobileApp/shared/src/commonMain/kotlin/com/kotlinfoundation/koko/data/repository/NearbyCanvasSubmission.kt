package com.kotlinfoundation.koko.data.repository

import com.kotlinfoundation.koko.data.BackgroundExecutor
import com.kotlinfoundation.koko.data.source.nearby.CanvasRoomBridge
import com.kotlinfoundation.koko.domain.model.canvas.CanvasCommand
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import kotlin.time.Duration.Companion.milliseconds

/**
 * Separates the bounded host-confirmation wait from serialized admission and canvas mutation.
 * Session replacement cancels its receipt, while caller cancellation remains structural.
 */
internal class NearbyCanvasSubmission(
    private val executor: BackgroundExecutor,
    private val operations: Mutex,
    private val canvas: CanvasRoomBridge,
    private val nowMillis: () -> Long,
    private val lastProgress: () -> Long,
    private val validateSubmission: () -> Unit,
) {
    suspend fun submit(command: CanvasCommand): Result<Long> =
        executor.execute {
            val pending =
                operations.withLock {
                    validateSubmission()
                    canvas.beginConfirmed(command)
                }
            try {
                val receipt =
                    pending.receipt.awaitNearbyProgress(
                        CANVAS_CONFIRMATION_TIMEOUT_MILLIS,
                        RECOVERY_TRANSFER_TIMEOUT_MILLIS,
                        nowMillis,
                        lastProgress,
                    )
                require(receipt.accepted) { receipt.error ?: "The host rejected this edit." }
                Result.success(receipt.revision)
            } catch (_: TimeoutCancellationException) {
                Result.failure(IllegalStateException("The host did not confirm this edit. Refresh the canvas before retrying."))
            } catch (error: CancellationException) {
                currentCoroutineContext().ensureActive()
                Result.failure(IllegalStateException("The admitted canvas changed before this edit was confirmed.", error))
            } finally {
                withContext(NonCancellable) { operations.withLock { canvas.forgetConfirmed(pending.operationId) } }
            }
        }
}

private const val CANVAS_CONFIRMATION_TIMEOUT_MILLIS = 15_000L
