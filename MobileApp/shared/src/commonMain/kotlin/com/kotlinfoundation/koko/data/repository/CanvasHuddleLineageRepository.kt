package com.kotlinfoundation.koko.data.repository

import com.kotlinfoundation.koko.data.BackgroundExecutor
import com.kotlinfoundation.koko.data.source.local.canvas.CanvasDocumentCodec
import com.kotlinfoundation.koko.data.source.local.dao.CanvasHuddleLineageDao
import com.kotlinfoundation.koko.data.source.local.dao.CanvasSavedWorkDao
import com.kotlinfoundation.koko.data.source.local.entity.toEntity
import com.kotlinfoundation.koko.data.source.local.entity.toModel
import com.kotlinfoundation.koko.domain.model.CanvasHuddleAncestor
import com.kotlinfoundation.koko.domain.model.CanvasHuddleLineage
import com.kotlinfoundation.koko.domain.model.CanvasSavedWorkKind
import com.kotlinfoundation.koko.domain.model.canvas.CanvasDocument
import com.kotlinfoundation.koko.domain.model.drawing.requireValidDrawingId
import com.kotlinfoundation.koko.util.canvas.canvasSha256
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlin.time.Clock

/** Durable admitted ancestry. Native callers supply the authenticated owner/host independently of wire metadata. */
class CanvasHuddleLineageRepository(
    private val dao: CanvasHuddleLineageDao,
    private val savedWorkDao: CanvasSavedWorkDao,
    private val backgroundExecutor: BackgroundExecutor,
    private val nowEpochMillis: () -> Long = { Clock.System.now().toEpochMilliseconds() },
) {
    fun observe(
        documentId: String,
        ownerId: String,
    ): Flow<CanvasHuddleLineage?> {
        requireValidDrawingId(documentId)
        requireValidDrawingId(ownerId)
        return dao.observe(documentId, ownerId).map { it?.toModel() }.flowOn(backgroundExecutor.scope)
    }

    suspend fun get(
        documentId: String,
        ownerId: String,
    ): Result<CanvasHuddleLineage?> =
        backgroundExecutor.execute {
            requireValidDrawingId(documentId)
            requireValidDrawingId(ownerId)
            val value = dao.getById(documentId)?.toModel()
            require(value == null || value.ownerId == ownerId) { "This huddle ancestry belongs to another local profile." }
            Result.success(value)
        }

    /** Loads the actual accepted archive; a caller cannot invent restart ancestry by supplying a document. */
    suspend fun prepareRestart(
        archiveId: String,
        targetDocumentId: String,
        ownerId: String,
        hostProfileId: String,
    ): Result<CanvasHuddleLineage> =
        backgroundExecutor.execute {
            requireValidDrawingId(archiveId)
            val archive = savedWorkDao.getById(archiveId)?.toModel() ?: error("The selected huddle archive is unavailable.")
            require(archive.kind == CanvasSavedWorkKind.HUDDLE && archive.ownerId == ownerId) {
                "Only your accepted huddle archives can restart."
            }
            require(archive.participants.any { it.id == ownerId } && archive.participants.any { it.id == hostProfileId }) {
                "The restarting host must belong to the original accepted huddle."
            }
            val source = CanvasDocumentCodec.decode(archive.documentJson)
            val previous = get(source.id, ownerId).getOrThrow()
            previous?.requireCompatible(source)
            val ancestors =
                buildList {
                    add(CanvasHuddleAncestor(source.id, source.generation, source.revision, checkpointDigest(source)))
                    addAll(previous?.ancestors.orEmpty())
                }
            Result.success(CanvasHuddleLineage(targetDocumentId, ownerId, hostProfileId, ancestors, nowEpochMillis()))
        }

    /** Persistence must finish before the native owner exposes a ready target snapshot or publishes hosting. */
    suspend fun accept(
        document: CanvasDocument,
        ownerId: String,
        hostProfileId: String,
        ancestors: List<CanvasHuddleAncestor>,
    ): Result<CanvasHuddleLineage> =
        backgroundExecutor.execute {
            val value = CanvasHuddleLineage(document.id, ownerId, hostProfileId, ancestors.toList(), nowEpochMillis())
            value.requireCompatible(document)
            ancestors.firstOrNull()?.takeIf { it.revision == document.revision }?.let { source ->
                require(checkpointDigest(document.copy(id = source.documentId)) == source.checkpointSha256) {
                    "The restarted canvas does not match its source checkpoint."
                }
            }
            Result.success(dao.accept(value.toEntity()).toModel())
        }
}

private fun checkpointDigest(document: CanvasDocument): String = canvasSha256(CanvasDocumentCodec.encode(document).encodeToByteArray())
