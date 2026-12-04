package com.kotlinfoundation.koko.data.repository

import com.kotlinfoundation.koko.data.source.nearby.RecoveryPromise
import com.kotlinfoundation.koko.domain.model.CanvasHuddleAncestor
import com.kotlinfoundation.koko.domain.model.CanvasRecoveryBallot
import com.kotlinfoundation.koko.domain.model.CanvasRecoveryCheckpoint
import com.kotlinfoundation.koko.domain.model.PeerProfile
import com.kotlinfoundation.koko.domain.model.canvas.CanvasDocument
import com.kotlinfoundation.koko.domain.model.drawing.DrawingRoomState
import com.kotlinfoundation.koko.domain.model.drawing.Participant
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow

/** Process-local authority bindings. Nothing in this object is reconstructed from a public UUID after restart. */
internal class NearbyCrashRecoveryContext(
    val configuration: NearbyCrashRecoveryConfiguration,
    val configurationJson: String,
    val configurationSha256: String,
    val sourceEndpoint: String?,
    val incomingProofs: Map<String, String>,
    val outgoingProofs: Map<String, String>,
    val selfId: String,
) {
    val bindings = linkedMapOf<String, String>()
    val liveBindings = mutableSetOf<String>()
    val contacts = mutableMapOf<String, Long>()
    val heartbeats = mutableSetOf<String>()
    val heartbeatCompletedAt = mutableMapOf<String, Long>()
    val profiles = mutableMapOf<String, PeerProfile>()
    val prepared = mutableSetOf<String>()
    val bootstrapReady = CompletableDeferred<Unit>()
    val votingReady = CompletableDeferred<Unit>()
    var row: CanvasRecoveryCheckpoint? = null
    val durability = MutableStateFlow<CanvasRecoveryCheckpoint?>(null)
    var value: NearbyCrashRecoveryValue? = null
    var bootstrapSha256 = ""
    var bootstrapParts: NearbyCrashRecoveryParts? = null
    var active = false
    var retired = false
    var lastLeaderContact = 0L
    private val proposalProgress = MutableStateFlow(0L)
    var lastProposalProgress: Long
        get() = proposalProgress.value
        set(value) {
            proposalProgress.value = value
        }
    var highestObservedBallot: CanvasRecoveryBallot? = null
    val remoteCampaign = NearbyRecoveryCampaignProgress()
    var election: Job? = null
    var round: NearbyCrashRecoveryRound? = null
    var fetch: NearbyCrashRecoveryFetch? = null
    var incoming: NearbyCrashRecoveryIncoming? = null
    var announced = false
    var reauthorizing = false
    var grantedActivityId: String? = null
    val grantAcks = mutableSetOf<String>()
    val grantDeliveries = mutableSetOf<String>()
    var grants: Map<String, String> = emptyMap()
    var adoptedSource: NearbyCrashRecoveryValue? = null
    var committedVoters: Set<String> = emptySet()
    val reads = mutableMapOf<String, NearbyRecoveryReadAwaiter>()
    var terminalArchived = false
    var publicArchiveId: String? = null
    var grantJob: Job? = null
    var needsRepair = false
    var publishing = false

    val promisedBallot: CanvasRecoveryBallot?
        get() = row?.let { CanvasRecoveryBallot(it.promisedRound, it.promisedCandidateId) }

    val acceptedBallot: CanvasRecoveryBallot?
        get() = row?.let { CanvasRecoveryBallot(it.acceptedRound, it.acceptedCandidateId) }

    val leaderProfileId: String? get() = value?.leaderProfileId

    fun requireBound(
        profileId: String,
        endpoint: String,
    ) {
        val bound = bindings[profileId] == endpoint && profileId in liveBindings
        require(!retired && profileId in configuration.profileIds && bound) {
            "Recovery requires an admitted process-local voting channel."
        }
    }

    override fun toString(): String = "NearbyCrashRecoveryContext(groupId=${configuration.groupId}, proofs=<redacted>)"
}

internal sealed interface NearbyCrashRecoveryRound {
    val requestId: String
    val ballot: CanvasRecoveryBallot

    class Promises(
        override val requestId: String,
        override val ballot: CanvasRecoveryBallot,
        val replies: MutableMap<String, RecoveryPromise> = linkedMapOf(),
        val complete: CompletableDeferred<Map<String, RecoveryPromise>> = CompletableDeferred(),
    ) : NearbyCrashRecoveryRound

    class Acceptance(
        override val requestId: String,
        override val ballot: CanvasRecoveryBallot,
        val sequence: Long,
        val valueSha256: String,
        val requiredVoter: String? = null,
        val voters: MutableSet<String> = linkedSetOf(),
        val complete: CompletableDeferred<Set<String>> = CompletableDeferred(),
        lastProgress: Long = 0L,
    ) : NearbyCrashRecoveryRound {
        private val progress = MutableStateFlow(lastProgress)
        var lastProgress: Long
            get() = progress.value
            set(value) {
                progress.value = value
            }
    }
}

internal class NearbyCrashRecoveryFetch(
    val requestId: String,
    val profileId: String,
    val sha256: String,
    val complete: CompletableDeferred<String> = CompletableDeferred(),
) {
    var parts: NearbyCrashRecoveryParts? = null
}

internal class NearbyCrashRecoveryIncoming(
    val profileId: String,
    val message: com.kotlinfoundation.koko.data.source.nearby.RecoveryPropose,
) {
    var parts: NearbyCrashRecoveryParts? = null
    var persisting = false
}

internal class NearbyCrashRecoveryBinding(
    val profile: () -> PeerProfile,
    val host: () -> com.kotlinfoundation.koko.data.source.nearby.NearbyHostedActivity?,
    val client: () -> NearbyClientActivity?,
    val room: () -> DrawingRoomState,
    val document: () -> CanvasDocument,
    val ancestry: suspend (String) -> List<CanvasHuddleAncestor>,
    val pauseAndDrain: suspend () -> Unit,
    val ready: suspend (Boolean, String?) -> Unit,
    val resume: suspend () -> Unit,
    val archive: suspend (CanvasDocument, List<Participant>, List<CanvasHuddleAncestor>, String) -> Unit,
    val activate: suspend (NearbyCrashRecoveryActivation) -> Unit,
    val rebind: suspend (NearbyCrashRecoveryRebind) -> Unit,
    val beforeReplacement: suspend () -> Unit,
    val ended: suspend (String) -> Unit,
    val error: (Throwable) -> Unit,
    val refineSubmittedInk: suspend (CanvasDocument) -> Unit = {},
)

internal data class NearbyCrashRecoveryActivation(
    val document: CanvasDocument,
    val sourceDocument: CanvasDocument,
    val ancestors: List<CanvasHuddleAncestor>,
    val members: Map<String, PeerProfile>,
    val credentials: Map<String, String>,
    val dormantProfiles: List<PeerProfile> = emptyList(),
)

internal data class NearbyCrashRecoveryRebind(
    val activityId: String,
    val hostProfileId: String,
    val endpoint: String,
    val credential: String,
) {
    override fun toString(): String = "NearbyCrashRecoveryRebind(activityId=$activityId, credential=<redacted>)"
}

internal const val RECOVERING_HOST_MESSAGE =
    "The devices are choosing a host to resume sharing. Keep this huddle open on the participating devices."
internal const val RECOVERING_EDITS_MESSAGE =
    "The devices are checking which canvas edits they last confirmed. Editing will resume when they agree."

internal fun NearbyCrashRecoveryContext.hasClientAdmission(
    client: NearbyClientActivity,
    value: NearbyCrashRecoveryValue,
): Boolean {
    val sameActivity = client.id == value.document.id && client.hostProfileId == value.leaderProfileId
    val currentLink = client.hostEndpoint == bindings[value.leaderProfileId] && value.leaderProfileId in liveBindings
    val joined =
        client.credential.isNotEmpty() && !client.awaitingSnapshot &&
            client.phase == com.kotlinfoundation.koko.domain.model.nearby.NearbyActivityPhase.CANVAS
    return sameActivity && currentLink && joined
}
