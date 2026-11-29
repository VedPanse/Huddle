package com.kotlinfoundation.koko.data.source.nearby

import kotlinx.coroutines.CancellableContinuation
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.channels.ClosedSendChannelException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.decodeFromString
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.io.ByteArrayOutputStream
import java.io.EOFException
import java.io.IOException
import java.io.InputStream
import java.nio.ByteBuffer
import java.nio.charset.CodingErrorAction
import java.nio.file.Files
import java.nio.file.Path
import java.util.Base64
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.ScheduledThreadPoolExecutor
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

/**
 * A coroutine timeout cannot interrupt a blocked Process pipe write. This independent daemon
 * watchdog kills the owned helper on a stalled write or cancellation, which releases its pipes.
 * Only one command is submitted at a time by the transport's command mutex.
 */
internal class MacNearbyCommandWriter(
    dispatcher: CoroutineDispatcher,
    private val timeoutMillis: Long,
) {
    private val workers = CoroutineScope(SupervisorJob() + dispatcher)
    private val stateLock = Any()
    private val pending = ConcurrentHashMap.newKeySet<CancellableContinuation<Unit>>()
    private var closed = false
    private val watchdog =
        ScheduledThreadPoolExecutor(1) { task ->
            Thread(task, "huddle-nearby-ipc-watchdog").apply { isDaemon = true }
        }.apply { removeOnCancelPolicy = true }

    init {
        require(timeoutMillis > 0) { "The nearby IPC deadline must be positive." }
    }

    suspend fun write(
        process: Process,
        bytes: ByteArray,
        onFailure: (String) -> Unit = {},
    ) {
        suspendCancellableCoroutine<Unit> { continuation ->
            val completed = AtomicBoolean(false)
            val deadline =
                synchronized(stateLock) {
                    if (closed) {
                        null
                    } else {
                        pending.add(continuation)
                        watchdog.schedule({
                            if (completed.compareAndSet(false, true)) {
                                val message =
                                    "Huddle's Bluetooth helper stopped responding. " +
                                        "Connections were closed; retry nearby discovery."
                                onFailure(message)
                                process.destroyForcibly()
                                pending.remove(continuation)
                                continuation.resumeWithException(IOException(message))
                            }
                        }, timeoutMillis, TimeUnit.MILLISECONDS)
                    }
                }
            if (deadline == null) {
                continuation.cancel(CancellationException("The nearby command writer has been closed."))
                return@suspendCancellableCoroutine
            }
            continuation.invokeOnCancellation {
                pending.remove(continuation)
                if (completed.compareAndSet(false, true)) {
                    deadline.cancel(false)
                    onFailure("The nearby command was cancelled. Retry nearby discovery to restore its connections.")
                    process.destroyForcibly()
                }
            }
            workers.launch {
                try {
                    if (!continuation.isActive) return@launch
                    process.outputStream.write(bytes)
                    process.outputStream.flush()
                    if (completed.compareAndSet(false, true)) continuation.resume(Unit)
                } catch (error: IOException) {
                    if (completed.compareAndSet(false, true)) continuation.resumeWithException(error)
                } finally {
                    deadline.cancel(false)
                    pending.remove(continuation)
                }
            }
        }
    }

    fun close() {
        val waiting =
            synchronized(stateLock) {
                if (closed) return
                closed = true
                pending.toList()
            }
        waiting.forEach { it.cancel(CancellationException("The nearby command writer has been closed.")) }
        workers.cancel()
        watchdog.shutdownNow()
    }
}
