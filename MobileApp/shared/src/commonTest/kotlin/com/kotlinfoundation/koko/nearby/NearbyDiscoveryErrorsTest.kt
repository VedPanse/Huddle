package com.kotlinfoundation.koko.nearby

import com.kotlinfoundation.koko.data.repository.NearbyDiscoveryErrors
import com.kotlinfoundation.koko.data.source.nearby.NearbyTransportEvent
import com.kotlinfoundation.koko.domain.model.nearby.NearbyPeopleState
import kotlinx.coroutines.flow.MutableStateFlow
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class NearbyDiscoveryErrorsTest {
    @Test
    fun `native ready clears the old permission failure only after successful startup`() {
        val people = MutableStateFlow(NearbyPeopleState())
        val errors = NearbyDiscoveryErrors(people)
        errors.record(NearbyTransportEvent.Failure("Allow Bluetooth for Huddle in Settings, then try again."))
        errors.peerReady("unrelated-peer")
        assertEquals("Allow Bluetooth for Huddle in Settings, then try again.", people.value.error)
        errors.discoveryReady()
        assertNull(people.value.error)
    }

    @Test
    fun `a peer failure requires a matching validated profile rather than a successful scan`() {
        val people = MutableStateFlow(NearbyPeopleState())
        val errors = NearbyDiscoveryErrors(people)
        errors.record(NearbyTransportEvent.Failure("Bluetooth connection failed.", "failed-peer"))
        errors.discoveryReady()
        errors.peerReady("different-peer")
        assertEquals("Bluetooth connection failed.", people.value.error)
        errors.peerReady("failed-peer")
        assertNull(people.value.error)
    }

    @Test
    fun `native readiness never clears a newer unrelated operation failure even with equal text`() {
        val people = MutableStateFlow(NearbyPeopleState())
        val errors = NearbyDiscoveryErrors(people)
        errors.record(NearbyTransportEvent.Failure("A save failed."))
        errors.supersede()
        errors.discoveryReady()
        assertEquals("A save failed.", people.value.error)
        errors.record(NearbyTransportEvent.Failure("Bluetooth is off."))
        people.value = people.value.copy(error = "The canvas could not be saved.")
        errors.discoveryReady()
        assertEquals("The canvas could not be saved.", people.value.error)
    }
}
