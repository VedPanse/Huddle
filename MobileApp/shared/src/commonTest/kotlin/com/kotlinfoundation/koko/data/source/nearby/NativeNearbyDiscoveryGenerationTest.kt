package com.kotlinfoundation.koko.data.source.nearby

import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** Checks lifecycle correlation at the native boundary without granting permissions or opening radios. */
@OptIn(ExperimentalCoroutinesApi::class)
class NativeNearbyDiscoveryGenerationTest {
    @Test
    fun `permission waiting consumes no SDK deadline and cannot block another peer control`() =
        runTest {
            val driver = GenerationDriver()
            val transport = NativeNearbyTransport(driver, StandardTestDispatcher(testScheduler), commandTimeoutMillis = 100)
            val events = mutableListOf<NearbyTransportEvent>()
            backgroundScope.launch { transport.events.collect(events::add) }
            try {
                transport.startDiscovery(byteArrayOf(1), 11)
                runCurrent()
                driver.phase(11, NearbyDiscoveryPhase.WAITING_PERMISSION)
                runCurrent()
                advanceTimeBy(10_000)
                runCurrent()
                assertTrue(transport.canRestartDiscovery)
                assertEquals(0, driver.closeCount)
                val approval = async { transport.approve("another-peer") }
                runCurrent()
                approval.await()
                assertEquals(listOf(NativeNearbyCommand.APPROVE), driver.commands)
                assertFalse(events.any { it is NearbyTransportEvent.DiscoveryStateChanged && it.phase == NearbyDiscoveryPhase.FAILED })
            } finally {
                transport.close()
            }
        }

    @Test
    fun `radio off and on remain within requested generation and old readiness after stop is ignored`() =
        runTest {
            val driver = GenerationDriver()
            val transport = NativeNearbyTransport(driver, StandardTestDispatcher(testScheduler))
            val events = mutableListOf<NearbyTransportEvent>()
            backgroundScope.launch { transport.events.collect(events::add) }
            try {
                transport.startDiscovery(byteArrayOf(1), 21)
                driver.phase(21, NearbyDiscoveryPhase.STARTING)
                driver.phase(21, NearbyDiscoveryPhase.READY)
                runCurrent()
                driver.phase(21, NearbyDiscoveryPhase.WAITING_RADIO)
                driver.phase(21, NearbyDiscoveryPhase.STARTING)
                driver.phase(21, NearbyDiscoveryPhase.READY)
                runCurrent()
                assertEquals(
                    2,
                    events.filterIsInstance<NearbyTransportEvent.DiscoveryStateChanged>().count {
                        it.phase ==
                            NearbyDiscoveryPhase.READY
                    },
                )
                transport.stopDiscovery()
                driver.phase(21, NearbyDiscoveryPhase.READY)
                transport.startDiscovery(byteArrayOf(2), 22)
                driver.phase(21, NearbyDiscoveryPhase.FAILED)
                driver.phase(22, NearbyDiscoveryPhase.STARTING)
                driver.phase(22, NearbyDiscoveryPhase.READY)
                runCurrent()
                val states = events.filterIsInstance<NearbyTransportEvent.DiscoveryStateChanged>()
                assertEquals(3, states.count { it.phase == NearbyDiscoveryPhase.READY })
                assertEquals(22L, states.last().generation)
                assertFalse(states.any { it.phase == NearbyDiscoveryPhase.FAILED })
            } finally {
                transport.close()
            }
        }
}

private class GenerationDriver : NativeNearbyDriver {
    private var listener: NativeNearbyListener? = null
    val commands = mutableListOf<NativeNearbyCommand>()
    var closeCount = 0
        private set

    override fun setListener(listener: NativeNearbyListener?) {
        this.listener = listener
    }

    override fun startDiscovery(
        endpointInfo: ByteArray,
        generation: Long,
        completion: (String?) -> Unit,
    ) {
        completion(null)
    }

    override fun execute(
        command: NativeNearbyCommand,
        endpointId: String?,
        bytes: ByteArray?,
        completion: (String?) -> Unit,
    ) {
        commands += command
        completion(null)
    }

    fun phase(
        generation: Long,
        phase: NearbyDiscoveryPhase,
    ) = listener?.discoveryState(generation, phase, null, true)

    override fun close() {
        closeCount++
    }
}
