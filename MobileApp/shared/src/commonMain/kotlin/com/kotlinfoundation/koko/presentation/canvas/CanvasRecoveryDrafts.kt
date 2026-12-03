package com.kotlinfoundation.koko.presentation.canvas

import com.benasher44.uuid.uuid4
import com.kotlinfoundation.koko.data.repository.CanvasBranchRepository
import com.kotlinfoundation.koko.data.repository.CanvasStorageRepository
import com.kotlinfoundation.koko.data.source.local.canvas.CanvasDocumentCodec
import com.kotlinfoundation.koko.domain.model.CanvasBranchSource
import com.kotlinfoundation.koko.domain.model.CanvasSavedWork
import com.kotlinfoundation.koko.domain.model.CanvasSavedWorkKind
import com.kotlinfoundation.koko.domain.model.SavedWorkLimits
import com.kotlinfoundation.koko.domain.model.canvas.CanvasDocument
import com.kotlinfoundation.koko.domain.model.drawing.Participant
import com.kotlinfoundation.koko.domain.model.drawing.requireValidDrawingId
import com.kotlinfoundation.koko.presentation.screens.canvasworkspace.CanvasWorkspaceUiState
import com.kotlinfoundation.koko.util.canvas.canvasSha256
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/** Preserves completed local intents before automatic authority replacement, separately from quorum-accepted state. */
internal class CanvasRecoveryDrafts(
    private val branches: CanvasBranchRepository,
    private val storage: CanvasStorageRepository,
) {
    private val mutex = Mutex()
    private var attempt: RecoveryDraftAttempt? = null

    /** Failure propagates so callers can retain their replacement fence and retry without losing local work. */
    suspend fun preserve(
        state: CanvasWorkspaceUiState,
        activityId: String,
        hostProfileId: String,
        participants: List<Participant>,
    ): CanvasSavedWork? =
        mutex.withLock {
            if (state.optimistic.isEmpty() || state.replayIndex != null || state.activeGameId != null) {
                null
            } else {
                val origin = storage.captureCanvasBranchSource(state, activityId, hostProfileId, RECOVERED_LOCAL_TITLE, participants)
                val signature = origin.signature()
                val current =
                    attempt?.takeIf { it.signature == signature }
                        ?: RecoveryDraftAttempt(signature, uuid4().toString()).also { attempt = it }
                val existing = existingCopy(current.id, origin)
                existing ?: branches.create(origin, current.id).getOrThrow()
            }
        }

    private suspend fun existingCopy(
        id: String,
        origin: CanvasBranchSource,
    ): CanvasSavedWork? {
        val branch = branches.get(id, origin.ownerId).getOrThrow()
        val saved = storage.get(id).getOrThrow()
        require((branch == null) == (saved == null)) { "The recovered local copy is incomplete. Keep this canvas open and retry." }
        if (branch != null && saved != null) {
            require(
                branch.sourceActivityId == origin.sourceActivityId && branch.sourceHostProfileId == origin.sourceHostProfileId &&
                    branch.baseDocumentJson == CanvasDocumentCodec.encode(origin.base) &&
                    saved.ownerId == origin.ownerId && saved.kind == CanvasSavedWorkKind.DRAFT &&
                    CanvasDocumentCodec.decode(saved.documentJson) == origin.local.copy(id = id) &&
                    saved.participants.map { it.id }.sorted() == origin.participants.map { it.id }.sorted(),
            ) { "The recovered local copy changed before this recovery retry." }
        }
        return saved
    }
}

internal suspend fun CanvasStorageRepository.captureCanvasBranchSource(
    state: CanvasWorkspaceUiState,
    activityId: String,
    hostProfileId: String,
    title: String,
    participants: List<Participant>,
): CanvasBranchSource {
    val base = state.shared.document
    val owner = state.shared.userId
    listOf(activityId, hostProfileId, owner).forEach(::requireValidDrawingId)
    require(base.id == activityId) { "The pending local edits belong to another admitted huddle." }
    val archived = get(activityId).getOrThrow()?.takeIf { it.kind == CanvasSavedWorkKind.HUDDLE && it.ownerId == owner }
    require(archived == null || CanvasDocumentCodec.decode(archived.documentJson).id == base.id) {
        "The saved source archive belongs to another accepted canvas."
    }
    val current = (participants + state.shared.people.map { Participant(it.id, it.name) }).distinctBy { it.id }
    val people = boundedBranchParticipants(current, archived?.participants.orEmpty(), owner, hostProfileId)
    return CanvasBranchSource(base, activityId, hostProfileId, owner, title, people, state.completedLocalDocument())
}

private fun boundedBranchParticipants(
    current: List<Participant>,
    historical: List<Participant>,
    ownerId: String,
    hostProfileId: String,
): List<Participant> {
    val requiredIds = setOf(ownerId, hostProfileId)
    val known = (current + historical).distinctBy { it.id }
    val required = known.filter { it.id in requiredIds }
    require(required.size == requiredIds.size) { "The pending local edits need their original admitted owner and host." }
    val ordinaryIds =
        current
            .filterNot { it.id in requiredIds }
            .take(SavedWorkLimits.MAX_PARTICIPANTS - required.size)
            .map { it.id }
            .toSet()
    val retainedCurrent = current.filter { it.id in requiredIds || it.id in ordinaryIds }
    return buildList {
        addAll(retainedCurrent)
        addAll(required)
        addAll(historical)
    }.distinctBy { it.id }.take(SavedWorkLimits.MAX_PARTICIPANTS)
}

/** Completed replacements stay at their original canonical positions; fresh objects append in intention order. */
internal fun CanvasWorkspaceUiState.completedLocalDocument(): CanvasDocument {
    val base = shared.document
    val ids = base.elements.map { it.id }.toSet()
    require(optimistic.all { (id, element) -> element == null || element.id == id }) { "Invalid pending local object identity." }
    val elements =
        buildList {
            base.elements.forEach { element ->
                if (optimistic.containsKey(element.id)) optimistic[element.id]?.let(::add) else add(element)
            }
            optimistic.forEach { (id, element) -> if (id !in ids && element != null) add(element) }
        }
    return base.copy(elements = elements)
}

private fun CanvasBranchSource.signature(): RecoveryDraftSignature =
    RecoveryDraftSignature(
        sourceActivityId,
        sourceHostProfileId,
        ownerId,
        participants.map { it.id }.sorted(),
        canvasSha256(CanvasDocumentCodec.encode(base).encodeToByteArray()),
        canvasSha256(CanvasDocumentCodec.encode(local).encodeToByteArray()),
    )

private data class RecoveryDraftSignature(
    val activityId: String,
    val hostProfileId: String,
    val ownerId: String,
    val participantIds: List<String>,
    val baseSha256: String,
    val localSha256: String,
)

private data class RecoveryDraftAttempt(
    val signature: RecoveryDraftSignature,
    val id: String,
)

private const val RECOVERED_LOCAL_TITLE = "Recovered local edits"
