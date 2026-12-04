package com.kotlinfoundation.koko.data.repository

import com.kotlinfoundation.koko.data.source.nearby.NearbyDiscoveryBlockedException
import com.kotlinfoundation.koko.data.source.nearby.NearbyDiscoveryPhase
import com.kotlinfoundation.koko.data.source.nearby.NearbyProtocol
import com.kotlinfoundation.koko.data.source.nearby.NearbyTransport
import com.kotlinfoundation.koko.data.source.nearby.NearbyTransportEvent
import com.kotlinfoundation.koko.domain.model.PeerProfile
import com.kotlinfoundation.koko.domain.model.nearby.NearbyDiscoveryStatus
import com.kotlinfoundation.koko.domain.model.nearby.NearbyPeopleState
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancel
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlin.time.Duration.Companion.milliseconds

/** Retains foreground intent; native readiness is generation-tagged and all startup IO is asynchronous. */
internal class NearbyProfileDiscovery(
    private val scope: CoroutineScope,
    private val operations: Mutex,
    private val transport: NearbyTransport,
    private val mutablePeople: MutableStateFlow<NearbyPeopleState>,
    private val discoveryErrors: NearbyDiscoveryErrors,
    private val discoveryClock: () -> Long,
    private val diagnostics: NearbyDiagnostics,
    private val directory: NearbyPeerDirectory,
    private val closing: StateFlow<Boolean>,
    private val onPublicEffects: suspend (PublicProfileEffects) -> Unit,
    private val publishPeople: () -> Unit,
    private val beforeStop: () -> Set<String>,
    private val disconnected: suspend (String) -> Unit,
) {
    private var maintenance: Job? = null
    private var startup: Job? = null
    private var requested = false
    private var generation = 0L
    private var failures = 0
    private var retryAt: Long? = null
    private var startingAt: Long? = null

    fun isRequested(): Boolean = requested

    fun changed(event: NearbyTransportEvent.DiscoveryStateChanged) =
        run {
            if (!requested || event.generation != generation) return@run
            val status = event.phase.asDiscoveryStatus()
            if (mutablePeople.value.discoveryStatus != status) diagnostics.phase(status, generation)
            mutablePeople.update { it.copy(discoveryStatus = status, discoveryGeneration = generation) }
            startingAt = if (event.phase == NearbyDiscoveryPhase.STARTING) discoveryClock() else null
            when (event.phase) {
                NearbyDiscoveryPhase.READY -> {
                    ready()
                }

                NearbyDiscoveryPhase.FAILED, NearbyDiscoveryPhase.STOPPED -> {
                    failed(
                        NearbyTransportEvent.Failure(
                            event.message ?: "Huddle is restarting its nearby search.",
                            discoveryStopped = true,
                            discoveryRetryable = event.retryable,
                        ),
                    )
                }

                NearbyDiscoveryPhase.WAITING_PERMISSION, NearbyDiscoveryPhase.WAITING_RADIO -> {
                    retryAt = null
                    mutablePeople.update { it.copy(isDiscovering = false, isRestartingDiscovery = true) }
                    event.message?.let { discoveryErrors.record(NearbyTransportEvent.Failure(it)) }
                }

                NearbyDiscoveryPhase.STARTING -> {
                    mutablePeople.update { it.copy(isDiscovering = false, isRestartingDiscovery = true) }
                }
            }
        }

    fun failed(event: NearbyTransportEvent.Failure) =
        run {
            if (!requested && event.discoveryStopped) return@run
            discoveryErrors.record(event)
            if (event.discoveryStopped) {
                startingAt = null
                mutablePeople.update {
                    it.copy(
                        isDiscovering = false,
                        canRestartDiscovery = transport.canRestartDiscovery,
                        discoveryStatus = NearbyDiscoveryStatus.FAILED,
                    )
                }
                if (event.discoveryRetryable && transport.canRestartDiscovery) {
                    scheduleRetry()
                } else {
                    retryAt = null
                    mutablePeople.update { it.copy(isRestartingDiscovery = false) }
                }
            }
        }

    fun ready() =
        run {
            if (!requested) return@run
            retryAt = null
            startingAt = null
            failures = 0
            mutablePeople.update {
                it.copy(
                    isDiscovering = true,
                    isRestartingDiscovery = false,
                    discoveryStatus = NearbyDiscoveryStatus.READY,
                    discoveryGeneration = generation,
                )
            }
            discoveryErrors.discoveryReady()
        }

    private fun scheduleRetry() =
        run {
            if (!requested || retryAt != null) return@run
            val delay = (DISCOVERY_MAINTENANCE_MILLIS * (1L shl failures.coerceAtMost(5))).coerceAtMost(30_000L)
            failures += 1
            retryAt = discoveryClock() + delay
            mutablePeople.update { it.copy(isRestartingDiscovery = true, discoveryStatus = NearbyDiscoveryStatus.RETRYING) }
            maintain()
        }

    private suspend fun attemptStart() =
        run {
            retryAt = null
            generation++
            val attempt = generation
            val announcement = NearbyProtocol.announcement(mutablePeople.requireProfile().id)
            mutablePeople.update {
                it.copy(
                    isDiscovering = false,
                    isRestartingDiscovery = true,
                    discoveryStatus = NearbyDiscoveryStatus.STARTING,
                    discoveryGeneration = attempt,
                )
            }
            startingAt = discoveryClock()
            diagnostics.record(NearbyDiagnosticEvent.DISCOVERY_RESTART)
            startup?.cancel()
            val dispatched = CompletableDeferred<Unit>()
            currentCoroutineContext()[NearbyDeliveryBatch]?.retain(dispatched)
            startup =
                scope.launch {
                    val error =
                        runCatching {
                            transport.startDiscovery(announcement, attempt)
                            if (!transport.awaitsDiscoveryReady) {
                                operations.withLock {
                                    if (requested && generation == attempt) ready()
                                }
                            }
                            dispatched.complete(Unit)
                        }.nativeFailure()
                    if (error != null) {
                        reportDiscoveryStartupFailure(dispatched, error, operations, { requested && generation == attempt }, ::failed)
                    }
                }
        }

    fun cancelMaintenance() {
        maintenance?.cancel()
        maintenance = null
        startup?.cancel()
        startup = null
    }

    private fun maintain() {
        if (maintenance?.isActive == true) return
        maintenance =
            scope.launch {
                while (true) {
                    delay(DISCOVERY_MAINTENANCE_MILLIS.milliseconds)
                    run {
                        operations.withLock {
                            if (closing.value || !requested) return@launch
                            if (startingAt?.let { discoveryClock() - it >= DISCOVERY_START_DEADLINE_MILLIS } == true) {
                                failed(NearbyTransportEvent.Failure("Huddle is restarting its nearby search.", discoveryStopped = true))
                            }
                            if (retryAt?.let { discoveryClock() >= it } == true) attemptStart()
                            val profile = mutablePeople.value.profile ?: return@launch
                            onPublicEffects(directory.maintainPublicProfiles(profile))
                            if (mutablePeople.value.isDiscovering) {
                                directory.retryDiscovery(profile) { /* Public probes retry independently of activity errors. */ }
                            }
                            publishPeople()
                        }
                    }
                }
            }
    }

    suspend fun profileIdentityChanged() {
        if (requested) attemptStart()
    }

    suspend fun start() =
        run {
            require(transport.isSupported) { "Nearby connections are unavailable on this device." }
            val profile = mutablePeople.requireProfile()
            requested = true
            failures = 0
            maintain()
            // A healthy scanner owns live BLE sockets; refreshing it would discard peers rather than improve discovery.
            if (!mutablePeople.value.isDiscovering) attemptStart()
            directory.retryVisible(profile) { /* A failed public-profile probe is retried automatically. */ }
        }

    suspend fun stop() =
        run {
            val activityPeers = beforeStop()
            requested = false
            generation++
            retryAt = null
            startingAt = null
            failures = 0
            mutablePeople.update {
                it.copy(
                    isDiscovering = false,
                    isRestartingDiscovery = false,
                    discoveryStatus = NearbyDiscoveryStatus.STOPPED,
                    discoveryGeneration = generation,
                )
            }
            cancelMaintenance()
            directory.stopDiscovery(activityPeers, disconnected)
        }
}

private fun StateFlow<NearbyPeopleState>.requireProfile(): PeerProfile =
    requireNotNull(value.profile) { "Save your public profile before looking nearby." }

private const val DISCOVERY_MAINTENANCE_MILLIS = 1_000L
private const val DISCOVERY_START_DEADLINE_MILLIS = 10_000L

private fun NearbyDiscoveryPhase.asDiscoveryStatus(): NearbyDiscoveryStatus =
    when (this) {
        NearbyDiscoveryPhase.WAITING_PERMISSION -> NearbyDiscoveryStatus.WAITING_PERMISSION
        NearbyDiscoveryPhase.WAITING_RADIO -> NearbyDiscoveryStatus.WAITING_RADIO
        NearbyDiscoveryPhase.STARTING -> NearbyDiscoveryStatus.STARTING
        NearbyDiscoveryPhase.READY -> NearbyDiscoveryStatus.READY
        NearbyDiscoveryPhase.FAILED -> NearbyDiscoveryStatus.FAILED
        NearbyDiscoveryPhase.STOPPED -> NearbyDiscoveryStatus.STOPPED
    }

private suspend fun reportDiscoveryStartupFailure(
    dispatched: CompletableDeferred<Unit>,
    error: Exception,
    operations: Mutex,
    current: () -> Boolean,
    onFailure: (NearbyTransportEvent.Failure) -> Unit,
) {
    if (error is CancellationException) {
        dispatched.completeExceptionally(StaleNearbyDelivery())
        throw error
    }
    operations.withLock {
        if (current()) {
            onFailure(
                NearbyTransportEvent.Failure(
                    error.message ?: "Huddle could not restart searching.",
                    discoveryStopped = true,
                    discoveryRetryable = error !is NearbyDiscoveryBlockedException,
                ),
            )
        }
    }
    dispatched.completeExceptionally(error)
}

/** Loads the saved identity while keeping the adjacent permission and discovery state intact. */
internal suspend fun loadSavedNearbyProfile(
    people: MutableStateFlow<NearbyPeopleState>,
    profiles: PeerProfileRepository,
) {
    people.update { it.copy(isLoadingProfile = true) }
    try {
        people.update { it.copy(profile = profiles.load().getOrThrow(), error = null) }
    } finally {
        people.update { it.copy(isLoadingProfile = false) }
    }
}
