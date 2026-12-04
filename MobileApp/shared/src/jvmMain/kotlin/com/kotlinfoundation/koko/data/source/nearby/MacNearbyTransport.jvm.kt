package com.kotlinfoundation.koko.data.source.nearby

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.cancel
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.channels.ClosedSendChannelException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import java.io.IOException
import java.nio.file.Files
import java.nio.file.Path
import java.util.UUID
import java.util.concurrent.atomic.AtomicBoolean

/**
 * BLE-only desktop transport. The platform helper owns the local Bluetooth adapter;
 * this class owns its process and validates every line before exposing a callback to shared code.
 * One repository collects [events]; the bounded channel applies backpressure without dropping data.
 */
@Suppress("TooManyFunctions") // The stable native transport API and its serialized process lifecycle share one owner.
class MacNearbyTransport(
    private val dispatcher: CoroutineDispatcher,
    private val helperPath: Path = findDesktopNearbyHelperPath(),
    writeTimeoutMillis: Long = 5_000L,
    private val deliveryTimeoutMillis: Long = 15_000L,
) : NearbyTransport {
    private val lifetime = CoroutineScope(SupervisorJob() + dispatcher)
    private val callbacks = Channel<NearbyTransportEvent>(capacity = 64)
    private val commandMutex = Mutex()
    private val stateLock = Any()
    private val closed = AtomicBoolean(false)
    override val awaitsDiscoveryReady: Boolean get() = true
    override val maximumConcurrentSends = 1
    override val canRestartDiscovery: Boolean get() = !closed.get()
    private val writer = MacNearbyCommandWriter(dispatcher, writeTimeoutMillis)

    @Volatile
    private var running: MacNearbySession? = null

    @Volatile
    private var requestedGeneration: Long? = null

    override val isSupported: Boolean
        get() = isSupportedDesktop() && Files.isRegularFile(helperPath) && Files.isExecutable(helperPath)

    override val events: Flow<NearbyTransportEvent> = callbacks.receiveAsFlow()

    override suspend fun start(endpointInfo: ByteArray) {
        require(endpointInfo.isNotEmpty() && endpointInfo.size <= NearbyConfiguration.MAX_ENDPOINT_INFO_BYTES)
        command("start", bytes = endpointInfo, startHelper = true)
    }

    override suspend fun startDiscovery(
        endpointInfo: ByteArray,
        generation: Long,
    ) {
        require(endpointInfo.isNotEmpty() && endpointInfo.size <= NearbyConfiguration.MAX_ENDPOINT_INFO_BYTES)
        requestedGeneration = generation
        command("start", bytes = endpointInfo, startHelper = true, generation = generation)
    }

    override suspend fun connect(
        endpointId: String,
        endpointInfo: ByteArray,
    ) {
        require(endpointInfo.isNotEmpty() && endpointInfo.size <= NearbyConfiguration.MAX_ENDPOINT_INFO_BYTES)
        command("connect", endpointId, endpointInfo)
    }

    override suspend fun approve(endpointId: String) {
        command("approve", endpointId)
    }

    override suspend fun reject(endpointId: String) {
        command("reject", endpointId)
    }

    override suspend fun send(
        endpointId: String,
        bytes: ByteArray,
    ) {
        require(bytes.size <= NearbyConfiguration.MAX_PAYLOAD_BYTES)
        command("send", endpointId, bytes.copyOf())
    }

    override suspend fun send(
        endpointId: String,
        bytes: ByteArray,
        deliveryId: String,
    ) {
        require(bytes.size <= NearbyConfiguration.MAX_PAYLOAD_BYTES)
        require(UUID.fromString(deliveryId).toString() == deliveryId)
        command("send", endpointId, bytes.copyOf(), deliveryId = deliveryId)
    }

    override suspend fun cancelSend(
        endpointId: String,
        deliveryId: String,
    ) {
        val session = running ?: return
        cancelDelivery(session, endpointId, deliveryId)
    }

    override suspend fun disconnect(endpointId: String) {
        command("disconnect", endpointId)
    }

    override suspend fun stopDiscovery() {
        requestedGeneration = null
        command("stop-discovery", ignoreMissingHelper = true)
    }

    override suspend fun refreshDiscovery() {
        command("refresh-discovery", ignoreMissingHelper = true)
    }

    private suspend fun command(
        type: String,
        endpointId: String? = null,
        bytes: ByteArray? = null,
        startHelper: Boolean = false,
        ignoreMissingHelper: Boolean = false,
        generation: Long? = null,
        deliveryId: String? = null,
    ) = withContext(dispatcher) {
        if (endpointId != null) requireValidMacNearbyEndpoint(endpointId)
        check(!closed.get()) { "The nearby transport has been closed." }
        val request = MacCommandRequest(type, endpointId, bytes, startHelper, ignoreMissingHelper, generation)
        val execution = MacCommandExecution(if (type == "send") deliveryId ?: UUID.randomUUID().toString() else null)
        try {
            commandMutex.withLock { writeCommand(request, execution) }
            // Pipe ordering stays serialized, but a slow peer cannot own every other peer's delivery lane.
            execution.delivered?.let { receipt -> withTimeout(deliveryTimeoutMillis) { receipt.await() } }
        } catch (_: TimeoutCancellationException) {
            val message = "Bluetooth message delivery took too long. Reconnect to receive the current canvas."
            if (execution.canCancel(endpointId)) {
                cancelDelivery(requireNotNull(execution.session), requireNotNull(endpointId), requireNotNull(execution.requestId))
                throw MacNearbyDeliveryException(message)
            }
            execution.failure = execution.session to message
        } catch (error: CancellationException) {
            if (execution.canCancel(endpointId)) {
                cancelDelivery(requireNotNull(execution.session), requireNotNull(endpointId), requireNotNull(execution.requestId))
            }
            throw error
        } catch (error: MacNearbyDeliveryException) {
            // A terminal failure belongs to this exact payload/peer; retain other healthy channels.
            throw error
        } catch (_: IOException) {
            execution.failure = execution.session to
                (execution.session?.terminalFailure ?: "The Huddle nearby helper stopped accepting commands. Reopen Huddle to retry.")
        }
        reportCommandFailure(request, execution.failure)
    }

    /** This stage alone owns pipe serialization and reserves the exact native delivery receipt. */
    private suspend fun writeCommand(
        request: MacCommandRequest,
        execution: MacCommandExecution,
    ) {
        check(!closed.get()) { "The nearby transport has been closed." }
        val session = commandSession(request, execution)
        if (session == null) {
            if (execution.failure == null && !request.ignoreMissingHelper) {
                execution.failure = null to "Start nearby discovery before connecting."
            }
            return
        }
        execution.session = session
        execution.delivered = execution.requestId?.let { session.deliveries.expect(it, requireNotNull(request.endpointId)) }
        writer.write(
            session.process,
            MacNearbyLineProtocol.encode(request.type, request.endpointId, request.bytes, execution.requestId, request.generation),
        ) { session.terminalFailure = it }
        execution.written = true
    }

    @Suppress("SwallowedException") // Pipe failure details may contain private native metadata; publish a fixed recovery message.
    private fun commandSession(request: MacCommandRequest, execution: MacCommandExecution): MacNearbySession? =
        running ?: if (request.startHelper) {
            try {
                createSession()
            } catch (error: IOException) {
                execution.failure = null to (error.message ?: "Could not start the Huddle nearby helper.")
                null
            }
        } else {
            null
        }

    private suspend fun reportCommandFailure(
        request: MacCommandRequest,
        failure: Pair<MacNearbySession?, String>?,
    ) {
        failure?.let { (session, message) ->
            if (session == null) {
                val generation = request.generation
                if (generation != null && requestedGeneration == generation) {
                    emit(NearbyTransportEvent.DiscoveryStateChanged(generation, NearbyDiscoveryPhase.FAILED, message))
                } else {
                    emit(NearbyTransportEvent.Failure(message))
                }
            } else {
                finish(session, message)
            }
            if (request.type == "send") throw IOException(message)
        }
    }

    /** SDK cancellation is endpoint scoped; a failed IPC write still invalidates the owned helper. */
    private suspend fun cancelDelivery(
        session: MacNearbySession,
        endpointId: String,
        deliveryId: String,
    ) {
        withContext(NonCancellable + dispatcher) {
            if (!session.deliveries.cancel(deliveryId, endpointId)) return@withContext
            try {
                commandMutex.withLock {
                    if (running !== session || closed.get()) return@withLock
                    writer.write(session.process, MacNearbyLineProtocol.encode("cancel-send", endpointId, null, deliveryId)) {
                        session.terminalFailure = it
                    }
                }
            } catch (_: IOException) {
                finish(session, "The Huddle nearby helper stopped accepting cancellation. Retry nearby discovery.")
            }
        }
    }

    private fun createSession(): MacNearbySession {
        validateHelper()
        return launchHelper()
    }

    private fun validateHelper() {
        val failure =
            when {
                !isSupportedDesktop() -> {
                    "Nearby Bluetooth discovery requires a supported desktop operating system."
                }

                !Files.isRegularFile(helperPath) || !Files.isExecutable(helperPath) -> {
                    "Huddle's Bluetooth helper is missing. Build the desktop distribution and reopen Huddle."
                }

                else -> {
                    null
                }
            }
        if (failure != null) throw IOException(failure)
    }

    private fun launchHelper(): MacNearbySession {
        val process =
            ProcessBuilder(
                helperPath.toAbsolutePath().toString(),
                "--enable-radio",
                "--service-id",
                NearbyConfiguration.SERVICE_ID,
                "--max-payload-bytes",
                NearbyConfiguration.MAX_PAYLOAD_BYTES.toString(),
                "--max-endpoint-info-bytes",
                NearbyConfiguration.MAX_ENDPOINT_INFO_BYTES.toString(),
            ).start()
        val session = MacNearbySession(process)
        synchronized(stateLock) {
            if (closed.get()) {
                process.destroy()
                throw IOException("The nearby transport has been closed.")
            }
            running = session
        }
        lifetime.launch {
            session.readEvents(closed, { event ->
                if (event is NearbyTransportEvent.DiscoveryStateChanged && event.generation != requestedGeneration) return@readEvents
                // Never block the receipt reader behind a collector which is itself awaiting a send.
                if (!closed.get() && !callbacks.trySend(event).isSuccess) {
                    finish(session, "Nearby input exceeded its safe queue. Reconnect to receive the current canvas.")
                }
            }) { message -> finish(session, message) }
        }
        lifetime.launch { session.drainDiagnostics() }
        lifetime.launch {
            // lifetime uses the injected background dispatcher; close/watchdog terminate the owned helper to release this wait.
            @Suppress("BlockingMethodInNonBlockingContext")
            val exitCode = process.waitFor()
            finish(
                session,
                "Huddle's Bluetooth helper exited ($exitCode). Check Bluetooth access in System Settings and reopen Huddle.",
            )
        }
        return session
    }

    private fun finish(
        session: MacNearbySession,
        message: String,
    ) {
        val ownsSession =
            synchronized(stateLock) {
                if (running !== session) {
                    false
                } else {
                    running = null
                    true
                }
            }
        if (!ownsSession) return
        session.terminalFailure = session.terminalFailure ?: message
        session.deliveries.fail(message)
        session.process.destroyForcibly()
        val discovered = session.discoveredEndpoints.toList()
        val connected = session.endpoints.toList()
        session.discoveredEndpoints.clear()
        session.endpoints.clear()
        lifetime.launch {
            if (!closed.get()) {
                val generation = requestedGeneration
                if (generation != null) {
                    emit(
                        NearbyTransportEvent.DiscoveryStateChanged(
                            generation,
                            NearbyDiscoveryPhase.FAILED,
                            session.terminalFailure ?: message,
                        ),
                    )
                } else {
                    emit(NearbyTransportEvent.Failure(session.terminalFailure ?: message, discoveryStopped = true))
                }
                discovered.forEach { emit(NearbyTransportEvent.Lost(it)) }
                connected.forEach { emit(NearbyTransportEvent.Disconnected(it)) }
            }
        }
    }

    private suspend fun emit(event: NearbyTransportEvent) {
        if (closed.get()) return
        try {
            callbacks.send(event)
        } catch (error: ClosedSendChannelException) {
            if (!closed.get()) throw error
        }
    }

    override fun close() {
        if (!closed.compareAndSet(false, true)) return
        requestedGeneration = null
        val session = synchronized(stateLock) { running.also { running = null } }
        session?.deliveries?.fail("The nearby transport has been closed.")
        // Terminating the owned helper releases all native radio handles and unblocks pipe readers.
        session?.process?.destroyForcibly()
        writer.close()
        callbacks.close()
        lifetime.cancel()
    }
}

/** Immutable command inputs; the caller's existing byte-copy and native endpoint validation remain unchanged. */
private class MacCommandRequest(
    val type: String,
    val endpointId: String?,
    val bytes: ByteArray?,
    val startHelper: Boolean,
    val ignoreMissingHelper: Boolean,
    val generation: Long?,
)

/** One invocation retains its write/terminal state after releasing the pipe mutex to await delivery. */
private class MacCommandExecution(
    val requestId: String?,
) {
    var failure: Pair<MacNearbySession?, String>? = null
    var session: MacNearbySession? = null
    var delivered: CompletableDeferred<Unit>? = null
    var written = false

    fun canCancel(endpointId: String?): Boolean {
        val boundSession = session != null && endpointId != null
        return written && boundSession && requestId != null
    }
}

private fun isSupportedDesktop(): Boolean = isSupportedMac() || desktopRadioHost() != null

private fun desktopRadioHost(): String? {
    val os = System.getProperty("os.name", "")
    return when {
        os.startsWith("Windows", ignoreCase = true) -> "windows"
        os.equals("Linux", ignoreCase = true) -> "linux"
        else -> null
    }
}

private fun findDesktopNearbyHelperPath(): Path {
    val host = desktopRadioHost() ?: return findMacNearbyHelperPath()
    val override = System.getProperty("huddle.nearby.helper.path")?.takeIf(String::isNotBlank)
    return if (override != null) Path.of(override) else packagedDesktopHelper(host)
}

private fun packagedDesktopHelper(host: String): Path {
    val executable = if (host == "windows") "huddle-nearby-bridge.exe" else "huddle-nearby-bridge"
    val packaged = System.getProperty("compose.application.resources.dir")?.let { Path.of(it, "nearby", executable) }
    if (packaged != null && Files.isRegularFile(packaged)) return packaged
    val workingDirectory = Path.of(System.getProperty("user.dir"))
    val relativePath = "nearby-gatt/build/app-resources/$host/nearby/$executable"
    return listOf(workingDirectory.resolve(relativePath), workingDirectory.resolve("MobileApp").resolve(relativePath))
        .firstOrNull(Files::isRegularFile) ?: workingDirectory.resolve(relativePath)
}

/** Supports both a packaged Compose application and a checkout launched from either project root. */
fun findMacNearbyHelperPath(): Path {
    System.getProperty("huddle.nearby.helper.path")?.takeIf(String::isNotBlank)?.let { return helperExecutable(Path.of(it)) }
    val candidates =
        buildList {
            System.getProperty("compose.application.resources.dir")?.let {
                add(Path.of(it, "nearby", "HuddleNearbyHelper.app"))
            }
            val workingDirectory = Path.of(System.getProperty("user.dir"))
            add(workingDirectory.resolve("nearby-macos/build/HuddleNearbyHelper.app"))
            add(workingDirectory.resolve("MobileApp/nearby-macos/build/HuddleNearbyHelper.app"))
        }.map(::helperExecutable)
    return candidates.firstOrNull { Files.isRegularFile(it) && Files.isExecutable(it) } ?: candidates.last()
}

private fun helperExecutable(path: Path): Path =
    if (path.fileName.toString().endsWith(".app")) {
        path.resolve("Contents/MacOS/huddle-nearby-bridge")
    } else {
        path
    }

private fun isSupportedMac(): Boolean = System.getProperty("os.name", "").startsWith("Mac", ignoreCase = true) && isSupportedMacVersion()

private fun isSupportedMacVersion(): Boolean {
    val version = System.getProperty("os.version", "").split('.').mapNotNull(String::toIntOrNull)
    val major = version.getOrNull(0) ?: 0
    return major > FIRST_SUPPORTED_MAC_MAJOR ||
        (major == FIRST_SUPPORTED_MAC_MAJOR && (version.getOrNull(1) ?: 0) >= FIRST_SUPPORTED_MAC_MINOR)
}

private const val FIRST_SUPPORTED_MAC_MAJOR = 10
private const val FIRST_SUPPORTED_MAC_MINOR = 15
