package com.kotlinfoundation.koko.data.repository

import com.benasher44.uuid.uuid4
import com.kotlinfoundation.koko.data.BackgroundExecutor
import com.kotlinfoundation.koko.data.source.local.canvas.CanvasDocumentCodec
import com.kotlinfoundation.koko.data.source.local.canvas.CanvasReplayCodec
import com.kotlinfoundation.koko.data.source.local.dao.CanvasSavedWorkDao
import com.kotlinfoundation.koko.data.source.local.entity.toEntity
import com.kotlinfoundation.koko.data.source.local.entity.toModel
import com.kotlinfoundation.koko.domain.model.CanvasSavedWork
import com.kotlinfoundation.koko.domain.model.CanvasSavedWorkCursor
import com.kotlinfoundation.koko.domain.model.CanvasSavedWorkKind
import com.kotlinfoundation.koko.domain.model.CanvasSavedWorkPage
import com.kotlinfoundation.koko.domain.model.CanvasSavedWorkSummary
import com.kotlinfoundation.koko.domain.model.drawing.requireValidDrawingId
import com.kotlinfoundation.koko.domain.model.nearby.NearbyLimits
import com.kotlinfoundation.koko.domain.model.withHistoricalParticipants
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlin.time.Clock

/** Immediate atomic checkpoints for the editor's bounded autosave queue; no second queue is owned here. */
class CanvasStorageRepository(
    private val dao: CanvasSavedWorkDao,
    private val backgroundExecutor: BackgroundExecutor,
    private val nowEpochMillis: () -> Long = { Clock.System.now().toEpochMilliseconds() },
) {
    private val edits = Mutex()

    fun observeSaved(limit: Int = 20): Flow<List<CanvasSavedWorkSummary>> {
        require(limit in 1..MAX_HISTORY_PAGE_SIZE) { "Invalid saved canvas page size." }
        return dao.observeSummaries(limit).map { rows -> rows.map { it.toModel() } }.flowOn(backgroundExecutor.scope)
    }

    /**
     * Finds accepted huddles containing every chosen stable profile ID, regardless of former additional members.
     * Current names, participant order and native endpoint IDs do not affect membership.
     * The database filters before returning at most one page plus a lookahead; full documents, replay
     * and media bytes are never selected. A keyset cursor reaches older work without a history ceiling.
     */
    suspend fun groupPage(
        participantIds: Set<String>,
        cursor: CanvasSavedWorkCursor? = null,
    ): Result<CanvasSavedWorkPage> =
        backgroundExecutor.execute {
            require(participantIds.size in 2..NearbyLimits.MAX_PARTICIPANTS) { "Choose one to seven people for this huddle." }
            val ids = participantIds.sorted()
            ids.forEach(::requireValidDrawingId)
            val rows = dao.groupSummaries(ids, ids.size, cursor?.updatedAtEpochMillis, cursor?.id, GROUP_PAGE_SIZE + 1)
            val works = rows.take(GROUP_PAGE_SIZE).map { it.toModel() }
            val next =
                if (rows.size > GROUP_PAGE_SIZE) {
                    works.last().let { CanvasSavedWorkCursor(it.updatedAtEpochMillis, it.id) }
                } else {
                    null
                }
            Result.success(CanvasSavedWorkPage(works, next))
        }

    suspend fun get(id: String): Result<CanvasSavedWork?> =
        backgroundExecutor.execute {
            Result.success(
                dao.getById(id)?.let { row ->
                    val work = row.toModel()
                    val document = CanvasDocumentCodec.decode(work.documentJson)
                    val countsMatch = document.revision == row.documentRevision && document.elements.size == row.elementCount
                    val metadataMatches = countsMatch && document.assetIds == work.assetIds.toSet()
                    require(metadataMatches) { "The saved canvas metadata is inconsistent." }
                    if (work.replayJson.isNotEmpty()) {
                        require(
                            CanvasReplayCodec.decode(work.replayJson).let {
                                it.frame(it.frameCount - 1)
                            } == document,
                        ) { "The saved replay does not match the canvas." }
                    }
                    work
                },
            )
        }

    suspend fun save(work: CanvasSavedWork): Result<Unit> =
        backgroundExecutor.execute {
            edits.withLock {
                val document = CanvasDocumentCodec.decode(work.documentJson)
                if (work.replayJson.isNotEmpty()) {
                    require(
                        CanvasReplayCodec.decode(work.replayJson).let {
                            it.frame(it.frameCount - 1)
                        } == document,
                    ) { "The saved replay does not match the canvas." }
                }
                val previous = dao.getById(work.id)
                if (previous != null && previous.documentRevision > document.revision) {
                    return@withLock Result.success(Unit)
                }
                require(previous == null || previous.ownerId == work.ownerId) { "A saved canvas cannot change its owner." }
                require(previous?.kind != CanvasSavedWorkKind.HUDDLE.name || work.kind == CanvasSavedWorkKind.HUDDLE) {
                    "Make a private copy to edit a saved huddle."
                }
                val now = nowEpochMillis().also { require(it >= 0) }
                val started = previous?.startedAtEpochMillis ?: work.startedAtEpochMillis
                val historical = previous?.takeIf { it.kind == CanvasSavedWorkKind.HUDDLE.name }?.toModel()
                val canonical =
                    work.withHistoricalParticipants(historical).copy(
                        documentJson = CanvasDocumentCodec.encode(document),
                        assetIds = document.assetIds.sorted(),
                        startedAtEpochMillis = started,
                        updatedAtEpochMillis =
                            maxOf(
                                now,
                                started,
                                work.updatedAtEpochMillis,
                                previous?.updatedAtEpochMillis ?: 0,
                            ),
                    )
                dao.upsert(canonical.toEntity(document.revision, document.elements.size))
                Result.success(Unit)
            }
        }

    suspend fun fork(
        id: String,
        newId: String = uuid4().toString(),
        title: String? = null,
    ): Result<CanvasSavedWork> =
        backgroundExecutor.execute {
            val original = get(id).getOrThrow() ?: error("This saved canvas no longer exists.")
            val now = nowEpochMillis().also { require(it >= 0) }
            val document = CanvasDocumentCodec.decode(original.documentJson).copy(id = newId)
            val replay =
                original.replayJson
                    .takeIf { it.isNotEmpty() }
                    ?.let(CanvasReplayCodec::decode)
                    ?.let { it.copy(base = it.base.copy(id = newId)) }
            val copy =
                original.copy(
                    id = newId,
                    title = title ?: original.title,
                    kind = CanvasSavedWorkKind.DRAFT,
                    documentJson = CanvasDocumentCodec.encode(document),
                    startedAtEpochMillis = now,
                    updatedAtEpochMillis = now,
                    replayJson = replay?.let(CanvasReplayCodec::encode).orEmpty(),
                )
            edits.withLock {
                require(dao.getById(newId) == null) { "Choose a new saved canvas identity." }
                dao.upsert(copy.toEntity(document.revision, document.elements.size))
            }
            Result.success(copy)
        }

    /** Explicit deletion removes this checkpoint, never assets still potentially referenced elsewhere. */
    suspend fun remove(id: String): Result<Unit> =
        backgroundExecutor.execute {
            edits.withLock { dao.deleteById(id) }
            Result.success(Unit)
        }

    private companion object {
        const val GROUP_PAGE_SIZE = 20
    }
}

private const val MAX_HISTORY_PAGE_SIZE = 1000
