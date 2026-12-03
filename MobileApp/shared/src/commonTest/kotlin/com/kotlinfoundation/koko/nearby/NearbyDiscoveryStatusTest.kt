package com.kotlinfoundation.koko.nearby

import com.kotlinfoundation.koko.domain.model.PeerProfile
import com.kotlinfoundation.koko.domain.model.nearby.NearbyPeopleState
import com.kotlinfoundation.koko.presentation.screens.huddle.NearbyDiscoveryStatus
import com.kotlinfoundation.koko.presentation.screens.huddle.discoveryStatus
import kotlin.test.Test
import kotlin.test.assertEquals

class NearbyDiscoveryStatusTest {
    private val ready = NearbyPeopleState(profile = PeerProfile("local", "You"), isLoadingProfile = false)

    @Test
    fun `only actual radio state determines searching and notices own failure feedback`() {
        assertEquals(NearbyDiscoveryStatus.PAUSED, ready.discoveryStatus())
        assertEquals(NearbyDiscoveryStatus.SEARCHING, ready.copy(isDiscovering = true).discoveryStatus())
        val failed = ready.copy(isDiscovering = true, error = "Invitation failed")
        assertEquals(NearbyDiscoveryStatus.SEARCHING, failed.discoveryStatus())
        assertEquals(NearbyDiscoveryStatus.HIDDEN, failed.copy(isDiscovering = false).discoveryStatus())
        assertEquals(NearbyDiscoveryStatus.HIDDEN, ready.copy(isRestartingDiscovery = true).discoveryStatus())
    }

    @Test
    fun `unsupported devices and incomplete identity never claim that nearby discovery is active`() {
        val scanning = ready.copy(isDiscovering = true)
        assertEquals(NearbyDiscoveryStatus.HIDDEN, scanning.copy(isSupported = false).discoveryStatus())
        assertEquals(NearbyDiscoveryStatus.HIDDEN, scanning.copy(profile = null).discoveryStatus())
        assertEquals(NearbyDiscoveryStatus.HIDDEN, scanning.copy(isLoadingProfile = true).discoveryStatus())
    }
}
