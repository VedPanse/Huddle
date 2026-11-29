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
 * BLE-only native Nearby transport. The helper owns Core Bluetooth and the official Swift SDK;
 * this class owns its process and validates every line before exposing a callback to shared code.
 * One repository collects [events]; the bounded channel applies backpressure without dropping data.
 */
class MacNearbyTransport(
    private val dispatcher: CoroutineDispatcher,
    private val helperPath: Path = findMacNearbyHelperPath(),
    writeTimeoutMillis: Long = 5_000L,
) : NearbyTransport {
    private val lifetime = CoroutineScope(SupervisorJob() + dispatcher)
    private val callbacks = Channel<NearbyTransportEvent>(capacity = 64)
    private val commandMutex = Mutex()
    private val stateLock = Any()
    private val closed = AtomicBoolean(false)
    private val writer = MacNearbyCommandWriter(dispatcher, writeTimeoutMillis)

    @Volatile
    private var running: BridgeSession? = null

    override val isSupported: Boolean
        get() = isSupportedMac() && Files.isRegularFile(helperPath) && Files.isExecutable(helperPath)

    override val events: Flow<NearbyTransportEvent> = callbacks.receiveAsFlow()

    override suspend fun start(endpointInfo: ByteArray) {
        require(endpointInfo.isNotEmpty() && endpointInfo.size <= NearbyConfiguration.MAX_ENDPOINT_INFO_BYTES)
        command("start", bytes = endpointInfo, startHelper = true)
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
        command("send", endpointId, bytes)
    }

    override suspend fun disconnect(endpointId: String) {
        command("disconnect", endpointId)
    }

    override suspend fun stopDiscovery() {
        command("stop-discovery", ignoreMissingHelper = true)
    }

    private suspend fun command(
        type: String,
        endpointId: String? = null,
        bytes: ByteArray? = null,
        startHelper: Boolean = false,
        ignoreMissingHelper: Boolean = false,
    ) = withContext(dispatcher) {
        if (endpointId != null) requireValidMacNearbyEndpoint(endpointId)
        check(!closed.get()) { "The nearby transport has been closed." }
        var failure: Pair<BridgeSession?, String>? = null
        commandMutex.withLock {
            val session =
                running ?: if (startHelper) {
                    try {
                        createSession()
                    } catch (error: IOException) {
                        failure = null to (error.message ?: "Could not start the Huddle nearby helper.")
                        null
                    }
                } else {
                    null
                }
            if (session == null) {
                if (failure == null && !ignoreMissingHelper) failure = null to "Start nearby discovery before connecting."
                return@withLock
            }
            try {
                writer.write(session.process, MacNearbyLineProtocol.encode(type, endpointId, bytes)) { message ->
                    session.terminalFailure = message
                }
            } catch (error: IOException) {
                failure =
                    session to (session.terminalFailure ?: "The Huddle nearby helper stopped accepting commands. Reopen Huddle to retry.")
            }
        }
        failure?.let { (session, message) ->
            if (session == null) emit(NearbyTransportEvent.Failure(message)) else finish(session, message)
        }
    }

    private fun createSession(): BridgeSession {
        if (!isSupportedMac()) throw IOException("Nearby Bluetooth discovery currently requires macOS 10.15 or later.")
        if (!Files.isRegularFile(helperPath) || !Files.isExecutable(helperPath)) {
            throw IOException(
                "Huddle's Bluetooth helper is missing. Build MobileApp/nearby-macos/scripts/build-helper.sh and reopen Huddle.",
            )
        }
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
        val session = BridgeSession(process)
        synchronized(stateLock) {
            if (closed.get()) {
                process.destroy()
                throw IOException("The nearby transport has been closed.")
            }
            running = session
        }
        lifetime.launch { readEvents(session) }
        lifetime.launch { drainDiagnostics(session) }
        lifetime.launch {
            val exitCode = process.waitFor()
            finish(
                session,
                "Huddle's Bluetooth helper exited ($exitCode). Check Bluetooth access in System Settings and reopen Huddle.",
            )
        }
        return session
    }

    private suspend fun readEvents(session: BridgeSession) {
        try {
            val input = session.process.inputStream.buffered()
            while (!closed.get()) {
                val line = MacNearbyLineProtocol.readLine(input) ?: break
                val event = MacNearbyLineProtocol.decode(line) ?: continue
                when (event) {
                    is NearbyTransportEvent.Found -> session.discoveredEndpoints.add(event.endpointId)
                    is NearbyTransportEvent.Lost -> session.discoveredEndpoints.remove(event.endpointId)
                    is NearbyTransportEvent.Connected -> session.endpoints.add(event.endpointId)
                    is NearbyTransportEvent.Disconnected -> session.endpoints.remove(event.endpointId)
                    else -> Unit
                }
                emit(event)
            }
        } catch (error: CancellationException) {
            throw error
        } catch (error: Exception) {
            finish(session, "Invalid response from Huddle's Bluetooth helper. Rebuild the helper and reopen Huddle.")
        }
    }

    private fun drainDiagnostics(session: BridgeSession) {
        // Drain SDK stderr continuously so verbose native logging cannot fill the process pipe.
        // Diagnostics may contain endpoint metadata; keep them out of UI and persistent storage.
        try {
            val buffer = ByteArray(2_048)
            while (session.process.errorStream.read(buffer) >= 0) {
                // Discard diagnostics after draining the process pipe.
            }
        } catch (_: IOException) {
            // Closing a child process closes its diagnostic pipe as well.
        }
    }

    private suspend fun finish(
        session: BridgeSession,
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
        session.process.destroy()
        if (!closed.get()) {
            emit(NearbyTransportEvent.Failure(session.terminalFailure ?: message))
            session.discoveredEndpoints.forEach { emit(NearbyTransportEvent.Lost(it)) }
            session.endpoints.forEach { emit(NearbyTransportEvent.Disconnected(it)) }
        }
        session.discoveredEndpoints.clear()
        session.endpoints.clear()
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
        val session = synchronized(stateLock) { running.also { running = null } }
        // Terminating the owned helper releases all native radio handles and unblocks pipe readers.
        session?.process?.destroyForcibly()
        writer.close()
        callbacks.close()
        lifetime.cancel()
    }

    private class BridgeSession(
        val process: Process,
    ) {
        val endpoints: MutableSet<String> = ConcurrentHashMap.newKeySet()
        val discoveredEndpoints: MutableSet<String> = ConcurrentHashMap.newKeySet()

        @Volatile
        var terminalFailure: String? = null
    }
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

private fun isSupportedMac(): Boolean {
    if (!System.getProperty("os.name", "").startsWith("Mac", ignoreCase = true)) return false
    val version = System.getProperty("os.version", "").split('.').mapNotNull(String::toIntOrNull)
    val major = version.getOrNull(0) ?: return false
    return major > 10 || (major == 10 && (version.getOrNull(1) ?: 0) >= 15)
}
