package com.kotlinfoundation.koko.data.repository

import com.kotlinfoundation.koko.data.source.nearby.NearbyFramer
import com.kotlinfoundation.koko.data.source.nearby.NearbyMessage
import com.kotlinfoundation.koko.data.source.nearby.NearbyProtocol
import com.kotlinfoundation.koko.data.source.nearby.NearbyTransport
import com.kotlinfoundation.koko.data.source.nearby.NearbyTransportEvent
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.launch

internal class SerialDeliveryFixture(
    scope: CoroutineScope,
    nowMillis: () -> Long,
    frameCostMillis: (Int) -> Long = { it + SerialSdkTransport.FRAME_OVERHEAD_MILLIS },
    capture: (String, NearbyMessage) -> NearbyOutboundGuard = { _, _ -> NearbyOutboundGuard { true } },
) {
    val native = SerialSdkTransport(scope, nowMillis, frameCostMillis)
    val diagnostics = NearbyDiagnostics()
    val failures = mutableListOf<Throwable>()
    val scheduler =
        NearbyOutboundScheduler(
            scope,
            native,
            capture,
            failure = { _, problem -> failures += problem },
            diagnostics = diagnostics,
            nowMillis = nowMillis,
        )

    fun connect(vararg endpoints: String) {
        endpoints.forEach { scheduler.connected(it, 1, NearbyFramer.PREFERRED_CHUNK_BYTES) }
    }

    suspend fun enqueue(
        endpoint: String,
        message: NearbyMessage,
    ) = scheduler.enqueue(endpoint, 1, message)

    fun close() {
        scheduler.close()
        native.close()
    }
}

/** One FCFS byte executor models the pinned SDK, including sends waiting invisibly behind another peer. */
internal class SerialSdkTransport(
    scope: CoroutineScope,
    private val nowMillis: () -> Long,
    frameCostMillis: (Int) -> Long,
) : NearbyTransport {
    override val isSupported = true
    override val maximumConcurrentSends = 1
    override val events = emptyFlow<NearbyTransportEvent>()
    val calls = mutableListOf<SerialNativeCall>()
    val messages = mutableListOf<SerialDeliveredMessage>()
    var onMessage: (String, NearbyMessage) -> Unit = { _, _ -> }
    var maximumOutstanding = 0
        private set
    var maximumPhysicallyActive = 0
        private set
    private var outstanding = 0
    private var physicallyActive = 0
    private val queue = Channel<SerialNativeCall>(Channel.UNLIMITED)
    private val framer = NearbyFramer(nowMillis)

    init {
        scope.launch {
            for (call in queue) {
                if (!call.receipt.isActive) continue
                physicallyActive++
                maximumPhysicallyActive = maxOf(maximumPhysicallyActive, physicallyActive)
                try {
                    // Byte-proportional virtual cost exposes large-payload head-of-line blocking.
                    delay(frameCostMillis(call.bytes.size))
                    if (call.receipt.isActive) {
                        framer.accept(call.endpoint, call.bytes)?.let { encoded ->
                            val message = NearbyProtocol.decode(encoded)
                            messages += SerialDeliveredMessage(call.endpoint, message, nowMillis())
                            onMessage(call.endpoint, message)
                        }
                        call.completedAt = nowMillis()
                        call.receipt.complete(Unit)
                    }
                } catch (error: CancellationException) {
                    throw error
                } catch (error: Exception) {
                    call.receipt.completeExceptionally(error)
                } finally {
                    physicallyActive--
                }
            }
        }
    }

    override suspend fun send(
        endpointId: String,
        bytes: ByteArray,
        deliveryId: String,
    ) {
        val call = SerialNativeCall(endpointId, bytes.copyOf(), deliveryId)
        calls += call
        outstanding++
        maximumOutstanding = maxOf(maximumOutstanding, outstanding)
        try {
            queue.send(call)
            call.receipt.await()
        } finally {
            outstanding--
        }
    }

    override suspend fun send(
        endpointId: String,
        bytes: ByteArray,
    ): Unit = error("Every native send needs a delivery identity.")

    override suspend fun cancelSend(
        endpointId: String,
        deliveryId: String,
    ) {
        calls.firstOrNull { it.endpoint == endpointId && it.deliveryId == deliveryId }?.receipt?.cancel()
    }

    override suspend fun start(endpointInfo: ByteArray) = Unit

    override suspend fun connect(
        endpointId: String,
        endpointInfo: ByteArray,
    ) = Unit

    override suspend fun approve(endpointId: String) = Unit

    override suspend fun reject(endpointId: String) = Unit

    override suspend fun disconnect(endpointId: String) = Unit

    override suspend fun stopDiscovery() = Unit

    override fun close() {
        queue.close()
        calls.forEach { it.receipt.cancel() }
    }

    companion object {
        const val FRAME_OVERHEAD_MILLIS = 5L
    }
}

internal class SerialNativeCall(
    val endpoint: String,
    val bytes: ByteArray,
    val deliveryId: String,
) {
    val receipt = CompletableDeferred<Unit>()
    var completedAt: Long? = null
}

internal data class SerialDeliveredMessage(
    val endpoint: String,
    val message: NearbyMessage,
    val completedAt: Long,
)
