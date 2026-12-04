package com.kotlinfoundation.koko.data.repository

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import kotlin.time.Duration.Companion.milliseconds

/** A native handshake or terminal public-profile delivery never owns the operation lock while it waits. */
internal class NearbyPublicDelivery(
    private val scope: CoroutineScope,
    private val operations: Mutex,
    private val directory: () -> NearbyPeerDirectory,
    private val closing: () -> Boolean,
    private val diagnostics: NearbyDiagnostics,
    private val onReady: suspend (PublicProfileUpdate) -> Unit,
    private val onChanged: (PublicProfileUpdate) -> Unit,
    private val disconnectInvalid: suspend (String) -> Unit,
) {
    private val publicJobs = mutableMapOf<String, Job>()
    private val connectionJobs = mutableMapOf<Long, Job>()

    fun disconnect(endpoint: String) {
        publicJobs.entries.removeAll { (key, job) ->
            val matches = key.startsWith("$endpoint:")
            if (matches) job.cancel()
            matches
        }
    }

    /** Called under admission ownership. Only terminal native waits run in child jobs. */
    suspend fun apply(effects: PublicProfileEffects) {
        effects.ready.forEach { update ->
            diagnostics.record(NearbyDiagnosticEvent.IDENTITY_READY)
            update.elapsedMillis?.let { diagnostics.measure(NearbyDiagnosticMetric.PUBLIC_IDENTITY, it) }
            onReady(update)
        }
        effects.changed.forEach(onChanged)
        effects.expired.forEach { expired ->
            if (directory().connectionCurrent(expired.endpointId, expired.connectionId)) {
                diagnostics.record(NearbyDiagnosticEvent.PROFILE_EXPIRED)
                disconnectInvalid(expired.endpointId)
            }
        }
        sendProfiles(effects.outgoing)
    }

    private fun sendProfiles(outgoing: List<PublicProfileWork>) {
        val peers = directory()
        outgoing.sortedBy { it.isThumbnail }.forEach { work ->
            if (!peers.publicWorkCurrent(work)) return@forEach
            val key = "${work.endpointId}:${work.connectionId}:${work.id}"
            if (key in publicJobs) return@forEach
            publicJobs[key] =
                scope.launch {
                    val result =
                        runCatching {
                            val delivery =
                                operations.withLock {
                                    if (!peers.publicWorkCurrent(work) || !peers.connectionCurrent(work.endpointId, work.connectionId)) {
                                        return@launch
                                    }
                                    peers.enqueue(work.endpointId, work.message)
                                }
                            delivery.await()
                        }
                    val problem = result.nativeFailure()
                    operations.withLock {
                        publicJobs.remove(key)
                        if (!closing() && peers.publicWorkCurrent(work)) apply(peers.completePublicWork(work, problem))
                    }
                }
        }
    }

    fun commands(effects: PublicConnectionEffects) {
        val peers = directory()
        effects.cancel.forEach { work -> connectionJobs.remove(work.id)?.cancel() }
        effects.outgoing.forEach { work ->
            if (!peers.publicCommandCurrent(work) || work.id in connectionJobs) return@forEach
            val job =
                scope.launch(start = CoroutineStart.LAZY) {
                    var problem: Exception? = null
                    try {
                        problem =
                            runCatching {
                                if (!operations.withLock { peers.publicCommandCurrent(work) && !closing() }) return@launch
                                withTimeout(work.timeoutMillis.milliseconds) { peers.executePublicCommand(work) }
                            }.nativeFailure()
                    } finally {
                        withContext(NonCancellable) {
                            operations.withLock {
                                connectionJobs.remove(work.id)
                                if (!closing() && peers.publicCommandCurrent(work)) peers.completePublicCommand(work, problem)
                            }
                        }
                    }
                }
            connectionJobs[work.id] = job
            job.start()
        }
    }
}

/** Native command failures complete their correlated work. VM errors still propagate. */
internal fun Result<*>.nativeFailure(): Exception? = exceptionOrNull()?.let { error -> if (error is Exception) error else throw error }
