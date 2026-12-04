package com.kotlinfoundation.koko.data.source.nearby

import com.benasher44.uuid.uuid4
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.getAndUpdate
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import kotlin.time.Duration.Companion.milliseconds

/** Commands supported by the in-process Apple SDK bridge. No command admits a canvas participant. */
enum class NativeNearbyCommand { START, CONNECT, APPROVE, REJECT, SEND, DISCONNECT, STOP_DISCOVERY, REFRESH_DISCOVERY }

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

    fun startDiscovery(
        endpointInfo: ByteArray,
        generation: Long,
        completion: (String?) -> Unit,
    ) = execute(NativeNearbyCommand.START, null, endpointInfo, completion)

    fun send(
        endpointId: String,
        bytes: ByteArray,
        deliveryId: String,
        completion: (String?) -> Unit,
    ) = execute(NativeNearbyCommand.SEND, endpointId, bytes, completion)

    fun cancelSend(
        endpointId: String,
        deliveryId: String,
    ) = execute(NativeNearbyCommand.DISCONNECT, endpointId, null) { }

    fun close()
}

/** Bounded byte callbacks; native streams and native resource/file payloads are deliberately absent. */
interface NativeNearbyListener {
    fun discoveryState(
        generation: Long,
        phase: NearbyDiscoveryPhase,
        message: String?,
        retryable: Boolean,
    ) = Unit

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

    fun peerFailure(
        endpointId: String,
        message: String,
    )

    /** A radio/authorization transition stopped native discovery; this is distinct from a peer failure. */
    fun discoveryFailure(
        message: String,
        retryable: Boolean,
    ) = failure(message)
}

/**
 * Adapts the native callback API to the common transport without exporting coroutine machinery to
 * Swift. Lifecycle commands have one ordered lane; bounded sends await independent terminal delivery
 * receipts so a slow peer cannot block another peer's control. The event queue is bounded; an overflow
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
    override val canRestartDiscovery: Boolean get() = !closed.value
    private val terminalFailure = MutableStateFlow<String?>(null)
    private val pendingCommands = MutableStateFlow<Map<String, CompletableDeferred<Unit>>>(emptyMap())
    private val pendingSends = MutableStateFlow<Map<String, PendingSend>>(emptyMap())
    private val discoveryGeneration = MutableStateFlow<Long?>(null)
    override val awaitsDiscoveryReady = true
    override val maximumConcurrentSends = 1
    private val commands = Mutex()

    override val isSupported = true
    override val events: Flow<NearbyTransportEvent> =
        flow {
            val discovered = linkedSetOf<String>()
            val connected = linkedSetOf<String>()
            for (event in callbacks) {
                if (event !is NearbyTransportEvent.DiscoveryStateChanged || event.generation == discoveryGeneration.value) {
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
            }
            terminalFailure.value?.let { message ->
                emit(NearbyTransportEvent.Failure(message, discoveryStopped = true, discoveryRetryable = false))
                discovered.forEach { emit(NearbyTransportEvent.Lost(it)) }
                connected.forEach { emit(NearbyTransportEvent.Disconnected(it)) }
            }
        }

    init {
        require(commandTimeoutMillis > 0)
        driver.setListener(
            object : NativeNearbyListener {
                override fun discoveryState(
                    generation: Long,
                    phase: NearbyDiscoveryPhase,
                    message: String?,
                    retryable: Boolean,
                ) {
                    if (discoveryGeneration.value == generation) {
                        emitCallback(
                            NearbyTransportEvent.DiscoveryStateChanged(
                                generation,
                                phase,
                                message?.take(MAX_NATIVE_ERROR_LENGTH),
                                retryable,
                            ),
                        )
                    }
                }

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

                override fun disconnected(endpointId: String) {
                    failPeerSends(endpointId, "The nearby connection was lost before delivery.")
                    endpoint(endpointId, NearbyTransportEvent.Disconnected(endpointId))
                }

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

                override fun discoveryFailure(
                    message: String,
                    retryable: Boolean,
                ) {
                    emitCallback(
                        NearbyTransportEvent.Failure(
                            message.take(MAX_NATIVE_ERROR_LENGTH),
                            discoveryStopped = true,
                            discoveryRetryable = retryable,
                        ),
                    )
                }

                override fun peerFailure(
                    endpointId: String,
                    message: String,
                ) {
                    endpoint(endpointId, NearbyTransportEvent.Failure(message.take(MAX_NATIVE_ERROR_LENGTH), endpointId = endpointId))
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

    override suspend fun startDiscovery(
        endpointInfo: ByteArray,
        generation: Long,
    ) {
        requireProfile(endpointInfo)
        withContext(dispatcher) {
            commands.withLock {
                check(!closed.value) { "The native nearby session is closed. Reopen Huddle to retry." }
                discoveryGeneration.value = generation
                driver.startDiscovery(endpointInfo.copyOf(), generation) { error ->
                    if (error != null && discoveryGeneration.value == generation) {
                        emitCallback(
                            NearbyTransportEvent.DiscoveryStateChanged(
                                generation,
                                NearbyDiscoveryPhase.FAILED,
                                error.take(MAX_NATIVE_ERROR_LENGTH),
                            ),
                        )
                    }
                }
            }
        }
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

    override suspend fun send(
        endpointId: String,
        bytes: ByteArray,
        deliveryId: String,
    ) {
        require(bytes.size <= NearbyConfiguration.MAX_PAYLOAD_BYTES)
        require(validEndpoint(endpointId))
        require(deliveryId.isNotBlank() && deliveryId.length <= MAX_DELIVERY_ID_LENGTH)
        withContext(dispatcher) { sendCommand(endpointId, bytes.copyOf(), deliveryId) }
    }

    override suspend fun cancelSend(
        endpointId: String,
        deliveryId: String,
    ) {
        withContext(dispatcher) {
            val pending = pendingSends.value[deliveryId]
            if (pending?.endpointId != endpointId) return@withContext
            pendingSends.update { it - deliveryId }
            pending.delivered.completeExceptionally(IllegalStateException("Nearby delivery was cancelled."))
            driver.cancelSend(endpointId, deliveryId)
        }
    }

    override suspend fun disconnect(endpointId: String) = command(NativeNearbyCommand.DISCONNECT, endpointId)

    override suspend fun stopDiscovery() {
        discoveryGeneration.value = null
        command(NativeNearbyCommand.STOP_DISCOVERY)
    }

    override suspend fun refreshDiscovery() = command(NativeNearbyCommand.REFRESH_DISCOVERY)

    /** Locks only native dispatch; no SDK acknowledgement or payload receipt owns this lane. */
    private suspend fun command(
        type: NativeNearbyCommand,
        endpointId: String? = null,
        bytes: ByteArray? = null,
    ) = withContext(dispatcher) {
        if (endpointId != null) require(validEndpoint(endpointId)) { "Invalid nearby endpoint." }
        if (type == NativeNearbyCommand.SEND) {
            sendCommand(requireNotNull(endpointId), requireNotNull(bytes).copyOf(), uuid4().toString())
            return@withContext
        }
        val id = uuid4().toString()
        val completed = CompletableDeferred<Unit>()
        try {
            commands.withLock {
                check(!closed.value) { "The native nearby session is closed. Reopen Huddle to retry." }
                check(pendingCommands.value.size < MAX_PENDING_COMMANDS) { "Nearby operations are busy. Try again." }
                pendingCommands.update { it + (id to completed) }
                driver.execute(type, endpointId, bytes?.copyOf()) { error ->
                    val pending = pendingCommands.getAndUpdate { it - id }[id] ?: return@execute
                    if (error ==
                        null
                    ) {
                        pending.complete(Unit)
                    } else {
                        pending.completeExceptionally(IllegalStateException(error.take(MAX_NATIVE_ERROR_LENGTH)))
                    }
                }
            }
            withTimeout(commandTimeoutMillis.milliseconds) { completed.await() }
        } finally {
            pendingCommands.getAndUpdate { it - id }[id]?.cancel()
        }
    }

    /** Awaiting actual delivery supplies backpressure without blocking unrelated peers or callbacks. */
    private suspend fun sendCommand(
        endpointId: String,
        bytes: ByteArray,
        id: String,
    ) {
        val pending = PendingSend(endpointId, CompletableDeferred())
        var dispatched = false
        try {
            commands.withLock {
                check(!closed.value) { "The native nearby session is closed. Reopen Huddle to retry." }
                check(pendingSends.value.size < MAX_PENDING_SENDS && id !in pendingSends.value) {
                    "Nearby transfer capacity is full or the delivery identity is already pending."
                }
                pendingSends.update { it + (id to pending) }
                dispatched = true
                driver.send(endpointId, bytes, id) { error -> completeSend(id, error) }
            }
            withTimeout(commandTimeoutMillis.milliseconds) { pending.delivered.await() }
        } catch (error: CancellationException) {
            if (dispatched && pendingSends.getAndUpdate { it - id }[id] === pending) {
                // Removing correlation first makes a synchronous cancelled receipt harmless.
                driver.cancelSend(endpointId, id)
            }
            throw error
        } finally {
            pendingSends.update { it - id }
            pending.delivered.cancel()
        }
    }

    private fun completeSend(
        id: String,
        error: String?,
    ) {
        val pending = pendingSends.getAndUpdate { it - id }[id] ?: return
        if (error == null) {
            pending.delivered.complete(Unit)
        } else {
            pending.delivered.completeExceptionally(IllegalStateException(error.take(MAX_NATIVE_ERROR_LENGTH)))
        }
    }

    private fun failPeerSends(
        endpointId: String,
        message: String,
    ) {
        val failed = pendingSends.getAndUpdate { sends -> sends.filterValues { it.endpointId != endpointId } }
        failed.values.filter { it.endpointId == endpointId }.forEach {
            it.delivered.completeExceptionally(IllegalStateException(message))
        }
    }

    private class PendingSend(
        val endpointId: String,
        val delivered: CompletableDeferred<Unit>,
    )

    private fun emitCallback(event: NearbyTransportEvent) {
        if (!closed.value && callbacks.trySend(event).isFailure) {
            finish("The native nearby event queue filled. Connections were closed; reopen Huddle to retry.")
        }
    }

    private fun finish(message: String? = null) {
        if (!closed.compareAndSet(expect = false, update = true)) return
        terminalFailure.value = message
        discoveryGeneration.value = null
        pendingCommands.getAndUpdate { emptyMap() }.values.forEach {
            it.completeExceptionally(IllegalStateException(message ?: "The native nearby session was closed."))
        }
        pendingSends.getAndUpdate { emptyMap() }.values.forEach {
            it.delivered.completeExceptionally(IllegalStateException(message ?: "The native nearby session was closed."))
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
        const val MAX_DELIVERY_ID_LENGTH = 128
        const val MAX_ENDPOINTS = 128
        const val MAX_PENDING_SENDS = 16
        const val MAX_PENDING_COMMANDS = 64

        fun validEndpoint(endpoint: String) =
            endpoint.isNotBlank() && endpoint.encodeToByteArray().size <= MAX_NATIVE_ENDPOINT_BYTES &&
                endpoint.none { it < ' ' || it == '\u007f' }
    }
}

private const val MAX_NATIVE_ERROR_LENGTH = 512
private const val MAX_NATIVE_ENDPOINT_BYTES = 128
