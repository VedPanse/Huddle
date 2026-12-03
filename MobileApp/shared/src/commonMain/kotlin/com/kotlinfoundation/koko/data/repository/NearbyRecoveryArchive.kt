package com.kotlinfoundation.koko.data.repository

import com.kotlinfoundation.koko.data.source.local.canvas.CanvasDocumentCodec
import com.kotlinfoundation.koko.domain.model.CanvasHuddleAncestor
import com.kotlinfoundation.koko.domain.model.CanvasSavedWork
import com.kotlinfoundation.koko.domain.model.CanvasSavedWorkKind
import com.kotlinfoundation.koko.domain.model.PeerProfile
import com.kotlinfoundation.koko.domain.model.SavedWorkLimits
import com.kotlinfoundation.koko.domain.model.canvas.CanvasDocument
import com.kotlinfoundation.koko.domain.model.drawing.Participant
import kotlin.time.Clock

/** Explicit source archive barrier; independent UI observers cannot authorize a new recovery identity. */
internal class NearbyRecoveryArchive(
    private val storage: CanvasStorageRepository,
    private val lineages: CanvasHuddleLineageRepository?,
    private val profile: () -> PeerProfile,
    private val nowMillis: () -> Long = { Clock.System.now().toEpochMilliseconds() },
) {
    suspend fun ancestry(documentId: String): List<CanvasHuddleAncestor> =
        lineages
            ?.get(documentId, profile().id)
            ?.getOrThrow()
            ?.ancestors
            .orEmpty()

    suspend fun salvage(
        value: NearbyCrashRecoveryValue,
        members: List<Participant>,
    ) {
        pendingRecoverySources(value).asReversed().forEach { source -> salvage(source, members) }
        val previous = storage.get(value.document.id).getOrThrow()
        val existing = previous?.let { CanvasDocumentCodec.decode(it.documentJson) }
        if (existing != null && existing.revision > value.document.revision) return
        if (existing != null && existing.revision == value.document.revision && existing != value.document) {
            error("A retained checkpoint conflicts with the existing accepted archive; both records were kept.")
        }
        seal(value.document, members, value.ancestors, value.documentHostProfileId)
    }

    suspend fun seal(
        document: CanvasDocument,
        members: List<Participant>,
        ancestors: List<CanvasHuddleAncestor>,
        hostId: String,
    ) {
        val own = profile().id
        require(members.any { it.id == own } && members.any { it.id == hostId })
        val previous = storage.get(document.id).getOrThrow()
        val inherited = ancestors.firstOrNull()?.let { storage.get(it.documentId).getOrThrow()?.participants }.orEmpty()
        val history = previous?.participants.orEmpty() + inherited
        val participants = (members + history).distinctBy { it.id }.take(SavedWorkLimits.MAX_PARTICIPANTS)
        val encoded = CanvasDocumentCodec.encode(document)
        val now = nowMillis()
        val kind =
            if (members.size > 1 || previous?.kind == CanvasSavedWorkKind.HUDDLE) {
                CanvasSavedWorkKind.HUDDLE
            } else {
                CanvasSavedWorkKind.DRAFT
            }
        val work =
            CanvasSavedWork(
                document.id,
                document.title.ifEmpty { previous?.title ?: "Recovered huddle" },
                kind,
                own,
                participants,
                encoded,
                previous?.startedAtEpochMillis ?: now,
                now,
                document.assetIds.sorted(),
                previous?.takeIf { CanvasDocumentCodec.decode(it.documentJson) == document }?.replayJson.orEmpty(),
            )
        storage.save(work).getOrThrow()
        val retained = requireNotNull(storage.get(document.id).getOrThrow()) { "The accepted source archive was not saved." }
        require(
            retained.kind == kind && retained.ownerId == own &&
                CanvasDocumentCodec.decode(retained.documentJson) == document,
        ) {
            "The durable archive does not match the exact accepted recovery checkpoint."
        }
        lineages?.accept(document, own, hostId, ancestors)?.getOrThrow()
    }
}
