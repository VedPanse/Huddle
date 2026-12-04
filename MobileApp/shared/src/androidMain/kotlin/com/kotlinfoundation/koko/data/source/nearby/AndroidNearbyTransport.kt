package com.kotlinfoundation.koko.data.source.nearby

import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.os.Build
import com.google.android.gms.common.ConnectionResult
import com.google.android.gms.common.GoogleApiAvailability
import com.google.android.gms.nearby.Nearby
import com.google.android.gms.nearby.connection.AdvertisingOptions
import com.google.android.gms.nearby.connection.ConnectionInfo
import com.google.android.gms.nearby.connection.ConnectionLifecycleCallback
import com.google.android.gms.nearby.connection.ConnectionOptions
import com.google.android.gms.nearby.connection.ConnectionResolution
import com.google.android.gms.nearby.connection.ConnectionType
import com.google.android.gms.nearby.connection.ConnectionsClient
import com.google.android.gms.nearby.connection.DiscoveredEndpointInfo
import com.google.android.gms.nearby.connection.DiscoveryOptions
import com.google.android.gms.nearby.connection.EndpointDiscoveryCallback
import com.google.android.gms.nearby.connection.Payload
import com.google.android.gms.nearby.connection.PayloadCallback
import com.google.android.gms.nearby.connection.PayloadTransferUpdate
import com.google.android.gms.nearby.connection.Strategy
import kotlinx.coroutines.CancellableContinuation
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.cancel
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeout
import java.io.IOException
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong

/**
 * Google Nearby's low-power native data channel. Discovery does not require a shared Wi-Fi network.
 * Profiles and activity admission belong to the repository, including both incoming and outgoing
 * connection approval. Stopping visibility deliberately leaves existing data channels alive.
 */
class AndroidNearbyTransport private constructor(
    private val session: AndroidNearbySession,
    discovery: AndroidNearbyDiscovery,
) : NearbyTransport,
    NearbyDiscoveryTransport by discovery {
    constructor(context: Context, dispatcher: CoroutineDispatcher) : this(AndroidNearbySession(context, dispatcher))

    private constructor(session: AndroidNearbySession) : this(session, AndroidNearbyDiscovery(session))

    override val maximumConcurrentSends = 1

    @Suppress("TooGenericExceptionCaught") // Remove pending endpoint state for any SDK/cancellation failure; rethrow unchanged.
    override suspend fun connect(
        endpointId: String,
        endpointInfo: ByteArray,
    ) {
        with(session) {
            ensureTransportReady(closed, overloaded)
            validateAnnouncement(endpointInfo)
            require(endpointId.isNotBlank()) { "Choose a nearby device first." }
            connectingEndpoints.add(endpointId)
            try {
                client.requestConnection(endpointInfo.copyOf(), endpointId, lifecycle, connectionOptions).awaitCompletion(taskAwaiter) {
                    client.disconnectFromEndpoint(endpointId)
                }
            } catch (error: Exception) {
                connectingEndpoints.remove(endpointId)
                throw error
            }
        }
    }

    override suspend fun approve(endpointId: String) {
        with(session) {
            ensureTransportReady(closed, overloaded)
            client.acceptConnection(endpointId, payloads).awaitCompletion(taskAwaiter) { client.disconnectFromEndpoint(endpointId) }
        }
    }

    override suspend fun reject(endpointId: String) {
        with(session) {
            ensureTransportOpen(closed)
            client.rejectConnection(endpointId).awaitCompletion(taskAwaiter)
            connectingEndpoints.remove(endpointId)
        }
    }

    override suspend fun send(
        endpointId: String,
        bytes: ByteArray,
    ) = send(endpointId, bytes, UUID.randomUUID().toString())

    @Suppress("TooGenericExceptionCaught") // Every SDK/terminal failure clears its bounded receipt; cancellation remains structural.
    override suspend fun send(endpointId: String, bytes: ByteArray, deliveryId: String) {
        with(session) {
            ensureTransportReady(closed, overloaded)
            require(bytes.size <= NearbyConfiguration.MAX_PAYLOAD_BYTES) { "Nearby message exceeds the supported size." }
            check(endpointId in connectedEndpoints) { "Reconnect to this nearby device before sending." }
            val payload = Payload.fromBytes(bytes.copyOf())
            try {
                deliveries.send(endpointId, payload.id, deliveryId) {
                    client.sendPayload(endpointId, payload).awaitCompletion(taskAwaiter)
                }
            } catch (error: Exception) {
                if (connectedEndpoints.remove(endpointId)) {
                    failEndpoint(endpointId, "A nearby message could not be delivered. Reconnect before continuing.")
                }
                throw error
            } finally {
                payload.close()
            }
        }
    }

    override suspend fun cancelSend(
        endpointId: String,
        deliveryId: String,
    ) {
        with(session) {
            if (deliveries.cancel(
                    endpointId,
                    deliveryId,
                )
            ) {
                failEndpoint(endpointId, "Nearby delivery was interrupted. Reconnect to continue.")
            }
        }
    }

    override suspend fun disconnect(endpointId: String) {
        with(session) {
            ensureTransportOpen(closed)
            connectingEndpoints.remove(endpointId)
            connectedEndpoints.remove(endpointId)
            deliveries.disconnected(endpointId)
            client.disconnectFromEndpoint(endpointId)
            publish(NearbyTransportEvent.Disconnected(endpointId))
        }
    }

    override fun close() = session.close()
}

/** Retains one foreground discovery request across Bluetooth radio and permission transitions. */
private class AndroidNearbyDiscovery(
    private val session: AndroidNearbySession,
) : NearbyDiscoveryTransport {
    override val isSupported: Boolean get() = session.isSupported
    override val canRestartDiscovery: Boolean get() = session.canRestartDiscovery
    override val awaitsDiscoveryReady = true
    override val events get() = session.events

    init {
        session.radioReceiver =
            object : BroadcastReceiver() {
                override fun onReceive(
                    context: Context,
                    intent: Intent,
                ) {
                    if (intent.action != BluetoothAdapter.ACTION_STATE_CHANGED || session.closed.get()) return
                    when (intent.getIntExtra(BluetoothAdapter.EXTRA_STATE, BluetoothAdapter.ERROR)) {
                        BluetoothAdapter.STATE_TURNING_OFF, BluetoothAdapter.STATE_OFF -> pauseRadio()
                        BluetoothAdapter.STATE_ON -> restartRequestedDiscovery()
                    }
                }
            }
    }

    /** The SDK retains callback objects; an old scanner cannot publish into a later scan lifetime. */
    private fun discoveryCallback(epoch: Long) =
        with(session) {
            object : EndpointDiscoveryCallback() {
                override fun onEndpointFound(
                    endpointId: String,
                    info: DiscoveredEndpointInfo,
                ) {
                    if (!canReceiveCallbacks || !discovering || scannerEpoch.get() != epoch) return
                    if (info.serviceId != NearbyConfiguration.SERVICE_ID) {
                        return
                    }
                    val endpointInfo = info.endpointInfo.copyOf()
                    if (endpointInfo.size <=
                        NearbyConfiguration.MAX_ENDPOINT_INFO_BYTES
                    ) {
                        publish(NearbyTransportEvent.Found(endpointId, endpointInfo))
                    }
                }

                override fun onEndpointLost(endpointId: String) {
                    if (canReceiveCallbacks && discovering && scannerEpoch.get() == epoch) publish(NearbyTransportEvent.Lost(endpointId))
                }
            }
        }

    override suspend fun startDiscovery(
        endpointInfo: ByteArray,
        generation: Long,
    ) {
        with(session) {
            ensureTransportOpen(closed)
            validateAnnouncement(endpointInfo)
            discoveryRequest = DiscoveryRequest(generation, endpointInfo.copyOf())
            registerRadioReceiver()
            restartRequestedDiscovery()
        }
    }

    private fun registerRadioReceiver() {
        with(session) {
            if (!receiverRegistered.compareAndSet(false, true)) return
            try {
                val filter = IntentFilter(BluetoothAdapter.ACTION_STATE_CHANGED)
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    applicationContext.registerReceiver(radioReceiver, filter, Context.RECEIVER_EXPORTED)
                } else {
                    applicationContext.registerReceiver(radioReceiver, filter)
                }
            } catch (_: SecurityException) {
                receiverRegistered.set(false)
                discoveryRequest?.let {
                    publishDiscovery(
                        it,
                        NearbyDiscoveryPhase.WAITING_PERMISSION,
                        "Allow nearby-device access for Huddle in Settings.",
                        false,
                    )
                }
            }
        }
    }

    private fun restartRequestedDiscovery() {
        with(session) {
            val request = discoveryRequest ?: return
            if (closed.get()) return
            startupJob?.cancel()
            val epoch = startupEpoch.incrementAndGet()
            startupJob =
                scope.launch {
                    runCatching { startRequestedDiscovery(request, epoch) }
                        .onFailure { publishStartupFailure(request, epoch, it) }
                }
        }
    }

    private suspend fun startRequestedDiscovery(
        request: DiscoveryRequest,
        epoch: Long,
    ) {
        with(session) {
            val bluetooth = applicationContext.getSystemService(BluetoothManager::class.java)?.adapter
            if (bluetooth?.isEnabled != true) {
                if (startupEpoch.get() == epoch) {
                    publishDiscovery(request, NearbyDiscoveryPhase.WAITING_RADIO, "Turn on Bluetooth to find people nearby.", false)
                }
                return
            }
            publishDiscovery(request, NearbyDiscoveryPhase.STARTING)
            withTimeout(SDK_START_TIMEOUT_MILLIS) { start(request.info) }
            if (startupEpoch.get() == epoch && discoveryRequest === request) publishDiscovery(request, NearbyDiscoveryPhase.READY)
        }
    }

    private fun publishStartupFailure(
        request: DiscoveryRequest,
        epoch: Long,
        error: Throwable,
    ) {
        if (error is CancellationException && error !is TimeoutCancellationException) throw error
        if (error !is Exception) throw error
        if (session.startupEpoch.get() != epoch) return
        val failure =
            when (error) {
                is SecurityException -> {
                    DiscoveryStartupFailure(
                        NearbyDiscoveryPhase.WAITING_PERMISSION,
                        "Allow nearby-device access for Huddle in Settings.",
                        false,
                    )
                }

                is NearbyDiscoveryBlockedException -> {
                    DiscoveryStartupFailure(
                        if (error.message?.startsWith("Turn on Bluetooth") == true) {
                            NearbyDiscoveryPhase.WAITING_RADIO
                        } else {
                            NearbyDiscoveryPhase.WAITING_PERMISSION
                        },
                        error.message,
                        false,
                    )
                }

                is TimeoutCancellationException -> {
                    DiscoveryStartupFailure(
                        NearbyDiscoveryPhase.FAILED,
                        "Bluetooth could not start searching. Huddle will retry.",
                    )
                }

                else -> {
                    DiscoveryStartupFailure(
                        NearbyDiscoveryPhase.FAILED,
                        error.message ?: "Bluetooth could not start searching.",
                    )
                }
            }
        publishDiscovery(request, failure.phase, failure.message, failure.retryable)
    }

    private fun publishDiscovery(
        request: DiscoveryRequest,
        phase: NearbyDiscoveryPhase,
        message: String? = null,
        retryable: Boolean = true,
    ) {
        with(session) {
            if (discoveryRequest ===
                request
            ) {
                publish(
                    NearbyTransportEvent.DiscoveryStateChanged(
                        request.generation,
                        phase,
                        message?.take(MAX_DISCOVERY_MESSAGE_LENGTH),
                        retryable,
                    ),
                )
            }
        }
    }

    private fun pauseRadio() {
        with(session) {
            startupEpoch.incrementAndGet()
            startupJob?.cancel()
            scannerEpoch.incrementAndGet()
            advertising = false
            discovering = false
            announcement = null
            stopNativeEndpoints()
            val endpoints = (connectedEndpoints + connectingEndpoints).toList()
            connectedEndpoints.clear()
            connectingEndpoints.clear()
            endpoints.forEach {
                deliveries.disconnected(it)
                publish(NearbyTransportEvent.Disconnected(it))
            }
            discoveryRequest?.let {
                publishDiscovery(
                    it,
                    NearbyDiscoveryPhase.WAITING_RADIO,
                    "Turn on Bluetooth to find people nearby.",
                    false,
                )
            }
        }
    }

    @Suppress("TooGenericExceptionCaught") // Roll back SDK/radio state for every failure, then rethrow unchanged.
    override suspend fun start(endpointInfo: ByteArray) =
        with(session) {
            operations.withLock {
                prepareDiscovery(endpointInfo)
                var startedAdvertising = false
                try {
                    if (!advertising || announcement?.contentEquals(endpointInfo) != true) {
                        if (advertising) client.stopAdvertising()
                        advertising = false
                        client
                            .startAdvertising(
                                endpointInfo.copyOf(),
                                NearbyConfiguration.SERVICE_ID,
                                lifecycle,
                                advertisingOptions,
                            ).awaitCompletion(taskAwaiter) { client.stopAdvertising() }
                        ensureTransportOpen(closed)
                        advertising = true
                        startedAdvertising = true
                        announcement = endpointInfo.copyOf()
                    }
                    if (!discovering) {
                        discovering = true
                        try {
                            client
                                .startDiscovery(
                                    NearbyConfiguration.SERVICE_ID,
                                    discoveryCallback(scannerEpoch.incrementAndGet()),
                                    discoveryOptions,
                                ).awaitCompletion(taskAwaiter) {
                                    client.stopDiscovery()
                                }
                            ensureTransportOpen(closed)
                        } catch (error: Exception) {
                            discovering = false
                            client.stopDiscovery()
                            throw error
                        }
                    }
                } catch (error: Exception) {
                    if (startedAdvertising || !advertising) {
                        advertising = false
                        client.stopAdvertising()
                    }
                    if (error is SecurityException) {
                        throw NearbyDiscoveryBlockedException(
                            "Allow nearby-device access for Huddle in Settings.",
                        )
                    }
                    throw error
                }
            }
        }

    @Suppress("TooGenericExceptionCaught") // Restore scanner state for native task/cancellation failure, then rethrow.
    override suspend fun refreshDiscovery() =
        with(session) {
            operations.withLock {
                ensureTransportReady(closed, overloaded)
                if (!advertising) return@withLock
                discovering = false
                client.stopDiscovery()
                try {
                    discovering = true
                    client
                        .startDiscovery(
                            NearbyConfiguration.SERVICE_ID,
                            discoveryCallback(scannerEpoch.incrementAndGet()),
                            discoveryOptions,
                        ).awaitCompletion(taskAwaiter) {
                            client.stopDiscovery()
                        }
                    ensureTransportOpen(closed)
                } catch (error: Exception) {
                    discovering = false
                    client.stopDiscovery()
                    throw error
                }
            }
        }

    override suspend fun stopDiscovery() {
        with(session) {
            val stopped = discoveryRequest
            discoveryRequest = null
            startupEpoch.incrementAndGet()
            startupJob?.cancel()
            scannerEpoch.incrementAndGet()
            operations.withLock {
                ensureTransportOpen(closed)
                discovering = false
                advertising = false
                announcement = null
                if (clientDelegate.isInitialized()) {
                    client.stopDiscovery()
                    client.stopAdvertising()
                }
            }
            stopped?.let { publish(NearbyTransportEvent.DiscoveryStateChanged(it.generation, NearbyDiscoveryPhase.STOPPED)) }
        }
    }
}

private class AndroidNearbySession(
    context: Context,
    dispatcher: CoroutineDispatcher,
) {
    val applicationContext = context.applicationContext

    val clientDelegate = lazy { Nearby.getConnectionsClient(applicationContext) }

    val client: ConnectionsClient get() = clientDelegate.value

    val scope = CoroutineScope(SupervisorJob() + dispatcher)

    val operations = Mutex()

    val closed = AtomicBoolean(false)

    val overloaded = AtomicBoolean(false)

    val canRestartDiscovery: Boolean get() = !closed.get()

    val scannerEpoch = AtomicLong()

    val startupEpoch = AtomicLong()

    val receiverRegistered = AtomicBoolean(false)

    @Volatile var discoveryRequest: DiscoveryRequest? = null

    var startupJob: Job? = null

    val callbackQueue = Channel<NearbyTransportEvent>(CALLBACK_CAPACITY)

    val connectedEndpoints = ConcurrentHashMap.newKeySet<String>()

    val connectingEndpoints = ConcurrentHashMap.newKeySet<String>()

    val waitingTasks = ConcurrentHashMap.newKeySet<CancellableContinuation<Unit>>()

    var overflowJob: Job? = null

    val taskAwaiter = AndroidNearbyTaskAwaiter(waitingTasks, closed)

    val deliveries = AndroidNearbyPayloadDeliveries({ client.cancelPayload(it) })

    @Volatile
    var advertising = false

    @Volatile
    var discovering = false

    var announcement: ByteArray? = null

    val isSupported: Boolean
        get() =
            applicationContext.packageManager.hasSystemFeature(PackageManager.FEATURE_BLUETOOTH_LE) &&
                GoogleApiAvailability.getInstance().isGooglePlayServicesAvailable(applicationContext) == ConnectionResult.SUCCESS

    val events = callbackQueue.receiveAsFlow()

    val canReceiveCallbacks: Boolean get() = !closed.get() && !overloaded.get()

    lateinit var radioReceiver: BroadcastReceiver

    val lifecycle =
        object : ConnectionLifecycleCallback() {
            override fun onConnectionInitiated(
                endpointId: String,
                info: ConnectionInfo,
            ) {
                if (!canReceiveCallbacks) return
                val endpointInfo = info.endpointInfo.copyOf()
                if (endpointInfo.size > NearbyConfiguration.MAX_ENDPOINT_INFO_BYTES) {
                    failEndpoint(endpointId, "The nearby device sent an invalid profile.")
                    return
                }
                connectingEndpoints.add(endpointId)
                publish(NearbyTransportEvent.ConnectionRequested(endpointId, endpointInfo))
            }

            override fun onConnectionResult(
                endpointId: String,
                resolution: ConnectionResolution,
            ) {
                if (!canReceiveCallbacks) return
                connectingEndpoints.remove(endpointId)
                if (resolution.status.isSuccess) {
                    connectedEndpoints.add(endpointId)
                    publish(NearbyTransportEvent.Connected(endpointId))
                } else {
                    connectedEndpoints.remove(endpointId)
                    deliveries.disconnected(endpointId)
                    publish(NearbyTransportEvent.Failure(connectionFailure(resolution.status.statusCode), endpointId))
                    publish(NearbyTransportEvent.Disconnected(endpointId))
                }
            }

            override fun onDisconnected(endpointId: String) {
                connectingEndpoints.remove(endpointId)
                connectedEndpoints.remove(endpointId)
                deliveries.disconnected(endpointId)
                if (canReceiveCallbacks) publish(NearbyTransportEvent.Disconnected(endpointId))
            }
        }

    val payloads =
        object : PayloadCallback() {
            override fun onPayloadReceived(
                endpointId: String,
                payload: Payload,
            ) {
                if (!canReceiveCallbacks) {
                    payload.close()
                    return
                }
                val bytes = if (payload.type == Payload.Type.BYTES) payload.asBytes() else null
                if (bytes == null || bytes.size > NearbyConfiguration.MAX_PAYLOAD_BYTES) {
                    payload.close()
                    failEndpoint(endpointId, "The nearby device sent an unsupported or oversized message.")
                    return
                }
                val copied = bytes.copyOf()
                payload.close()
                publish(NearbyTransportEvent.BytesReceived(endpointId, copied))
            }

            override fun onPayloadTransferUpdate(
                endpointId: String,
                update: PayloadTransferUpdate,
            ) {
                if (!canReceiveCallbacks) return
                when (update.status) {
                    PayloadTransferUpdate.Status.SUCCESS -> {
                        deliveries.complete(endpointId, update.payloadId)
                    }

                    PayloadTransferUpdate.Status.FAILURE, PayloadTransferUpdate.Status.CANCELED -> {
                        val message = "A nearby message could not be delivered. Reconnect before continuing."
                        val outgoing = deliveries.complete(endpointId, update.payloadId, IOException(message))
                        if (!outgoing && endpointId in connectedEndpoints) failEndpoint(endpointId, message)
                    }
                }
            }
        }

    fun close() {
        if (!closed.compareAndSet(false, true)) return
        discoveryRequest = null
        startupEpoch.incrementAndGet()
        scannerEpoch.incrementAndGet()
        startupJob?.cancel()
        if (receiverRegistered.compareAndSet(true, false)) applicationContext.unregisterReceiver(radioReceiver)
        discovering = false
        advertising = false
        deliveries.close()
        waitingTasks.forEach { it.cancel(CancellationException("Nearby transport was closed.")) }
        waitingTasks.clear()
        stopNativeEndpoints()
        connectedEndpoints.clear()
        connectingEndpoints.clear()
        scope.cancel()
        callbackQueue.close()
    }

    fun publish(event: NearbyTransportEvent) {
        if (!canReceiveCallbacks || callbackQueue.trySend(event).isSuccess) return
        if (!overloaded.compareAndSet(false, true)) return
        val endpoints = (connectedEndpoints + connectingEndpoints).toList()
        val failedRequest = discoveryRequest
        startupEpoch.incrementAndGet()
        scannerEpoch.incrementAndGet()
        startupJob?.cancel()
        discovering = false
        advertising = false
        deliveries.overflow()
        stopNativeEndpoints()
        connectedEndpoints.clear()
        connectingEndpoints.clear()
        // One bounded recovery job waits for the existing queue to drain. The missing message is
        // explicitly fatal to these channels; accepted drawing events are never silently skipped.
        overflowJob =
            scope.launch {
                callbackQueue.send(
                    failedRequest?.let {
                        NearbyTransportEvent.DiscoveryStateChanged(
                            it.generation,
                            NearbyDiscoveryPhase.FAILED,
                            "Nearby input exceeded its safe queue. Huddle will reconnect.",
                        )
                    }
                        ?: NearbyTransportEvent.Failure(
                            "Nearby input exceeded its safe queue. Connections were closed; reconnect to recover.",
                            discoveryStopped = true,
                        ),
                )
                endpoints.forEach { callbackQueue.send(NearbyTransportEvent.Disconnected(it)) }
            }
    }

    fun failEndpoint(
        endpointId: String,
        message: String,
    ) {
        connectingEndpoints.remove(endpointId)
        connectedEndpoints.remove(endpointId)
        deliveries.disconnected(endpointId)
        try {
            client.disconnectFromEndpoint(endpointId)
        } catch (_: SecurityException) {
            // A revoked permission must not crash a native callback.
        }
        publish(NearbyTransportEvent.Failure(message, endpointId))
        publish(NearbyTransportEvent.Disconnected(endpointId))
    }

    fun stopNativeEndpoints() {
        if (!clientDelegate.isInitialized()) return
        try {
            client.stopDiscovery()
            client.stopAdvertising()
            client.stopAllEndpoints()
        } catch (_: SecurityException) {
            // Revocation may race cleanup. Runtime permission state is refreshed when resumed.
        }
    }
}

private class DiscoveryRequest(
    val generation: Long,
    val info: ByteArray,
)

private const val SDK_START_TIMEOUT_MILLIS = 10_000L
private const val CALLBACK_CAPACITY = 256
private val advertisingOptions: AdvertisingOptions =
    AdvertisingOptions
        .Builder()
        .setStrategy(Strategy.P2P_CLUSTER)
        .setLowPower(true)
        .setConnectionType(ConnectionType.NON_DISRUPTIVE)
        .build()
private val discoveryOptions: DiscoveryOptions =
    DiscoveryOptions
        .Builder()
        .setStrategy(Strategy.P2P_CLUSTER)
        .setLowPower(true)
        .build()
private val connectionOptions: ConnectionOptions =
    ConnectionOptions
        .Builder()
        .setLowPower(true)
        .setConnectionType(ConnectionType.NON_DISRUPTIVE)
        .build()

private suspend fun AndroidNearbySession.prepareDiscovery(endpointInfo: ByteArray) {
    ensureTransportOpen(closed)
    validateAnnouncement(endpointInfo)
    check(isSupported) { "Nearby sharing requires Bluetooth LE and up-to-date Google Play services." }
    val bluetooth = applicationContext.getSystemService(BluetoothManager::class.java)?.adapter
    if (bluetooth?.isEnabled !=
        true
    ) {
        throw NearbyDiscoveryBlockedException("Turn on Bluetooth before looking for nearby people.")
    }
    overflowJob?.join()
    overloaded.set(false)
}

private fun ensureTransportOpen(closed: AtomicBoolean) = check(!closed.get()) { "Nearby transport is closed." }

private fun ensureTransportReady(
    closed: AtomicBoolean,
    overloaded: AtomicBoolean,
) {
    ensureTransportOpen(closed)
    check(!overloaded.get()) { "Restart nearby discovery after the connection overflow." }
}

private const val MAX_DISCOVERY_MESSAGE_LENGTH = 512

private class DiscoveryStartupFailure(
    val phase: NearbyDiscoveryPhase,
    val message: String?,
    val retryable: Boolean = true,
)
