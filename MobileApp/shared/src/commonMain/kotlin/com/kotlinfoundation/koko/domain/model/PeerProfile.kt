package com.kotlinfoundation.koko.domain.model

import com.kotlinfoundation.koko.domain.model.drawing.Participant
import com.kotlinfoundation.koko.domain.model.nearby.requireSafeProfileThumbnail

/** Public nearby identity. The JPEG is a small, dimension-checked thumbnail, never a full photo. */
data class PeerProfile(
    val id: String,
    val displayName: String,
    val photoBytes: List<Byte> = emptyList(),
    val orbColor: OrbColor = OrbColor.EMERALD,
) {
    init {
        Participant(id, displayName)
        require(displayName == displayName.trim()) { "A profile name cannot begin or end with whitespace." }
        requireSafeProfileThumbnail(photoBytes)
    }
}
