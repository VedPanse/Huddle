package com.kotlinfoundation.koko.data.source.local.entity

import androidx.room3.ColumnInfo
import androidx.room3.Entity
import androidx.room3.PrimaryKey
import com.kotlinfoundation.koko.domain.model.OrbColor
import com.kotlinfoundation.koko.domain.model.PeerProfile

/** One local row. A stable slot keeps profile edits from creating additional own identities. */
@Entity(tableName = "peer_profile")
data class PeerProfileEntity(
    @PrimaryKey @ColumnInfo("slot") val slot: Int = 0,
    @ColumnInfo("id") val id: String,
    @ColumnInfo("display_name") val displayName: String,
    // Keep photo-buffer identity equality and generated copy/hash behavior when Room rows are mapped to immutable models.
    @Suppress("ArrayInDataClass")
    @ColumnInfo("photo_bytes") val photoBytes: ByteArray = byteArrayOf(),
    @ColumnInfo(name = "orb_color", defaultValue = "'emerald'") val orbColor: String = OrbColor.EMERALD.id,
) {
    init {
        require(slot == 0) { "Only one own profile can be stored." }
    }
}

fun PeerProfileEntity.toModel(): PeerProfile = PeerProfile(id, displayName, photoBytes.toList(), OrbColor.fromId(orbColor))

fun PeerProfile.toEntity(): PeerProfileEntity =
    PeerProfileEntity(id = id, displayName = displayName, photoBytes = photoBytes.toByteArray(), orbColor = orbColor.id)
