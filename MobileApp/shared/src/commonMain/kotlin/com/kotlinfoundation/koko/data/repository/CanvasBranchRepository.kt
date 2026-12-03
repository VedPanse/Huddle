package com.kotlinfoundation.koko.data.repository

import com.benasher44.uuid.uuid4
import com.kotlinfoundation.koko.data.BackgroundExecutor
import com.kotlinfoundation.koko.data.source.local.canvas.CanvasDocumentCodec
import com.kotlinfoundation.koko.data.source.local.dao.CanvasBranchDao
import com.kotlinfoundation.koko.data.source.local.entity.toEntity
import com.kotlinfoundation.koko.data.source.local.entity.toModel
import com.kotlinfoundation.koko.domain.model.CanvasBranch
import com.kotlinfoundation.koko.domain.model.CanvasBranchSource
import com.kotlinfoundation.koko.domain.model.CanvasBranchSummary
import com.kotlinfoundation.koko.domain.model.CanvasHuddleLineageLimits
import com.kotlinfoundation.koko.domain.model.CanvasSavedWork
import com.kotlinfoundation.koko.domain.model.CanvasSavedWorkKind
import com.kotlinfoundation.koko.domain.model.drawing.requireValidDrawingId
import com.kotlinfoundation.koko.util.canvas.canvasSha256
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlin.time.Clock

/** Stores an offline fork and frozen accepted base atomically, separately from live checkpoint ownership. */
class CanvasBranchRepository(
    private val dao: CanvasBranchDao,
    private val backgroundExecutor: BackgroundExecutor,
    private val nowEpochMillis: () -> Long = { Clock.System.now().toEpochMilliseconds() },
) {
    fun observePending(
        activityId: String,
        ownerId: String,
    ): Flow<List<CanvasBranchSummary>> {
        requireValidDrawingId(activityId)
        requireValidDrawingId(ownerId)
        return dao.observePending(activityId, ownerId).map { rows -> rows.map { it.toModel() } }.flowOn(backgroundExecutor.scope)
    }

    /** Only local branches from admitted ancestry and an original participant host enter this target's review list. */
    fun observePending(
        sourceDocumentIds: List<String>,
        targetDocumentId: String,
        ownerId: String,
        hostProfileId: String,
    ): Flow<List<CanvasBranchSummary>> {
        require(
            sourceDocumentIds.size in 1..CanvasHuddleLineageLimits.MAX_ANCESTORS + 1 &&
                sourceDocumentIds.distinct().size == sourceDocumentIds.size,
        ) { "Invalid offline review ancestry." }
        sourceDocumentIds.forEach(::requireValidDrawingId)
        listOf(targetDocumentId, ownerId, hostProfileId).forEach(::requireValidDrawingId)
        require(targetDocumentId in sourceDocumentIds) { "The current canvas must belong to the review ancestry." }
        return dao
            .observeEligible(sourceDocumentIds, targetDocumentId, ownerId, hostProfileId)
            .map { rows -> rows.map { it.toModel() } }
            .flowOn(backgroundExecutor.scope)
    }

    suspend fun summary(
        id: String,
        ownerId: String,
    ): Result<CanvasBranchSummary?> =
        backgroundExecutor.execute {
            requireValidDrawingId(id)
            requireValidDrawingId(ownerId)
            Result.success(dao.summary(id, ownerId)?.toModel())
        }

    suspend fun allowsHost(
        id: String,
        ownerId: String,
        hostProfileId: String,
    ): Result<Boolean> =
        backgroundExecutor.execute {
            listOf(id, ownerId, hostProfileId).forEach(::requireValidDrawingId)
            Result.success(dao.allowsHost(id, ownerId, hostProfileId))
        }

    suspend fun create(
        source: CanvasBranchSource,
        draftId: String = uuid4().toString(),
    ): Result<CanvasSavedWork> =
        backgroundExecutor.execute {
            val now = nowEpochMillis().also { require(it >= 0) }
            val baseJson = CanvasDocumentCodec.encode(source.base)
            val branch =
                CanvasBranch(
                    draftId,
                    source.sourceActivityId,
                    source.base.id,
                    source.sourceHostProfileId,
                    source.ownerId,
                    baseJson,
                    canvasSha256(baseJson.encodeToByteArray()),
                    now,
                )
            val document = source.local.copy(id = draftId)
            val draft =
                CanvasSavedWork(
                    id = draftId,
                    title = source.title,
                    kind = CanvasSavedWorkKind.DRAFT,
                    ownerId = source.ownerId,
                    participants = source.participants,
                    documentJson = CanvasDocumentCodec.encode(document),
                    startedAtEpochMillis = now,
                    updatedAtEpochMillis = now,
                    assetIds = document.assetIds.sorted(),
                )
            dao.createDraft(branch.toEntity(), draft.toEntity(document.revision, document.elements.size))
            Result.success(draft)
        }

    suspend fun get(
        id: String,
        ownerId: String,
    ): Result<CanvasBranch?> =
        backgroundExecutor.execute {
            requireValidDrawingId(id)
            requireValidDrawingId(ownerId)
            val branch = dao.getById(id)?.toModel()
            if (branch != null) {
                require(branch.ownerId == ownerId) { "This offline copy belongs to another local profile." }
                require(canvasSha256(branch.baseDocumentJson.encodeToByteArray()) == branch.baseSha256) {
                    "The offline merge base is inconsistent."
                }
                require(CanvasDocumentCodec.decode(branch.baseDocumentJson).id == branch.sourceDocumentId) {
                    "The offline merge base belongs to another document."
                }
            }
            Result.success(branch)
        }

    suspend fun markMerged(
        id: String,
        ownerId: String,
        localRevision: Long,
        sharedRevision: Long,
        targetDocumentId: String? = null,
    ): Result<Unit> =
        backgroundExecutor.execute {
            requireValidDrawingId(id)
            requireValidDrawingId(ownerId)
            targetDocumentId?.let(::requireValidDrawingId)
            require(localRevision >= 0 && sharedRevision >= 0)
            require(dao.markMerged(id, ownerId, localRevision, sharedRevision, targetDocumentId) == 1) {
                "The offline copy changed after review. It remains saved for another merge."
            }
            Result.success(Unit)
        }
}
