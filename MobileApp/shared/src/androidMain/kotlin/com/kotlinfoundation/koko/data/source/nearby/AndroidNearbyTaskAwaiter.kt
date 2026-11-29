package com.kotlinfoundation.koko.data.source.nearby

import com.google.android.gms.common.api.ApiException
import com.google.android.gms.nearby.connection.ConnectionsStatusCodes
import com.google.android.gms.tasks.Task
import kotlinx.coroutines.CancellableContinuation
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withTimeoutOrNull
import java.util.concurrent.Executor
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import kotlin.time.Duration.Companion.milliseconds

/** Owns the SDK task/continuation boundary, including the transport's explicit cancellation set. */
internal class AndroidNearbyTaskAwaiter(
    private val waitingTasks: MutableSet<CancellableContinuation<Unit>>,
    private val closed: AtomicBoolean,
) {
    suspend fun awaitCompletion(
        taskSource: Task<Void>,
        onCancelled: () -> Unit = {},
    ) {
        val completed =
            withTimeoutOrNull(TASK_TIMEOUT_MS.milliseconds) {
                suspendCancellableCoroutine { continuation ->
                    waitingTasks.add(continuation)
                    continuation.invokeOnCancellation {
                        waitingTasks.remove(continuation)
                        try {
                            onCancelled()
                        } catch (_: SecurityException) {
                            // Permission revocation is already propagated through cancellation.
                        }
                    }
                    if (closed.get()) {
                        continuation.cancel(CancellationException("Nearby transport was closed."))
                        return@suspendCancellableCoroutine
                    }
                    taskSource.addOnCompleteListener(DIRECT_EXECUTOR) { task ->
                        waitingTasks.remove(continuation)
                        if (!continuation.isActive) return@addOnCompleteListener
                        if (task.isCanceled) {
                            if (closed.get()) {
                                continuation.cancel(CancellationException("Nearby transport was closed."))
                            } else {
                                continuation.resumeWithException(
                                    IllegalStateException("Nearby could not complete this operation. Try again with Bluetooth enabled."),
                                )
                            }
                        } else if (task.exception != null) {
                            val error = task.exception!!
                            val mapped =
                                if (error is ApiException) {
                                    IllegalStateException(
                                        connectionFailure(error.statusCode),
                                        error,
                                    )
                                } else {
                                    error
                                }
                            continuation.resumeWithException(mapped)
                        } else {
                            continuation.resume(Unit)
                        }
                    }
                }
                true
            }
        check(completed == true) { "Nearby took too long. Try again with Bluetooth enabled." }
    }

    private companion object {
        const val TASK_TIMEOUT_MS = 15_000L
        val DIRECT_EXECUTOR = Executor { it.run() }
    }
}

internal suspend fun Task<Void>.awaitCompletion(
    owner: AndroidNearbyTaskAwaiter,
    onCancelled: () -> Unit = {},
) {
    owner.awaitCompletion(this, onCancelled)
}

internal fun connectionFailure(code: Int): String =
    when (code) {
        ConnectionsStatusCodes.STATUS_RADIO_ERROR -> "Check that Bluetooth is on and nearby-device permissions are allowed."

        ConnectionsStatusCodes.STATUS_CONNECTION_REJECTED -> "The nearby connection was declined."

        ConnectionsStatusCodes.MISSING_PERMISSION_BLUETOOTH_SCAN,
        ConnectionsStatusCodes.MISSING_PERMISSION_BLUETOOTH_CONNECT,
        ConnectionsStatusCodes.MISSING_PERMISSION_BLUETOOTH_ADVERTISE,
        ConnectionsStatusCodes.MISSING_PERMISSION_NEARBY_WIFI_DEVICES,
        ConnectionsStatusCodes.MISSING_PERMISSION_ACCESS_FINE_LOCATION,
        ConnectionsStatusCodes.MISSING_PERMISSION_ACCESS_COARSE_LOCATION,
        -> "Allow nearby-device permissions in Settings, then try again."

        else -> "Nearby connection failed (${ConnectionsStatusCodes.getStatusCodeString(code)}). Try discovery again."
    }

internal fun validateAnnouncement(bytes: ByteArray) {
    require(bytes.isNotEmpty() && bytes.size <= NearbyConfiguration.MAX_ENDPOINT_INFO_BYTES) { "The nearby profile is too large." }
}
