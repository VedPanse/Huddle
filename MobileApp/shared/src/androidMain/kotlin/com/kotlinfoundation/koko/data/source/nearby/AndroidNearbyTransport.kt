package com.kotlinfoundation.koko.data.source.nearby

import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.Build
import android.content.pm.PackageManager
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
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.io.IOException
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong
import java.util.UUID

/**
 * Google Nearby's low-power native data channel. Discovery does not require a shared Wi-Fi network.
 * Profiles and activity admission belong to the repository, including both incoming and outgoing
 * connection approval. Stopping visibility deliberately leaves existing data channels alive.
 */
class AndroidNearbyTransport(
    context: Context,
    dispatcher: CoroutineDispatcher,
) : NearbyTransport {
    private val applicationContext = context.applicationContext
    private val clientDelegate = lazy { Nearby.getConnectionsClient(applicationContext) }
    private val client: ConnectionsClient get() = clientDelegate.value
    private val scope = CoroutineScope(SupervisorJob() + dispatcher)
    private val operations = Mutex()
    private val closed = AtomicBoolean(false)
    private val overloaded = AtomicBoolean(false)
    override val canRestartDiscovery: Boolean get() = !closed.get()
    override val awaitsDiscoveryReady = true
    override val maximumConcurrentSends = 1
    private val scannerEpoch = AtomicLong()
    private val startupEpoch = AtomicLong()
    private val receiverRegistered = AtomicBoolean(false)
    @Volatile private var discoveryRequest: DiscoveryRequest? = null
    private var startupJob: Job? = null
    private val callbackQueue = Channel<NearbyTransportEvent>(CALLBACK_CAPACITY)
    private val connectedEndpoints = ConcurrentHashMap.newKeySet<String>()
    private val connectingEndpoints = ConcurrentHashMap.newKeySet<String>()
    private val waitingTasks = ConcurrentHashMap.newKeySet<CancellableContinuation<Unit>>()
    private var overflowJob: Job? = null
    private val taskAwaiter = AndroidNearbyTaskAwaiter(waitingTasks, closed)
    private val deliveries = AndroidNearbyPayloadDeliveries({ client.cancelPayload(it) })

    @Volatile
    private var advertising = false

    @Volatile
    private var discovering = false
    private var announcement: ByteArray? = null

    override val isSupported: Boolean
        get() =
            applicationContext.packageManager.hasSystemFeature(PackageManager.FEATURE_BLUETOOTH_LE) &&
                GoogleApiAvailability.getInstance().isGooglePlayServicesAvailable(applicationContext) == ConnectionResult.SUCCESS

    override val events = callbackQueue.receiveAsFlow()

    private val lifecycle =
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

    /** The SDK retains callback objects; an old scanner cannot publish into a later scan lifetime. */
    private fun discoveryCallback(epoch: Long) = object : EndpointDiscoveryCallback() {
        override fun onEndpointFound(endpointId: String, info: DiscoveredEndpointInfo) {
            if (!canReceiveCallbacks || !discovering || scannerEpoch.get() != epoch || info.serviceId != NearbyConfiguration.SERVICE_ID) return
            val endpointInfo = info.endpointInfo.copyOf()
            if (endpointInfo.size <= NearbyConfiguration.MAX_ENDPOINT_INFO_BYTES) publish(NearbyTransportEvent.Found(endpointId, endpointInfo))
        }

        override fun onEndpointLost(endpointId: String) {
            if (canReceiveCallbacks && discovering && scannerEpoch.get() == epoch) publish(NearbyTransportEvent.Lost(endpointId))
        }
    }

    private val radioReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            if (intent.action != BluetoothAdapter.ACTION_STATE_CHANGED || closed.get()) return
            when (intent.getIntExtra(BluetoothAdapter.EXTRA_STATE, BluetoothAdapter.ERROR)) {
                BluetoothAdapter.STATE_TURNING_OFF, BluetoothAdapter.STATE_OFF -> pauseRadio()
                BluetoothAdapter.STATE_ON -> restartRequestedDiscovery()
            }
        }
    }

    private val payloads =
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
                    PayloadTransferUpdate.Status.SUCCESS -> deliveries.complete(endpointId, update.payloadId)
                    PayloadTransferUpdate.Status.FAILURE, PayloadTransferUpdate.Status.CANCELED -> {
                        val message = "A nearby message could not be delivered. Reconnect before continuing."
                        val outgoing = deliveries.complete(endpointId, update.payloadId, IOException(message))
                        if (!outgoing && endpointId in connectedEndpoints) failEndpoint(endpointId, message)
                    }
                }
            }
        }

    override suspend fun startDiscovery(endpointInfo: ByteArray, generation: Long) {
        ensureTransportOpen(closed)
        validateAnnouncement(endpointInfo)
        discoveryRequest = DiscoveryRequest(generation, endpointInfo.copyOf())
        registerRadioReceiver()
        restartRequestedDiscovery()
    }

    private fun registerRadioReceiver() {
        if (!receiverRegistered.compareAndSet(false, true)) return
        try {
            val filter = IntentFilter(BluetoothAdapter.ACTION_STATE_CHANGED)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                applicationContext.registerReceiver(radioReceiver, filter, Context.RECEIVER_EXPORTED)
            } else {
                applicationContext.registerReceiver(radioReceiver, filter)
            }
        } catch (error: SecurityException) {
            receiverRegistered.set(false)
            discoveryRequest?.let { publishDiscovery(it, NearbyDiscoveryPhase.WAITING_PERMISSION, "Allow nearby-device access for Huddle in Settings.", false) }
        }
    }

    private fun restartRequestedDiscovery() {
        val request = discoveryRequest ?: return
        if (closed.get()) return
        startupJob?.cancel()
        val epoch = startupEpoch.incrementAndGet()
        startupJob = scope.launch {
            try {
                val bluetooth = applicationContext.getSystemService(BluetoothManager::class.java)?.adapter
                if (bluetooth?.isEnabled != true) {
                    if (startupEpoch.get() == epoch) publishDiscovery(request, NearbyDiscoveryPhase.WAITING_RADIO, "Turn on Bluetooth to find people nearby.", false)
                    return@launch
                }
                publishDiscovery(request, NearbyDiscoveryPhase.STARTING)
                withTimeout(SDK_START_TIMEOUT_MILLIS) { start(request.info) }
                if (startupEpoch.get() == epoch && discoveryRequest === request) publishDiscovery(request, NearbyDiscoveryPhase.READY)
            } catch (error: SecurityException) {
                if (startupEpoch.get() == epoch) publishDiscovery(request, NearbyDiscoveryPhase.WAITING_PERMISSION, "Allow nearby-device access for Huddle in Settings.", false)
            } catch (error: NearbyDiscoveryBlockedException) {
                if (startupEpoch.get() == epoch) publishDiscovery(request, if (error.message?.startsWith("Turn on Bluetooth") == true) NearbyDiscoveryPhase.WAITING_RADIO else NearbyDiscoveryPhase.WAITING_PERMISSION, error.message, false)
            } catch (error: TimeoutCancellationException) {
                if (startupEpoch.get() == epoch) publishDiscovery(request, NearbyDiscoveryPhase.FAILED, "Bluetooth could not start searching. Huddle will retry.")
            } catch (error: CancellationException) {
                throw error
            } catch (error: Exception) {
                if (startupEpoch.get() == epoch) publishDiscovery(request, NearbyDiscoveryPhase.FAILED, error.message ?: "Bluetooth could not start searching.")
            }
        }
    }

    private fun publishDiscovery(request: DiscoveryRequest, phase: NearbyDiscoveryPhase, message: String? = null, retryable: Boolean = true) {
        if (discoveryRequest === request) publish(NearbyTransportEvent.DiscoveryStateChanged(request.generation, phase, message?.take(512), retryable))
    }

    private fun pauseRadio() {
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
        endpoints.forEach { deliveries.disconnected(it); publish(NearbyTransportEvent.Disconnected(it)) }
        discoveryRequest?.let { publishDiscovery(it, NearbyDiscoveryPhase.WAITING_RADIO, "Turn on Bluetooth to find people nearby.", false) }
    }

    @Suppress("TooGenericExceptionCaught") // Roll back SDK/radio state for every failure, then rethrow unchanged.
    override suspend fun start(endpointInfo: ByteArray) =
        operations.withLock {
            ensureTransportOpen(closed)
            validateAnnouncement(endpointInfo)
            check(isSupported) { "Nearby sharing requires Bluetooth LE and up-to-date Google Play services." }
            val bluetooth = applicationContext.getSystemService(BluetoothManager::class.java)?.adapter
            if (bluetooth?.isEnabled != true) throw NearbyDiscoveryBlockedException("Turn on Bluetooth before looking for nearby people.")
            overflowJob?.join()
            overloaded.set(false)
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
                        client.startDiscovery(NearbyConfiguration.SERVICE_ID, discoveryCallback(scannerEpoch.incrementAndGet()), discoveryOptions).awaitCompletion(taskAwaiter) { client.stopDiscovery() }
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
                if (error is SecurityException) throw NearbyDiscoveryBlockedException("Allow nearby-device access for Huddle in Settings.")
                throw error
            }
        }

    @Suppress("TooGenericExceptionCaught") // Remove pending endpoint state for any SDK/cancellation failure; rethrow unchanged.
    override suspend fun connect(
        endpointId: String,
        endpointInfo: ByteArray,
    ) {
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

    override suspend fun approve(endpointId: String) {
        ensureTransportReady(closed, overloaded)
        client.acceptConnection(endpointId, payloads).awaitCompletion(taskAwaiter) { client.disconnectFromEndpoint(endpointId) }
    }

    override suspend fun reject(endpointId: String) {
        ensureTransportOpen(closed)
        client.rejectConnection(endpointId).awaitCompletion(taskAwaiter)
        connectingEndpoints.remove(endpointId)
    }

    override suspend fun send(endpointId: String, bytes: ByteArray) = send(endpointId, bytes, UUID.randomUUID().toString())

    @Suppress("TooGenericExceptionCaught") // Every SDK/terminal failure clears its bounded receipt; cancellation remains structural.
    override suspend fun send(endpointId: String, bytes: ByteArray, deliveryId: String) {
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

    override suspend fun cancelSend(endpointId: String, deliveryId: String) {
        if (deliveries.cancel(endpointId, deliveryId)) failEndpoint(endpointId, "Nearby delivery was interrupted. Reconnect to continue.")
    }

    override suspend fun disconnect(endpointId: String) {
        ensureTransportOpen(closed)
        connectingEndpoints.remove(endpointId)
        connectedEndpoints.remove(endpointId)
        deliveries.disconnected(endpointId)
        client.disconnectFromEndpoint(endpointId)
        publish(NearbyTransportEvent.Disconnected(endpointId))
    }

    @Suppress("TooGenericExceptionCaught") // Restore scanner state for native task/cancellation failure, then rethrow.
    override suspend fun refreshDiscovery() =
        operations.withLock {
            ensureTransportReady(closed, overloaded)
            if (!advertising) return@withLock
            discovering = false
            client.stopDiscovery()
            try {
                discovering = true
                client.startDiscovery(NearbyConfiguration.SERVICE_ID, discoveryCallback(scannerEpoch.incrementAndGet()), discoveryOptions).awaitCompletion(taskAwaiter) { client.stopDiscovery() }
                ensureTransportOpen(closed)
            } catch (error: Exception) {
                discovering = false
                client.stopDiscovery()
                throw error
            }
        }

    override suspend fun stopDiscovery() {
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

    override fun close() {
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

    private fun publish(event: NearbyTransportEvent) {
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
                        NearbyTransportEvent.DiscoveryStateChanged(it.generation, NearbyDiscoveryPhase.FAILED, "Nearby input exceeded its safe queue. Huddle will reconnect.")
                    } ?: NearbyTransportEvent.Failure("Nearby input exceeded its safe queue. Connections were closed; reconnect to recover.", discoveryStopped = true),
                )
                endpoints.forEach { callbackQueue.send(NearbyTransportEvent.Disconnected(it)) }
            }
    }

    private fun failEndpoint(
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

    private fun stopNativeEndpoints() {
        if (!clientDelegate.isInitialized()) return
        try {
            client.stopDiscovery()
            client.stopAdvertising()
            client.stopAllEndpoints()
        } catch (_: SecurityException) {
            // Revocation may race cleanup. Runtime permission state is refreshed when resumed.
        }
    }

    private val canReceiveCallbacks: Boolean get() = !closed.get() && !overloaded.get()

    private class DiscoveryRequest(val generation: Long, val info: ByteArray)

    private companion object {
        const val SDK_START_TIMEOUT_MILLIS = 10_000L
        const val CALLBACK_CAPACITY = 256
        val advertisingOptions: AdvertisingOptions =
            AdvertisingOptions
                .Builder()
                .setStrategy(Strategy.P2P_CLUSTER)
                .setLowPower(true)
                .setConnectionType(ConnectionType.NON_DISRUPTIVE)
                .build()
        val discoveryOptions: DiscoveryOptions =
            DiscoveryOptions
                .Builder()
                .setStrategy(Strategy.P2P_CLUSTER)
                .setLowPower(true)
                .build()
        val connectionOptions: ConnectionOptions =
            ConnectionOptions
                .Builder()
                .setLowPower(true)
                .setConnectionType(ConnectionType.NON_DISRUPTIVE)
                .build()
    }
}

private fun ensureTransportOpen(closed: AtomicBoolean) = check(!closed.get()) { "Nearby transport is closed." }

private fun ensureTransportReady(
    closed: AtomicBoolean,
    overloaded: AtomicBoolean,
) {
    ensureTransportOpen(closed)
    check(!overloaded.get()) { "Restart nearby discovery after the connection overflow." }
}
