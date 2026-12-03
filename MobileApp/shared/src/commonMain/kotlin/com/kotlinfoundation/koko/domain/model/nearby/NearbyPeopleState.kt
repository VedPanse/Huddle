package com.kotlinfoundation.koko.domain.model.nearby

import com.kotlinfoundation.koko.domain.model.PeerProfile

/** A public profile on an encrypted native channel, not an admitted drawing participant. */
data class NearbyPerson(
    val endpointId: String,
    val profile: PeerProfile,
)

/** A separate activity request that always needs the recipient's explicit acceptance. */
data class NearbyInvitation(
    val id: String,
    val from: NearbyPerson,
)

/** Foreground search intent remains active while permission or the radio is unavailable. */
enum class NearbyDiscoveryStatus { STOPPED, WAITING_PERMISSION, WAITING_RADIO, STARTING, READY, FAILED, RETRYING }

/** Profile/discovery state is independent of admission to a shared drawing activity. */
data class NearbyPeopleState(
    val profile: PeerProfile? = null,
    val people: List<NearbyPerson> = emptyList(),
    val isDiscovering: Boolean = false,
    val isRestartingDiscovery: Boolean = false,
    val canRestartDiscovery: Boolean = true,
    val isLoadingProfile: Boolean = true,
    val error: String? = null,
    val invitation: NearbyInvitation? = null,
    val isSupported: Boolean = true,
    val outgoingInvitations: Set<String> = emptySet(),
    val activity: NearbyActivityState? = null,
    val hostHandoff: NearbyHostHandoffState? = null,
    val discoveryStatus: NearbyDiscoveryStatus = NearbyDiscoveryStatus.STOPPED,
    val discoveryGeneration: Long = 0,
)

/** Bounds shared by native discovery, profile validation, framing, and room admission. */
object NearbyLimits {
    const val MAX_PHOTO_BYTES = 16 * 1024
    const val MAX_PHOTO_DIMENSION = 192
    const val MAX_PEOPLE = 16
    const val MAX_PARTICIPANTS = 8
}
