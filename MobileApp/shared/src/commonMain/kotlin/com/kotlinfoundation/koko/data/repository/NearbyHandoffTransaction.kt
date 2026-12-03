package com.kotlinfoundation.koko.data.repository

import com.kotlinfoundation.koko.data.source.nearby.HostHandoffMemberResponse
import com.kotlinfoundation.koko.data.source.nearby.HostHandoffOffer
import com.kotlinfoundation.koko.data.source.nearby.HostHandoffPrepare
import com.kotlinfoundation.koko.data.source.nearby.HostHandoffSeal
import com.kotlinfoundation.koko.data.source.nearby.NearbyHostedActivity
import com.kotlinfoundation.koko.domain.model.PeerProfile
import com.kotlinfoundation.koko.domain.model.canvas.CanvasDocument
import com.kotlinfoundation.koko.domain.model.drawing.DrawingRoomState
import com.kotlinfoundation.koko.domain.model.drawing.Participant
import com.kotlinfoundation.koko.domain.model.drawing.requireValidDrawingId
import com.kotlinfoundation.koko.domain.model.nearby.NearbyHostHandoffStage
import com.kotlinfoundation.koko.domain.model.nearby.NearbyHostHandoffState
import com.kotlinfoundation.koko.domain.model.nearby.NearbyLimits

/** Frozen transaction identity; new transport endpoints never replace its authenticated bindings. */
internal data class HandoffDescriptor(
    val proposalId: String,
    val activityId: String,
    val targetActivityId: String,
    val sourceId: String,
    val successorId: String,
    val commitHash: String,
) {
    init {
        listOf(proposalId, activityId, targetActivityId, sourceId, successorId).forEach(::requireValidDrawingId)
        require(activityId != targetActivityId && sourceId != successorId) { "Invalid hosting transfer identity." }
        requireHandoffHash(commitHash)
    }

    fun offer() = HostHandoffOffer(proposalId, activityId, targetActivityId, successorId, commitHash)
}

/** Only the repository owns role replacement; the coordinator never creates competing live authorities. */
internal class NearbyHandoffBinding(
    val profile: () -> PeerProfile,
    val hosted: () -> NearbyHostedActivity?,
    val client: () -> NearbyClientActivity?,
    val room: () -> DrawingRoomState,
    val promote: suspend (HandoffPromotion) -> Unit,
    val rebind: suspend (HandoffRebind) -> Unit,
    val finishSource: suspend () -> Unit,
    val withdrawSuccessorPeer: suspend (String, String) -> Unit,
    val changed: () -> Unit,
    val showError: (String) -> Unit,
)

internal data class HandoffPromotion(
    val activityId: String,
    val document: CanvasDocument,
    val members: Map<String, PeerProfile>,
    val credentials: Map<String, String>,
) {
    override fun toString(): String = "HandoffPromotion(activityId=$activityId, credentials=<redacted>)"
}

internal data class HandoffRebind(
    val activityId: String,
    val hostProfileId: String,
    val endpoint: String,
    val credential: String,
) {
    override fun toString(): String = "HandoffRebind(activityId=$activityId, credential=<redacted>)"
}

internal class HandoffSource(
    val descriptor: HandoffDescriptor,
    val members: Map<String, PeerProfile>,
    val successorEndpoint: String,
    val proofs: Map<String, String>,
    val commitToken: String,
) {
    var accepted = false
    val quiesced = mutableSetOf<String>()
    val finalReady = mutableSetOf<String>()
    var seal: HostHandoffSeal? = null
    var prepared = false
    var isPreparing = false
    var commitDecided = false
    var commitFenced = false
    var encodedDocument: ByteArray? = null

    val allQuiesced: Boolean get() = quiesced.containsAll(members.keys)
    val allFinalReady: Boolean get() = finalReady.containsAll(members.keys)

    val projection: NearbyHostHandoffState
        get() =
            NearbyHostHandoffState(
                descriptor.proposalId,
                descriptor.activityId,
                descriptor.targetActivityId,
                descriptor.sourceId,
                descriptor.successorId,
                when {
                    commitDecided -> NearbyHostHandoffStage.COMMITTING
                    prepared && allFinalReady -> NearbyHostHandoffStage.READY
                    seal != null -> NearbyHostHandoffStage.PREPARING
                    accepted -> NearbyHostHandoffStage.QUIESCING
                    else -> NearbyHostHandoffStage.OFFERED
                },
                isSourceHost = true,
                isSuccessor = false,
                needsCommit = prepared && allFinalReady && !commitDecided,
            )
}

internal class HandoffGuest(
    val descriptor: HandoffDescriptor,
    val sourceEndpoint: String,
    val selfId: String,
) {
    var accepted = false
    var members: Map<String, Participant> = emptyMap()
    var proof = ""
    val successorProofs = mutableMapOf<String, String>()
    val grants = linkedMapOf<String, HandoffGrant>()
    val withdrawn = mutableSetOf<String>()
    var successorEndpoint: String? = null
    var credential = ""
    var joinSent = false
    var quiesced = false
    var finalReady = false
    var seal: HostHandoffSeal? = null
    var sealedCheckpoint: CanvasDocument? = null
    var stagedDocument: CanvasDocument? = null
    var preparedSent = false
    var committed = false
    var commitToken = ""
    var promoted = false
    var completed = false
    var documentParts: HandoffDocumentParts? = null
    var preparingDocument = false
    var error: String? = null

    val isSuccessor: Boolean get() = descriptor.successorId == selfId
    val hasGrants: Boolean get() = members.keys.filterNot { it == selfId }.all { grants[it]?.acknowledged == true }

    fun acceptPrepare(message: HostHandoffPrepare) {
        require(message.targetActivityId == descriptor.targetActivityId && message.successorId == descriptor.successorId)
        require(message.commitHash == descriptor.commitHash)
        val roster = message.members
        require(roster.size in 1 until NearbyLimits.MAX_PARTICIPANTS && roster.map { it.profileId }.distinct().size == roster.size)
        require(roster.any { it.profileId == selfId } && roster.any { it.profileId == descriptor.successorId })
        require(roster.none { it.profileId == descriptor.sourceId })
        val people = roster.associate { it.profileId to Participant(it.profileId, it.name) }
        if (members.isNotEmpty()) {
            require(members == people && proof == message.proof && successorProofs == message.successorProofs)
            return
        }
        if (isSuccessor) {
            require(message.proof.isEmpty() && message.successorProofs.keys == people.keys - selfId)
            message.successorProofs.values.forEach(::requireHandoffCredential)
        } else {
            requireHandoffCredential(message.proof)
            require(message.successorProofs.isEmpty())
        }
        members = people
        proof = message.proof
        successorProofs.putAll(message.successorProofs)
    }

    fun projection(sealMatches: Boolean): NearbyHostHandoffState =
        NearbyHostHandoffState(
            descriptor.proposalId,
            descriptor.activityId,
            descriptor.targetActivityId,
            descriptor.sourceId,
            descriptor.successorId,
            when {
                committed -> NearbyHostHandoffStage.COMMITTING
                members.isEmpty() && !accepted -> NearbyHostHandoffStage.OFFERED
                !quiesced && members.isNotEmpty() -> NearbyHostHandoffStage.QUIESCING
                sealMatches -> NearbyHostHandoffStage.READY
                else -> NearbyHostHandoffStage.PREPARING
            },
            isSourceHost = false,
            isSuccessor = isSuccessor,
            needsQuiesce = members.isNotEmpty() && (!quiesced || (sealMatches && !finalReady)),
            error = error,
        )
}

internal data class HandoffGrant(
    val endpoint: String,
    val profile: PeerProfile,
    val credential: String,
    val acknowledged: Boolean = false,
) {
    override fun toString(): String = "HandoffGrant(endpoint=$endpoint, credential=<redacted>)"
}

internal fun requireHandoffCredential(value: String) {
    require(value.length == HANDOFF_CREDENTIAL_LENGTH && value.all { it in '0'..'9' || it in 'a'..'f' }) {
        "Invalid hosting transfer credential."
    }
}

internal fun requireHandoffHash(value: String) {
    require(value.length == HANDOFF_HASH_LENGTH && value.all { it in '0'..'9' || it in 'a'..'f' }) {
        "Invalid hosting transfer digest."
    }
}

internal fun Map<String, PeerProfile>.asHandoffMembers(): List<HostHandoffMemberResponse> =
    values.map { HostHandoffMemberResponse(it.id, it.displayName) }

private const val HANDOFF_CREDENTIAL_LENGTH = 32
private const val HANDOFF_HASH_LENGTH = 64
