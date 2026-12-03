package com.kotlinfoundation.koko.data.source.nearby

import com.kotlinfoundation.koko.data.source.remote.request.drawing.DrawingStrokeRequest
import com.kotlinfoundation.koko.data.source.remote.response.drawing.ServerMessageResponse
import com.kotlinfoundation.koko.domain.model.OrbColor
import com.kotlinfoundation.koko.domain.model.PeerProfile
import com.kotlinfoundation.koko.domain.model.nearby.NearbyActivityPhase
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/** Wire DTOs deliberately keep serialization out of public profile and drawing domain models. */
@Serializable
sealed interface NearbyMessage

@Serializable
@SerialName("public_profile")
data class PublicProfileResponse(
    @SerialName("profile") val profile: PeerProfileResponse,
) : NearbyMessage

@Serializable
data class PeerProfileResponse(
    @SerialName("id") val id: String,
    @SerialName("display_name") val displayName: String,
    @SerialName("photo_bytes") val photoBytes: List<Byte>,
    @SerialName("orb_color") val orbColor: String = OrbColor.EMERALD.id,
) {
    fun asDomain(): PeerProfile = PeerProfile(id, displayName, photoBytes.toList(), OrbColor.fromId(orbColor))
}

internal fun PeerProfile.asResponse(): PeerProfileResponse = PeerProfileResponse(id, displayName, photoBytes, orbColor.id)

@Serializable
@SerialName("activity_invite")
data class ActivityInviteRequest(
    @SerialName("id") val id: String,
    @SerialName("activity_id") val activityId: String,
) : NearbyMessage

@Serializable
@SerialName("activity_answer")
data class ActivityAnswerRequest(
    @SerialName("id") val id: String,
    @SerialName("accepted") val accepted: Boolean,
    @SerialName("reason") val reason: String? = null,
) : NearbyMessage

/** Acknowledges consent while the old and new voting groups are fenced; it carries no admission credential or document. */
@Serializable
@SerialName("activity_admission_pending")
data class ActivityAdmissionPendingResponse(
    @SerialName("activity_id") val activityId: String,
) : NearbyMessage

@Serializable
@SerialName("invite_cancelled")
data class InvitationCancelledResponse(
    @SerialName("id") val id: String,
) : NearbyMessage

@Serializable
@SerialName("activity_stroke")
data class ActivityStrokeRequest(
    @SerialName("activity_id") val activityId: String,
    @SerialName("generation") val generation: Long,
    @SerialName("stroke") val stroke: DrawingStrokeRequest,
) : NearbyMessage

@Serializable
@SerialName("host_update")
data class ActivityHostResponse(
    @SerialName("activity_id") val activityId: String,
    @SerialName("message") val message: ServerMessageResponse,
    @SerialName("resume_credential") val resumeCredential: String = "",
    @SerialName("phase") val phase: String? = null,
) : NearbyMessage {
    override fun toString(): String = "ActivityHostResponse(activityId=$activityId, message=$message, resumeCredential=<redacted>)"
}

@Serializable
@SerialName("activity_resume")
data class ActivityResumeRequest(
    @SerialName("activity_id") val activityId: String,
    @SerialName("resume_credential") val resumeCredential: String,
) : NearbyMessage {
    override fun toString(): String = "ActivityResumeRequest(activityId=$activityId, resumeCredential=<redacted>)"
}

@Serializable
@SerialName("activity_leave")
data class ActivityLeaveRequest(
    @SerialName("activity_id") val activityId: String,
) : NearbyMessage

@Serializable
@SerialName("activity_ended")
data class ActivityEndedResponse(
    @SerialName("activity_id") val activityId: String,
) : NearbyMessage

/** A phase change is accepted only from the activity's credentialed host endpoint. */
@Serializable
@SerialName("activity_phase")
data class ActivityPhaseResponse(
    @SerialName("activity_id") val activityId: String,
    @SerialName("phase") val phase: String,
) : NearbyMessage

internal fun NearbyActivityPhase.asWireValue(): String =
    when (this) {
        NearbyActivityPhase.WAITING -> "waiting"
        NearbyActivityPhase.CANVAS -> "canvas"
    }

internal fun String.asActivityPhase(): NearbyActivityPhase =
    when (this) {
        "waiting" -> NearbyActivityPhase.WAITING
        "canvas" -> NearbyActivityPhase.CANVAS
        else -> error("Unsupported activity phase.")
    }
