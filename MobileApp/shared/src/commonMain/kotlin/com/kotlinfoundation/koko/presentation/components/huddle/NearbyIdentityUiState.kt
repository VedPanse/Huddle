package com.kotlinfoundation.koko.presentation.components.huddle

import com.kotlinfoundation.koko.domain.model.PeerProfile
import com.kotlinfoundation.koko.domain.model.nearby.NearbyInvitationStatus

/** A retained chosen identity can be removed even when it no longer has a nearby endpoint. */
internal data class NearbyIdentityUiState(
    val profile: PeerProfile,
    val endpointId: String?,
    val selected: Boolean,
    val joined: Boolean,
    val status: NearbyInvitationStatus?,
) {
    val pending: Boolean get() = status == NearbyInvitationStatus.SENDING || status == NearbyInvitationStatus.INVITED
    val canRetry: Boolean get() = status != null && !pending && status != NearbyInvitationStatus.JOINED
}
