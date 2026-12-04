package com.kotlinfoundation.koko.data.source.nearby

import com.benasher44.uuid.uuid4
import com.kotlinfoundation.koko.data.source.remote.response.drawing.ParticipantsChangedResponse
import com.kotlinfoundation.koko.data.source.remote.response.drawing.asResponse
import com.kotlinfoundation.koko.domain.model.PeerProfile
import com.kotlinfoundation.koko.domain.model.drawing.DrawingBoard
import com.kotlinfoundation.koko.domain.model.drawing.DrawingRoomState
import com.kotlinfoundation.koko.domain.model.drawing.DrawingStroke
import com.kotlinfoundation.koko.domain.model.drawing.Participant
import com.kotlinfoundation.koko.domain.model.drawing.RoomConnectionStatus
import com.kotlinfoundation.koko.domain.model.drawing.requireValidDrawingId
import com.kotlinfoundation.koko.domain.model.nearby.NearbyActivityPhase
import com.kotlinfoundation.koko.domain.model.nearby.NearbyActivityState
import com.kotlinfoundation.koko.domain.model.nearby.NearbyInvitationStatus
import com.kotlinfoundation.koko.domain.model.nearby.NearbyInvitee
import com.kotlinfoundation.koko.domain.model.nearby.NearbyLimits

/** Host-only authority. Public connections never appear in this activity until explicit admission. */
internal class NearbyHostedActivity(
    private var owner: PeerProfile,
    val id: String = uuid4().toString(),
) {
    private val drawing = NearbyActivityDrawing(id) { participants }
    val studio = NearbyStudioRoster()
    val presentation: NearbyActivityState get() = NearbyActivityState(id, owner.id, studio.phase, studio.invitees)
    val board: DrawingBoard get() = drawing.board
    private val admitted = linkedMapOf<String, PeerProfile>()
    private val credentials = linkedMapOf<String, String>()
    private val logicalMembers = linkedMapOf<String, PeerProfile>()
    private val pendingHandoffResume = mutableSetOf<String>()
    val endpoints: Set<String> get() = admitted.keys.toSet()
    val hasGuests: Boolean get() = admitted.isNotEmpty()

    /** Disconnected admitted voters remain in the configuration until an explicit, quorum-fenced removal. */
    val admittedProfiles: List<PeerProfile> get() = listOf(owner) + logicalMembers.values

    internal fun resumeCredential(profileId: String): String? = credentials[profileId]

    val hasDisconnectedMembers: Boolean
        get() = pendingHandoffResume.isNotEmpty() || credentials.keys != admitted.values.map { it.id }.toSet()

    init {
        requireValidDrawingId(id)
    }

    fun admit(
        endpointId: String,
        profile: PeerProfile,
    ) {
        require(profile.id != owner.id) { "The host is already in this room." }
        require(admitted.none { it.key != endpointId && it.value.id == profile.id }) { "This person is already connected." }
        require(endpointId in admitted || admitted.size < NearbyLimits.MAX_PARTICIPANTS - 1) { "This room already has eight people." }
        if (profile.id !in credentials) {
            while (credentials.size >= NearbyLimits.MAX_PARTICIPANTS - 1) {
                val inactive =
                    credentials.keys.firstOrNull { id -> admitted.values.none { it.id == id } }
                        ?: error("This room already has eight people.")
                credentials.remove(inactive)
                logicalMembers.remove(inactive)
            }
            credentials[profile.id] = uuid4().toString().replace("-", "")
        }
        admitted[endpointId] = profile
        logicalMembers[profile.id] = profile
        studio.mark(profile.id, NearbyInvitationStatus.JOINED)
    }

    fun resume(
        endpointId: String,
        profile: PeerProfile,
        credential: String,
    ) {
        require(credential.length == RESUME_CREDENTIAL_LENGTH && credentials[profile.id] == credential) {
            "This person needs a new activity invitation."
        }
        admit(endpointId, profile)
        pendingHandoffResume -= profile.id
    }

    fun remove(
        endpointId: String,
        revoke: Boolean,
    ): Boolean {
        val removed = admitted.remove(endpointId) ?: return false
        if (revoke) credentials.remove(removed.id)
        if (revoke) logicalMembers.remove(removed.id)
        if (revoke) pendingHandoffResume -= removed.id
        studio.mark(removed.id, if (revoke) NearbyInvitationStatus.LEFT else NearbyInvitationStatus.UNAVAILABLE)
        return true
    }

    /** Revokes even a temporarily disconnected member's retained resume credential. */
    fun withdraw(profileId: String): String? {
        val endpoint = admitted.entries.firstOrNull { it.value.id == profileId }?.key
        endpoint?.let { admitted.remove(it) }
        credentials.remove(profileId)
        logicalMembers.remove(profileId)
        pendingHandoffResume -= profileId
        studio.remove(profileId)
        return endpoint
    }

    fun updateProfile(
        endpointId: String,
        profile: PeerProfile,
    ) {
        studio.update(profile)
        val previous = admitted[endpointId] ?: return
        require(previous.id == profile.id)
        admitted[endpointId] = profile
        logicalMembers[profile.id] = profile
    }

    fun updateOwner(profile: PeerProfile) {
        require(owner.id == profile.id)
        owner = profile
    }

    fun update(
        endpointId: String,
        request: ActivityStrokeRequest,
    ): ActivityHostResponse? {
        require(studio.phase == NearbyActivityPhase.CANVAS) { "Wait for the host to choose a canvas." }
        require(request.activityId == id) { "This drawing activity has ended." }
        val profile = requireNotNull(admitted[endpointId]) { "Accept an activity invitation before drawing." }
        return drawing.update(request.stroke.asDomain(profile.id), request.generation)
    }

    fun updateOwn(
        stroke: DrawingStroke,
        generation: Long,
    ): ActivityHostResponse? {
        require(studio.phase == NearbyActivityPhase.CANVAS) { "Choose a canvas before drawing." }
        require(stroke.authorId == owner.id) { "You can only send your own strokes." }
        return drawing.update(stroke, generation)
    }

    fun clear(): ActivityHostResponse {
        require(studio.phase == NearbyActivityPhase.CANVAS) { "Choose a canvas before clearing it." }
        return drawing.clear()
    }

    fun snapshot(endpointId: String): ActivityHostResponse {
        val participant = requireNotNull(admitted[endpointId])
        return ActivityHostResponse(id, drawing.snapshotBody(), requireNotNull(credentials[participant.id]), studio.phase.asWireValue())
    }

    val membership: ActivityHostResponse
        get() = ActivityHostResponse(id, ParticipantsChangedResponse(participants.map { it.asResponse() }))

    val roomState: DrawingRoomState
        get() =
            DrawingRoomState(
                status = RoomConnectionStatus.CONNECTED,
                board = board,
                participants = participants,
                participantId = owner.id,
                isHost = true,
            )

    private val participants: List<Participant>
        get() =
            listOf(Participant(owner.id, owner.displayName)) + admitted.values.map { Participant(it.id, it.displayName) }

    companion object {
        /** A crashed authority's admitted roster remains logical membership even while some channels are absent. */
        fun fromRecovery(
            owner: PeerProfile,
            id: String,
            members: Map<String, PeerProfile>,
            credentials: Map<String, String>,
            dormantProfiles: List<PeerProfile>,
        ): NearbyHostedActivity {
            val activeIds = members.values.map { it.id }.toSet()
            val dormantIds = dormantProfiles.map { it.id }.toSet()
            require(activeIds.intersect(dormantIds).isEmpty() && credentials.keys == activeIds + dormantIds)
            require(credentials.size < NearbyLimits.MAX_PARTICIPANTS)
            credentials.values.forEach { value ->
                require(value.length == RESUME_CREDENTIAL_LENGTH && value.all { it in '0'..'9' || it in 'a'..'f' })
            }
            return fromHandoff(owner, id, members, credentials.filterKeys { it in activeIds }).also { activity ->
                dormantProfiles.forEach { profile ->
                    require(profile.id != owner.id)
                    activity.logicalMembers[profile.id] = profile
                    activity.credentials[profile.id] = credentials.getValue(profile.id)
                    activity.studio.select(profile)
                    activity.studio.mark(profile.id, NearbyInvitationStatus.UNAVAILABLE)
                }
            }
        }

        /** Installs only proof-bound peers after the old host's irreversible promotion decision. */
        fun fromHandoff(
            owner: PeerProfile,
            id: String,
            members: Map<String, PeerProfile>,
            credentials: Map<String, String>,
        ): NearbyHostedActivity {
            require(
                members.size < NearbyLimits.MAX_PARTICIPANTS && members.values
                    .map { it.id }
                    .distinct()
                    .size == members.size,
            )
            require(members.values.none { it.id == owner.id } && credentials.keys == members.values.map { it.id }.toSet())
            require(
                credentials.values.all { value ->
                    value.length == RESUME_CREDENTIAL_LENGTH && value.all { it in '0'..'9' || it in 'a'..'f' }
                },
            ) { "Invalid successor resume credentials." }
            return NearbyHostedActivity(owner, id).also { activity ->
                activity.credentials.putAll(credentials)
                members.forEach { (endpoint, profile) ->
                    activity.studio.select(profile)
                    activity.admit(endpoint, profile)
                    activity.pendingHandoffResume += profile.id
                }
                activity.studio.open()
            }
        }
    }
}

private const val RESUME_CREDENTIAL_LENGTH = 32

/** Host-only intended membership, retained until an explicit removal even after a declined invitation. */
internal class NearbyStudioRoster {
    var phase: NearbyActivityPhase = NearbyActivityPhase.WAITING
        private set
    private val selected = linkedMapOf<String, NearbyInvitee>()
    val invitees: List<NearbyInvitee> get() = selected.values.toList()
    val profileIds: Set<String> get() = selected.keys.toSet()

    fun status(profileId: String): NearbyInvitationStatus? = selected[profileId]?.status

    fun select(profile: PeerProfile) {
        require(profile.id in selected || selected.size < NearbyLimits.MAX_PARTICIPANTS - 1) {
            "A huddle can include up to eight people."
        }
        selected[profile.id] = NearbyInvitee(profile, NearbyInvitationStatus.SENDING)
    }

    fun update(profile: PeerProfile) {
        selected[profile.id]?.let { selected[profile.id] = it.copy(profile = profile) }
    }

    fun mark(
        profileId: String,
        status: NearbyInvitationStatus,
    ) {
        selected[profileId]?.let { selected[profileId] = it.copy(status = status) }
    }

    fun remove(profileId: String) {
        selected.remove(profileId)
    }

    fun open() {
        check(phase == NearbyActivityPhase.WAITING) { "This canvas has already opened." }
        phase = NearbyActivityPhase.CANVAS
    }
}
