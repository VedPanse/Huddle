package com.kotlinfoundation.koko.domain.model.nearby

import com.kotlinfoundation.koko.domain.model.PeerProfile

/** Admission to a studio precedes the host's explicit choice of a shared canvas. */
enum class NearbyActivityPhase { WAITING, CANVAS }

/** A host's intended group is distinct from the activity's admitted participants. */
enum class NearbyInvitationStatus { SENDING, INVITED, JOINED, DECLINED, EXPIRED, FAILED, LEFT, UNAVAILABLE }

data class NearbyInvitee(
    val profile: PeerProfile,
    val status: NearbyInvitationStatus,
)

/** Public presentation of the current native activity; credentials and endpoint authority stay private. */
data class NearbyActivityState(
    val id: String,
    val hostProfileId: String,
    val phase: NearbyActivityPhase,
    val invitees: List<NearbyInvitee> = emptyList(),
)
