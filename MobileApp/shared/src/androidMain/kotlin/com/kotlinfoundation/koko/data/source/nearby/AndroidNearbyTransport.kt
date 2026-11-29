package com.kotlinfoundation.koko.data.source.nearby

import android.bluetooth.BluetoothManager
import android.content.Context
import android.content.pm.PackageManager
import com.google.android.gms.common.ConnectionResult
import com.google.android.gms.common.GoogleApiAvailability
import com.google.android.gms.common.api.ApiException
import com.google.android.gms.nearby.Nearby
import com.google.android.gms.nearby.connection.AdvertisingOptions
import com.google.android.gms.nearby.connection.ConnectionInfo
import com.google.android.gms.nearby.connection.ConnectionLifecycleCallback
import com.google.android.gms.nearby.connection.ConnectionOptions
import com.google.android.gms.nearby.connection.ConnectionResolution
import com.google.android.gms.nearby.connection.ConnectionType
import com.google.android.gms.nearby.connection.ConnectionsClient
import com.google.android.gms.nearby.connection.ConnectionsStatusCodes
import com.google.android.gms.nearby.connection.DiscoveredEndpointInfo
import com.google.android.gms.nearby.connection.DiscoveryOptions
import com.google.android.gms.nearby.connection.EndpointDiscoveryCallback
import com.google.android.gms.nearby.connection.Payload
import com.google.android.gms.nearby.connection.PayloadCallback
import com.google.android.gms.nearby.connection.PayloadTransferUpdate
import com.google.android.gms.nearby.connection.Strategy
import com.google.android.gms.tasks.Task
import kotlinx.coroutines.CancellableContinuation
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeoutOrNull
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executor
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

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
    private val callbackQueue = Channel<NearbyTransportEvent>(CALLBACK_CAPACITY)
    private val connectedEndpoints = ConcurrentHashMap.newKeySet<String>()
    private val connectingEndpoints = ConcurrentHashMap.newKeySet<String>()
    private val waitingTasks = ConcurrentHashMap.newKeySet<CancellableContinuation<Unit>>()
    private var overflowJob: Job? = null

    @Volatile private var advertising = false

    @Volatile private var discovering = false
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
                if (!canReceiveCallbacks()) return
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
                if (!canReceiveCallbacks()) return
                connectingEndpoints.remove(endpointId)
                if (resolution.status.isSuccess) {
                    connectedEndpoints.add(endpointId)
                    publish(NearbyTransportEvent.Connected(endpointId))
                } else {
                    connectedEndpoints.remove(endpointId)
                    publish(NearbyTransportEvent.Failure(connectionFailure(resolution.status.statusCode)))
                    publish(NearbyTransportEvent.Disconnected(endpointId))
                }
            }

            override fun onDisconnected(endpointId: String) {
                connectingEndpoints.remove(endpointId)
                connectedEndpoints.remove(endpointId)
                if (canReceiveCallbacks()) publish(NearbyTransportEvent.Disconnected(endpointId))
            }
        }

    private val discovery =
        object : EndpointDiscoveryCallback() {
            override fun onEndpointFound(
                endpointId: String,
                info: DiscoveredEndpointInfo,
            ) {
                if (!canReceiveCallbacks() || !discovering || info.serviceId != NearbyConfiguration.SERVICE_ID) return
                val endpointInfo = info.endpointInfo.copyOf()
                if (endpointInfo.size <= NearbyConfiguration.MAX_ENDPOINT_INFO_BYTES) {
                    publish(NearbyTransportEvent.Found(endpointId, endpointInfo))
                }
            }

            override fun onEndpointLost(endpointId: String) {
                if (canReceiveCallbacks() && discovering) publish(NearbyTransportEvent.Lost(endpointId))
            }
        }

    private val payloads =
        object : PayloadCallback() {
            override fun onPayloadReceived(
                endpointId: String,
                payload: Payload,
            ) {
                if (!canReceiveCallbacks()) {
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
                if (!canReceiveCallbacks()) return
                if (update.status == PayloadTransferUpdate.Status.FAILURE || update.status == PayloadTransferUpdate.Status.CANCELED) {
                    failEndpoint(endpointId, "A nearby message could not be delivered. Reconnect before continuing.")
                }
            }
        }

    override suspend fun start(endpointInfo: ByteArray) =
        operations.withLock {
            ensureOpen()
            validateAnnouncement(endpointInfo)
            check(isSupported) { "Nearby sharing requires Bluetooth LE and up-to-date Google Play services." }
            val bluetooth = applicationContext.getSystemService(BluetoothManager::class.java)?.adapter
            check(bluetooth?.isEnabled == true) { "Turn on Bluetooth before looking for nearby people." }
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
                        ).awaitCompletion()
                    ensureOpen()
                    advertising = true
                    startedAdvertising = true
                    announcement = endpointInfo.copyOf()
                }
                if (!discovering) {
                    discovering = true
                    try {
                        client.startDiscovery(NearbyConfiguration.SERVICE_ID, discovery, discoveryOptions).awaitCompletion()
                        ensureOpen()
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
                throw error
            }
        }

    override suspend fun connect(
        endpointId: String,
        endpointInfo: ByteArray,
    ) {
        ensureReady()
        validateAnnouncement(endpointInfo)
        require(endpointId.isNotBlank()) { "Choose a nearby device first." }
        connectingEndpoints.add(endpointId)
        try {
            client.requestConnection(endpointInfo.copyOf(), endpointId, lifecycle, connectionOptions).awaitCompletion {
                client.disconnectFromEndpoint(endpointId)
            }
        } catch (error: Exception) {
            connectingEndpoints.remove(endpointId)
            throw error
        }
    }

    override suspend fun approve(endpointId: String) {
        ensureReady()
        client.acceptConnection(endpointId, payloads).awaitCompletion { client.disconnectFromEndpoint(endpointId) }
    }

    override suspend fun reject(endpointId: String) {
        ensureOpen()
        client.rejectConnection(endpointId).awaitCompletion()
        connectingEndpoints.remove(endpointId)
    }

    override suspend fun send(
        endpointId: String,
        bytes: ByteArray,
    ) {
        ensureReady()
        require(bytes.size <= NearbyConfiguration.MAX_PAYLOAD_BYTES) { "Nearby message exceeds the supported size." }
        check(endpointId in connectedEndpoints) { "Reconnect to this nearby device before sending." }
        client.sendPayload(endpointId, Payload.fromBytes(bytes.copyOf())).awaitCompletion()
    }

    override suspend fun disconnect(endpointId: String) {
        ensureOpen()
        client.disconnectFromEndpoint(endpointId)
        connectingEndpoints.remove(endpointId)
        connectedEndpoints.remove(endpointId)
        publish(NearbyTransportEvent.Disconnected(endpointId))
    }

    override suspend fun stopDiscovery() =
        operations.withLock {
            ensureOpen()
            discovering = false
            advertising = false
            if (clientDelegate.isInitialized()) {
                client.stopDiscovery()
                client.stopAdvertising()
            }
        }

    override fun close() {
        if (!closed.compareAndSet(false, true)) return
        discovering = false
        advertising = false
        waitingTasks.forEach { it.cancel(CancellationException("Nearby transport was closed.")) }
        waitingTasks.clear()
        stopNativeEndpoints()
        connectedEndpoints.clear()
        connectingEndpoints.clear()
        scope.cancel()
        callbackQueue.close()
    }

    private fun publish(event: NearbyTransportEvent) {
        if (!canReceiveCallbacks() || callbackQueue.trySend(event).isSuccess) return
        if (!overloaded.compareAndSet(false, true)) return
        val endpoints = (connectedEndpoints + connectingEndpoints).toList()
        discovering = false
        advertising = false
        stopNativeEndpoints()
        connectedEndpoints.clear()
        connectingEndpoints.clear()
        // One bounded recovery job waits for the existing queue to drain. The missing message is
        // explicitly fatal to these channels; accepted drawing events are never silently skipped.
        overflowJob =
            scope.launch {
                callbackQueue.send(
                    NearbyTransportEvent.Failure("Nearby input exceeded its safe queue. Connections were closed; reconnect to recover."),
                )
                endpoints.forEach { callbackQueue.send(NearbyTransportEvent.Disconnected(it)) }
            }
    }

    private fun failEndpoint(
        endpointId: String,
        message: String,
    ) {
        try {
            client.disconnectFromEndpoint(endpointId)
        } catch (_: SecurityException) {
            // A revoked permission must not crash a native callback.
        }
        connectingEndpoints.remove(endpointId)
        connectedEndpoints.remove(endpointId)
        publish(NearbyTransportEvent.Failure(message))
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

    private fun ensureOpen() = check(!closed.get()) { "Nearby transport is closed." }

    private fun ensureReady() {
        ensureOpen()
        check(!overloaded.get()) { "Restart nearby discovery after the connection overflow." }
    }

    private fun canReceiveCallbacks(): Boolean = !closed.get() && !overloaded.get()

    private fun validateAnnouncement(bytes: ByteArray) {
        require(bytes.isNotEmpty() && bytes.size <= NearbyConfiguration.MAX_ENDPOINT_INFO_BYTES) { "The nearby profile is too large." }
    }

    private suspend fun Task<Void>.awaitCompletion(onCancelled: () -> Unit = {}) {
        val completed =
            withTimeoutOrNull(TASK_TIMEOUT_MS) {
                suspendCancellableCoroutine<Unit> { continuation ->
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
                    addOnCompleteListener(DIRECT_EXECUTOR) { task ->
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

    private fun connectionFailure(code: Int): String =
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

    private companion object {
        const val CALLBACK_CAPACITY = 256
        const val TASK_TIMEOUT_MS = 15_000L
        val DIRECT_EXECUTOR = Executor { it.run() }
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
