package com.kotlinfoundation.koko.data.source.nearby

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/** Hosting transfer messages remain separate from public profiles and ordinary canvas snapshots. */
@Serializable
sealed interface HostHandoffMessage : NearbyMessage {
    val proposalId: String
    val activityId: String
}

@Serializable
data class HostHandoffMemberResponse(
    @SerialName("profile_id") val profileId: String,
    @SerialName("name") val name: String,
)

@Serializable
@SerialName("handoff_offer")
data class HostHandoffOffer(
    @SerialName("proposal_id") override val proposalId: String,
    @SerialName("activity_id") override val activityId: String,
    @SerialName("target_activity_id") val targetActivityId: String,
    @SerialName("successor_id") val successorId: String,
    @SerialName("commit_hash") val commitHash: String,
) : HostHandoffMessage

@Serializable
@SerialName("handoff_answer")
data class HostHandoffAnswer(
    @SerialName("proposal_id") override val proposalId: String,
    @SerialName("activity_id") override val activityId: String,
    @SerialName("accepted") val accepted: Boolean,
) : HostHandoffMessage

@Serializable
@SerialName("handoff_prepare")
data class HostHandoffPrepare(
    @SerialName("proposal_id") override val proposalId: String,
    @SerialName("activity_id") override val activityId: String,
    @SerialName("target_activity_id") val targetActivityId: String,
    @SerialName("successor_id") val successorId: String,
    @SerialName("commit_hash") val commitHash: String,
    @SerialName("members") val members: List<HostHandoffMemberResponse>,
    @SerialName("proof") val proof: String = "",
    @SerialName("successor_proofs") val successorProofs: Map<String, String> = emptyMap(),
) : HostHandoffMessage {
    override fun toString(): String = "HostHandoffPrepare(proposalId=$proposalId, credentials=<redacted>)"
}

@Serializable
@SerialName("handoff_quiesced")
data class HostHandoffQuiesced(
    @SerialName("proposal_id") override val proposalId: String,
    @SerialName("activity_id") override val activityId: String,
) : HostHandoffMessage

@Serializable
@SerialName("handoff_join")
data class HostHandoffJoin(
    @SerialName("proposal_id") override val proposalId: String,
    @SerialName("activity_id") override val activityId: String,
    @SerialName("proof") val proof: String,
) : HostHandoffMessage {
    override fun toString(): String = "HostHandoffJoin(proposalId=$proposalId, proof=<redacted>)"
}

@Serializable
@SerialName("handoff_grant")
data class HostHandoffGrant(
    @SerialName("proposal_id") override val proposalId: String,
    @SerialName("activity_id") override val activityId: String,
    @SerialName("credential") val credential: String,
) : HostHandoffMessage {
    override fun toString(): String = "HostHandoffGrant(proposalId=$proposalId, credential=<redacted>)"
}

@Serializable
@SerialName("handoff_grant_ack")
data class HostHandoffGrantAck(
    @SerialName("proposal_id") override val proposalId: String,
    @SerialName("activity_id") override val activityId: String,
) : HostHandoffMessage

@Serializable
@SerialName("handoff_seal")
data class HostHandoffSeal(
    @SerialName("proposal_id") override val proposalId: String,
    @SerialName("activity_id") override val activityId: String,
    @SerialName("revision") val revision: Long,
    @SerialName("generation") val generation: Long,
    @SerialName("snapshot_hash") val snapshotHash: String,
) : HostHandoffMessage

@Serializable
@SerialName("handoff_document_part")
data class HostHandoffDocumentPart(
    @SerialName("proposal_id") override val proposalId: String,
    @SerialName("activity_id") override val activityId: String,
    @SerialName("index") val index: Int,
    @SerialName("total") val total: Int,
    @SerialName("snapshot_hash") val snapshotHash: String,
    @SerialName("data") val data: String,
) : HostHandoffMessage {
    override fun toString(): String = "HostHandoffDocumentPart(proposalId=$proposalId, index=$index, total=$total)"
}

@Serializable
@SerialName("handoff_final_ready")
data class HostHandoffFinalReady(
    @SerialName("proposal_id") override val proposalId: String,
    @SerialName("activity_id") override val activityId: String,
    @SerialName("snapshot_hash") val snapshotHash: String,
) : HostHandoffMessage

@Serializable
@SerialName("handoff_prepared")
data class HostHandoffPrepared(
    @SerialName("proposal_id") override val proposalId: String,
    @SerialName("activity_id") override val activityId: String,
) : HostHandoffMessage

@Serializable
@SerialName("handoff_commit")
data class HostHandoffCommit(
    @SerialName("proposal_id") override val proposalId: String,
    @SerialName("activity_id") override val activityId: String,
    @SerialName("commit_token") val commitToken: String,
) : HostHandoffMessage {
    override fun toString(): String = "HostHandoffCommit(proposalId=$proposalId, commitToken=<redacted>)"
}

@Serializable
@SerialName("handoff_promoted")
data class HostHandoffPromoted(
    @SerialName("proposal_id") override val proposalId: String,
    @SerialName("activity_id") override val activityId: String,
    @SerialName("commit_token") val commitToken: String,
) : HostHandoffMessage {
    override fun toString(): String = "HostHandoffPromoted(proposalId=$proposalId, commitToken=<redacted>)"
}

@Serializable
@SerialName("handoff_complete")
data class HostHandoffComplete(
    @SerialName("proposal_id") override val proposalId: String,
    @SerialName("activity_id") override val activityId: String,
) : HostHandoffMessage

@Serializable
@SerialName("handoff_notice")
data class HostHandoffNotice(
    @SerialName("proposal_id") override val proposalId: String,
    @SerialName("activity_id") override val activityId: String,
    @SerialName("commit_token") val commitToken: String,
) : HostHandoffMessage {
    override fun toString(): String = "HostHandoffNotice(proposalId=$proposalId, commitToken=<redacted>)"
}

@Serializable
@SerialName("handoff_query")
data class HostHandoffQuery(
    @SerialName("proposal_id") override val proposalId: String,
    @SerialName("activity_id") override val activityId: String,
    @SerialName("credential") val credential: String,
) : HostHandoffMessage {
    override fun toString(): String = "HostHandoffQuery(proposalId=$proposalId, credential=<redacted>)"
}

@Serializable
@SerialName("handoff_abort")
data class HostHandoffAbort(
    @SerialName("proposal_id") override val proposalId: String,
    @SerialName("activity_id") override val activityId: String,
    @SerialName("message") val message: String,
) : HostHandoffMessage
