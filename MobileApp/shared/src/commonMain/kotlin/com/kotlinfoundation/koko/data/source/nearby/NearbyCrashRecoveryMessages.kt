package com.kotlinfoundation.koko.data.source.nearby

import kotlinx.serialization.EncodeDefault
import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/** Private recovery control over already-admitted process-local channels; public discovery is insufficient. */
@Serializable
sealed interface NearbyCrashRecoveryMessage : NearbyMessage {
    val groupId: String
}

@Serializable
@SerialName("recovery_bootstrap")
data class RecoveryBootstrap(
    @SerialName("group_id") override val groupId: String,
    @SerialName("activity_id") val activityId: String,
    @SerialName("configuration") val configuration: String,
    @SerialName("configuration_sha256") val configurationSha256: String,
    @SerialName("incoming_proofs") val incomingProofs: Map<String, String>,
    @SerialName("outgoing_proofs") val outgoingProofs: Map<String, String>,
    @SerialName("value_sha256") val valueSha256: String,
    @SerialName("value_bytes") val valueBytes: Int,
    @SerialName("reauthorize") val reauthorize: Boolean = false,
) : NearbyCrashRecoveryMessage {
    override fun toString(): String = "RecoveryBootstrap(groupId=$groupId, proofs=<redacted>)"
}

@Serializable
@SerialName("recovery_hello")
data class RecoveryHello(
    @SerialName("group_id") override val groupId: String,
    @SerialName("proof") val proof: String,
) : NearbyCrashRecoveryMessage {
    override fun toString(): String = "RecoveryHello(groupId=$groupId, proof=<redacted>)"
}

@Serializable
@SerialName("recovery_hello_ack")
data class RecoveryHelloAck(
    @SerialName("group_id") override val groupId: String,
    @SerialName("proof") val proof: String,
) : NearbyCrashRecoveryMessage {
    override fun toString(): String = "RecoveryHelloAck(groupId=$groupId, proof=<redacted>)"
}

@Serializable
@SerialName("recovery_prepared")
data class RecoveryPrepared(
    @SerialName("group_id") override val groupId: String,
    @SerialName("value_sha256") val valueSha256: String,
) : NearbyCrashRecoveryMessage

@Serializable
@SerialName("recovery_arm")
data class RecoveryArm(
    @SerialName("group_id") override val groupId: String,
    @SerialName("value_sha256") val valueSha256: String,
    @SerialName("voters") val voters: List<String>,
    @SerialName("parent_terminal_sha256") val parentTerminalSha256: String? = null,
    @SerialName("parent_voters") val parentVoters: List<String> = emptyList(),
) : NearbyCrashRecoveryMessage

@Serializable
@SerialName("recovery_prepare")
data class RecoveryPrepare(
    @SerialName("group_id") override val groupId: String,
    @SerialName("request_id") val requestId: String,
    @SerialName("round") val round: Long,
    @SerialName("candidate_id") val candidateId: String,
) : NearbyCrashRecoveryMessage

@Serializable
@SerialName("recovery_promise")
data class RecoveryPromise(
    @SerialName("group_id") override val groupId: String,
    @SerialName("request_id") val requestId: String,
    @SerialName("round") val round: Long,
    @SerialName("candidate_id") val candidateId: String,
    @SerialName("accepted_round") val acceptedRound: Long,
    @SerialName("accepted_candidate_id") val acceptedCandidateId: String,
    @SerialName("sequence") val sequence: Long,
    @SerialName("value_sha256") val valueSha256: String,
) : NearbyCrashRecoveryMessage

@Serializable
@SerialName("recovery_fetch")
data class RecoveryFetch(
    @SerialName("group_id") override val groupId: String,
    @SerialName("request_id") val requestId: String,
    @SerialName("value_sha256") val valueSha256: String,
) : NearbyCrashRecoveryMessage

@Serializable
@OptIn(ExperimentalSerializationApi::class)
@SerialName("recovery_propose")
data class RecoveryPropose(
    @SerialName("group_id") override val groupId: String,
    @SerialName("request_id") val requestId: String,
    @SerialName("round") val round: Long,
    @SerialName("candidate_id") val candidateId: String,
    @SerialName("sequence") val sequence: Long,
    @SerialName("activity_id") val activityId: String,
    @SerialName("previous_sha256") val previousSha256: String,
    @SerialName("value_sha256") val valueSha256: String,
    @SerialName("metadata") val metadata: String,
    @SerialName("deleted") val deleted: List<String>,
    @SerialName("payload_sha256") val payloadSha256: String,
    @SerialName("payload_bytes") val payloadBytes: Int,
    @SerialName("adoption") val adoption: Boolean,
    @EncodeDefault(EncodeDefault.Mode.NEVER)
    @SerialName("previous_voters") val previousVoters: List<String> = emptyList(),
) : NearbyCrashRecoveryMessage

@Serializable
@SerialName("recovery_part")
data class RecoveryPart(
    @SerialName("group_id") override val groupId: String,
    @SerialName("request_id") val requestId: String,
    @SerialName("index") val index: Int,
    @SerialName("total") val total: Int,
    @SerialName("sha256") val sha256: String,
    @SerialName("data") val data: String,
) : NearbyCrashRecoveryMessage {
    override fun toString(): String = "RecoveryPart(groupId=$groupId, requestId=$requestId, index=$index, total=$total)"
}

@Serializable
@SerialName("recovery_accepted")
data class RecoveryAccepted(
    @SerialName("group_id") override val groupId: String,
    @SerialName("request_id") val requestId: String,
    @SerialName("round") val round: Long,
    @SerialName("candidate_id") val candidateId: String,
    @SerialName("sequence") val sequence: Long,
    @SerialName("value_sha256") val valueSha256: String,
) : NearbyCrashRecoveryMessage

@Serializable
@SerialName("recovery_commit")
data class RecoveryCommit(
    @SerialName("group_id") override val groupId: String,
    @SerialName("round") val round: Long,
    @SerialName("candidate_id") val candidateId: String,
    @SerialName("sequence") val sequence: Long,
    @SerialName("value_sha256") val valueSha256: String,
    @SerialName("voters") val voters: List<String>,
) : NearbyCrashRecoveryMessage

@Serializable
@SerialName("recovery_heartbeat")
data class RecoveryHeartbeat(
    @SerialName("group_id") override val groupId: String,
    @SerialName("round") val round: Long,
    @SerialName("candidate_id") val candidateId: String,
    @SerialName("sequence") val sequence: Long,
    @SerialName("value_sha256") val valueSha256: String,
    @SerialName("response") val response: Boolean = false,
) : NearbyCrashRecoveryMessage

@Serializable
@SerialName("recovery_grant")
data class RecoveryGrant(
    @SerialName("group_id") override val groupId: String,
    @SerialName("activity_id") val activityId: String,
    @SerialName("round") val round: Long,
    @SerialName("candidate_id") val candidateId: String,
    @SerialName("credential") val credential: String,
    @SerialName("sequence") val sequence: Long = 0,
) : NearbyCrashRecoveryMessage {
    override fun toString(): String = "RecoveryGrant(groupId=$groupId, credential=<redacted>)"
}

@Serializable
@SerialName("recovery_grant_ack")
data class RecoveryGrantAck(
    @SerialName("group_id") override val groupId: String,
    @SerialName("activity_id") val activityId: String,
    @SerialName("round") val round: Long,
    @SerialName("candidate_id") val candidateId: String,
) : NearbyCrashRecoveryMessage

@Serializable
@SerialName("recovery_read_request")
data class RecoveryReadRequest(
    @SerialName("group_id") override val groupId: String,
    @SerialName("request_id") val requestId: String,
) : NearbyCrashRecoveryMessage

@Serializable
@SerialName("recovery_read_grant")
data class RecoveryReadGrant(
    @SerialName("group_id") override val groupId: String,
    @SerialName("request_id") val requestId: String,
    @SerialName("round") val round: Long,
    @SerialName("candidate_id") val candidateId: String,
    @SerialName("sequence") val sequence: Long,
    @SerialName("value_sha256") val valueSha256: String,
    @SerialName("voters") val voters: List<String>,
) : NearbyCrashRecoveryMessage

/** A learned parent decision, reconstructed against the already-prepared child document rather than copying it inline. */
@Serializable
@SerialName("recovery_parent_decision")
data class RecoveryParentDecision(
    @SerialName("group_id") override val groupId: String,
    @SerialName("parent_configuration") val parentConfiguration: String,
    @SerialName("parent_configuration_sha256") val parentConfigurationSha256: String,
    @SerialName("parent_metadata") val parentMetadata: String,
    @SerialName("parent_value_sha256") val parentValueSha256: String,
    @SerialName("round") val round: Long,
    @SerialName("candidate_id") val candidateId: String,
    @SerialName("sequence") val sequence: Long,
    @SerialName("voters") val voters: List<String>,
) : NearbyCrashRecoveryMessage

@Serializable
@SerialName("recovery_rejected")
data class RecoveryRejected(
    @SerialName("group_id") override val groupId: String,
    @SerialName("request_id") val requestId: String,
    @SerialName("round") val round: Long,
    @SerialName("candidate_id") val candidateId: String,
    @SerialName("message") val message: String,
) : NearbyCrashRecoveryMessage
