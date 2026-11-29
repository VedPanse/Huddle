package com.kotlinfoundation.koko.data.source.nearby

import kotlinx.coroutines.CancellableContinuation
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.getAndUpdate
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import kotlin.time.Duration.Companion.milliseconds

/** Commands supported by the in-process Apple SDK bridge. No command admits a canvas participant. */
enum class NativeNearbyCommand { START, CONNECT, APPROVE, REJECT, SEND, DISCONNECT, STOP_DISCOVERY }

/**
 * Swift implements this small boundary using the pinned Nearby Connections SDK. Implementations
 * serialize commands and callbacks on the main queue, complete each command exactly once, and
 * release delegates, pending approvals and radio handles on [close]. Construction starts no radios.
 */
interface NativeNearbyDriver {
    fun setListener(listener: NativeNearbyListener?)

    fun execute(
        command: NativeNearbyCommand,
        endpointId: String?,
        bytes: ByteArray?,
        completion: (String?) -> Unit,
    )

    fun close()
}

/** Bounded byte callbacks; native streams and native resource/file payloads are deliberately absent. */
interface NativeNearbyListener {
    fun found(
        endpointId: String,
        endpointInfo: ByteArray,
    )

    fun lost(endpointId: String)

    fun connectionRequested(
        endpointId: String,
        endpointInfo: ByteArray,
    )

    fun connected(endpointId: String)

    fun disconnected(endpointId: String)

    fun bytesReceived(
        endpointId: String,
        bytes: ByteArray,
    )

    fun failure(message: String)
}

/**
 * Adapts the native callback API to the common transport without exporting coroutine machinery to
 * Swift. Commands have one ordered lane and a deadline. The event queue is bounded; an overflow
 * closes the native session and reports disconnections instead of silently losing canonical data.
 * Exported callback entry points are the stable Swift/Kotlin transport bridge.
 * One owner preserves pending-send delivery semantics.
 */
@Suppress("TooManyFunctions")
internal class NativeNearbyTransport(
    private val driver: NativeNearbyDriver,
    private val dispatcher: CoroutineDispatcher,
    private val commandTimeoutMillis: Long = 30_000L,
) : NearbyTransport {
    private val callbacks = Channel<NearbyTransportEvent>(capacity = 64)
    private val closed = MutableStateFlow(false)
    private val terminalFailure = MutableStateFlow<String?>(null)
    private val pendingCommand = MutableStateFlow<CancellableContinuation<Unit>?>(null)
    private val commands = Mutex()

    override val isSupported = true
    override val events: Flow<NearbyTransportEvent> =
        flow {
            val discovered = linkedSetOf<String>()
            val connected = linkedSetOf<String>()
            for (event in callbacks) {
                when (event) {
                    is NearbyTransportEvent.Found -> discovered.add(event.endpointId)
                    is NearbyTransportEvent.Lost -> discovered.remove(event.endpointId)
                    is NearbyTransportEvent.ConnectionRequested -> connected.add(event.endpointId)
                    is NearbyTransportEvent.Connected -> connected.add(event.endpointId)
                    is NearbyTransportEvent.Disconnected -> connected.remove(event.endpointId)
                    else -> Unit
                }
                if (discovered.size > MAX_ENDPOINTS || connected.size > MAX_ENDPOINTS) {
                    finish("Too many native nearby endpoints. Reopen Huddle to retry.")
                    break
                }
                emit(event)
            }
            terminalFailure.value?.let { message ->
                emit(NearbyTransportEvent.Failure(message))
                discovered.forEach { emit(NearbyTransportEvent.Lost(it)) }
                connected.forEach { emit(NearbyTransportEvent.Disconnected(it)) }
            }
        }

    init {
        require(commandTimeoutMillis > 0)
        driver.setListener(
            object : NativeNearbyListener {
                override fun found(
                    endpointId: String,
                    endpointInfo: ByteArray,
                ) = profile(endpointId, endpointInfo, false)

                override fun connectionRequested(
                    endpointId: String,
                    endpointInfo: ByteArray,
                ) = profile(endpointId, endpointInfo, true)

                override fun lost(endpointId: String) = endpoint(endpointId, NearbyTransportEvent.Lost(endpointId))

                override fun connected(endpointId: String) = endpoint(endpointId, NearbyTransportEvent.Connected(endpointId))

                override fun disconnected(endpointId: String) = endpoint(endpointId, NearbyTransportEvent.Disconnected(endpointId))

                override fun bytesReceived(
                    endpointId: String,
                    bytes: ByteArray,
                ) {
                    if (!validEndpoint(endpointId) || bytes.size > NearbyConfiguration.MAX_PAYLOAD_BYTES) {
                        finish("Invalid native nearby payload. Reopen Huddle to retry.")
                        return
                    }
                    emitCallback(NearbyTransportEvent.BytesReceived(endpointId, bytes.copyOf()))
                }

                override fun failure(message: String) {
                    emitCallback(NearbyTransportEvent.Failure(message.take(MAX_NATIVE_ERROR_LENGTH).ifBlank { "Nearby Bluetooth failed." }))
                }

                private fun endpoint(
                    endpointId: String,
                    event: NearbyTransportEvent,
                ) {
                    if (validEndpoint(
                            endpointId,
                        )
                    ) {
                        emitCallback(event)
                    } else {
                        finish("Invalid native nearby endpoint. Reopen Huddle to retry.")
                    }
                }

                private fun profile(
                    endpointId: String,
                    info: ByteArray,
                    requested: Boolean,
                ) {
                    if (!validEndpoint(endpointId) || info.isEmpty() || info.size > NearbyConfiguration.MAX_ENDPOINT_INFO_BYTES) {
                        finish("Invalid native nearby announcement. Reopen Huddle to retry.")
                        return
                    }
                    emitCallback(
                        if (requested) {
                            NearbyTransportEvent.ConnectionRequested(endpointId, info.copyOf())
                        } else {
                            NearbyTransportEvent.Found(endpointId, info.copyOf())
                        },
                    )
                }
            },
        )
    }

    override suspend fun start(endpointInfo: ByteArray) {
        requireProfile(endpointInfo)
        command(NativeNearbyCommand.START, bytes = endpointInfo)
    }

    override suspend fun connect(
        endpointId: String,
        endpointInfo: ByteArray,
    ) {
        requireProfile(endpointInfo)
        command(NativeNearbyCommand.CONNECT, endpointId, endpointInfo)
    }

    override suspend fun approve(endpointId: String) = command(NativeNearbyCommand.APPROVE, endpointId)

    override suspend fun reject(endpointId: String) = command(NativeNearbyCommand.REJECT, endpointId)

    override suspend fun send(
        endpointId: String,
        bytes: ByteArray,
    ) {
        require(bytes.size <= NearbyConfiguration.MAX_PAYLOAD_BYTES)
        command(NativeNearbyCommand.SEND, endpointId, bytes)
    }

    override suspend fun disconnect(endpointId: String) = command(NativeNearbyCommand.DISCONNECT, endpointId)

    override suspend fun stopDiscovery() = command(NativeNearbyCommand.STOP_DISCOVERY)

    private suspend fun command(
        type: NativeNearbyCommand,
        endpointId: String? = null,
        bytes: ByteArray? = null,
    ) {
        val snapshot = bytes?.copyOf()
        withContext(dispatcher) {
            if (endpointId != null) require(validEndpoint(endpointId)) { "Invalid nearby endpoint." }
            commands.withLock {
                check(!closed.value) { "The native nearby session is closed. Reopen Huddle to retry." }
                withTimeout(commandTimeoutMillis.milliseconds) {
                    suspendCancellableCoroutine { continuation ->
                        pendingCommand.value = continuation
                        continuation.invokeOnCancellation { finish("The native nearby operation was interrupted. Reopen Huddle to retry.") }
                        if (continuation.isActive) {
                            driver.execute(type, endpointId, snapshot) { error ->
                                if (pendingCommand.compareAndSet(continuation, null) && continuation.isActive) {
                                    if (error == null) {
                                        continuation.resume(Unit)
                                    } else {
                                        continuation.resumeWithException(IllegalStateException(error.take(MAX_NATIVE_ERROR_LENGTH)))
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    private fun emitCallback(event: NearbyTransportEvent) {
        if (!closed.value && callbacks.trySend(event).isFailure) {
            finish("The native nearby event queue filled. Connections were closed; reopen Huddle to retry.")
        }
    }

    private fun finish(message: String? = null) {
        if (!closed.compareAndSet(expect = false, update = true)) return
        terminalFailure.value = message
        pendingCommand.getAndUpdate { null }?.let { continuation ->
            if (continuation.isActive) {
                continuation.resumeWithException(
                    IllegalStateException(message ?: "The native nearby session was closed."),
                )
            }
        }
        driver.setListener(null)
        driver.close()
        callbacks.close()
    }

    override fun close() = finish()

    private fun requireProfile(info: ByteArray) {
        require(info.isNotEmpty() && info.size <= NearbyConfiguration.MAX_ENDPOINT_INFO_BYTES)
    }

    private companion object {
        const val MAX_ENDPOINTS = 128

        fun validEndpoint(endpoint: String) =
            endpoint.isNotBlank() && endpoint.encodeToByteArray().size <= MAX_NATIVE_ENDPOINT_BYTES &&
                endpoint.none { it < ' ' || it == '\u007f' }
    }
}

private const val MAX_NATIVE_ERROR_LENGTH = 512
private const val MAX_NATIVE_ENDPOINT_BYTES = 128
