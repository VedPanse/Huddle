package com.kotlinfoundation.koko.data.repository

import com.kotlinfoundation.koko.domain.model.CanvasAssetLimits
import com.kotlinfoundation.koko.domain.model.CanvasHuddleAncestor
import com.kotlinfoundation.koko.domain.model.CanvasHuddleLineageLimits
import com.kotlinfoundation.koko.domain.model.canvas.CanvasDocument
import com.kotlinfoundation.koko.domain.model.drawing.Participant
import com.kotlinfoundation.koko.domain.model.drawing.requireValidDrawingId
import com.kotlinfoundation.koko.domain.model.nearby.NearbyLimits

/** Immutable public voting group. Connectivity never shrinks its quorum. */
internal data class NearbyCrashRecoveryConfiguration(
    val groupId: String,
    val initialActivityId: String,
    val members: List<Participant>,
    val parentGroupId: String? = null,
    val parentValueSha256: String? = null,
) {
    init {
        listOf(groupId, initialActivityId).forEach(::requireValidDrawingId)
        require(members.size in 1..NearbyLimits.MAX_PARTICIPANTS && members.map { it.id }.distinct().size == members.size)
        require((parentGroupId == null) == (parentValueSha256 == null))
        parentGroupId?.let(::requireValidDrawingId)
        parentValueSha256?.let(::requireRecoveryHash)
    }

    val profileIds: Set<String> get() = members.map { it.id }.toSet()
    val quorum: Int get() = members.size / 2 + 1

    fun hasQuorum(voters: Collection<String>): Boolean = voters.toSet().intersect(profileIds).size >= quorum
}

/** Every accepted value is complete; compact deltas are only a bounded transport optimization. */
internal data class NearbyCrashRecoveryValue(
    val document: CanvasDocument,
    val leaderProfileId: String,
    val operationId: String,
    val actorId: String,
    val ancestors: List<CanvasHuddleAncestor> = emptyList(),
    val terminal: NearbyCrashRecoveryTerminal? = null,
    val documentHostProfileId: String = leaderProfileId,
    val sources: List<NearbyRecoverySourcePatch> = emptyList(),
) {
    init {
        listOf(leaderProfileId, operationId, actorId, documentHostProfileId).forEach(::requireValidDrawingId)
        require(ancestors.size <= CanvasHuddleLineageLimits.MAX_ANCESTORS)
        require(ancestors.map { it.documentId }.distinct().size == ancestors.size)
        require(ancestors.none { it.documentId == document.id })
        require(sources.size <= ancestors.size)
    }
}

/** A roster transition closes the old group before a fresh group's quorum can become authoritative. */
internal data class NearbyCrashRecoveryTerminal(
    val kind: NearbyCrashRecoveryTerminalKind,
    val configuration: NearbyCrashRecoveryConfiguration? = null,
    val leaderProfileId: String? = null,
    val configurationValueSha256: String? = null,
) {
    init {
        require((kind == NearbyCrashRecoveryTerminalKind.RECONFIGURE) == (configuration != null))
        require((configuration == null) == (leaderProfileId == null))
        require((configuration == null) == (configurationValueSha256 == null))
        if (configuration != null) require(leaderProfileId in configuration.profileIds)
        configurationValueSha256?.let(::requireRecoveryHash)
    }
}

internal enum class NearbyCrashRecoveryTerminalKind { RECONFIGURE, ENDED, HANDOFF }

internal fun requireRecoveryHash(value: String) {
    require(
        value.length == CanvasAssetLimits.SHA256_HEX_LENGTH &&
            value.all {
                it in '0'..'9' || it in 'a'..'f'
            },
    ) { "Invalid recovery digest." }
}
