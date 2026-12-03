package com.kotlinfoundation.koko.presentation.screens.huddle

import com.kotlinfoundation.koko.domain.model.nearby.NearbyPeopleState

/** Discovery is a radio activity, independent of whether profiles have already been found or invited. */
internal enum class NearbyDiscoveryStatus { HIDDEN, SEARCHING, PAUSED }

/** A failed start must never keep an apparent searching animation alive. */
internal fun NearbyPeopleState.discoveryStatus(): NearbyDiscoveryStatus =
    when {
        !isSupported || isLoadingProfile || profile == null -> NearbyDiscoveryStatus.HIDDEN
        isDiscovering -> NearbyDiscoveryStatus.SEARCHING
        isRestartingDiscovery || error != null -> NearbyDiscoveryStatus.HIDDEN
        else -> NearbyDiscoveryStatus.PAUSED
    }
