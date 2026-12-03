package com.kotlinfoundation.koko.data.repository

import com.benasher44.uuid.uuid4
import com.kotlinfoundation.koko.data.BackgroundExecutor
import com.kotlinfoundation.koko.data.source.local.dao.CanvasTransferCheckpointDao
import com.kotlinfoundation.koko.data.source.local.dao.CanvasTransferChunkDao
import com.kotlinfoundation.koko.data.source.local.entity.CanvasTransferCheckpointEntity
import com.kotlinfoundation.koko.data.source.local.entity.CanvasTransferChunkEntity
import com.kotlinfoundation.koko.data.source.local.entity.toEntity
import com.kotlinfoundation.koko.data.source.local.entity.toModel
import com.kotlinfoundation.koko.domain.model.CanvasTransferCheckpoint
import com.kotlinfoundation.koko.domain.model.CanvasTransferLimits
import com.kotlinfoundation.koko.domain.model.CanvasTransferResource
import com.kotlinfoundation.koko.domain.model.CanvasTransferScope
import com.kotlinfoundation.koko.util.canvas.canvasSha256
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlin.time.Clock

/** Durable explicit-download consent and verified contiguous chunks; no native endpoint or credential is stored. */
class CanvasTransferCheckpointRepository(
    private val checkpoints: CanvasTransferCheckpointDao,
    chunks: CanvasTransferChunkDao,
    private val background: BackgroundExecutor,
    private val nowEpochMillis: () -> Long = { Clock.System.now().toEpochMilliseconds() },
) {
    private val mutex = Mutex()
    private val restoration = CanvasTransferRestoration(checkpoints, chunks)

    /** Called only for the user's explicit download action, reserving at most two files and 32 MiB in total. */
    suspend fun begin(
        scope: CanvasTransferScope,
        resource: CanvasTransferResource,
    ): Result<CanvasTransferCheckpoint> =
        serialized {
            val now = nowEpochMillis().also { require(it >= 0) }
            val candidate = CanvasTransferCheckpoint(uuid4().toString(), scope, resource.copy(sha256 = null), null, 0, now, now)
            checkpoints.createBounded(candidate.toEntity()).toModel()
        }

    /** The admitted host must preserve both the card and any digest pinned before the interruption. */
    suspend fun pin(
        id: String,
        scope: CanvasTransferScope,
        resource: CanvasTransferResource,
        sourcePeerId: String,
    ): Result<CanvasTransferCheckpoint> =
        serialized {
            require(sourcePeerId == scope.hostProfileId) { "Only the admitted host can resume this download." }
            checkpoints.pin(id, scope, resource, sourcePeerId, nowEpochMillis()).toModel()
        }

    /** Commit the bytes before asking for another chunk; failed IO never advertises a durable resume offset. */
    suspend fun append(
        id: String,
        scope: CanvasTransferScope,
        offset: Int,
        bytes: ByteArray,
    ): Result<CanvasTransferCheckpoint> =
        serialized {
            require(bytes.size in 1..CanvasTransferLimits.CHUNK_BYTES) { "Invalid saved file chunk size." }
            val before = requireNotNull(checkpoints.getById(id)) { "The saved download was cancelled." }
            require(before.matches(scope)) { "The download no longer belongs to this admitted canvas." }
            val chunk = CanvasTransferChunkEntity(id, offset, bytes.copyOf(), canvasSha256(bytes))
            checkpoints.append(before, chunk, nowEpochMillis()).toModel()
        }

    /** Fresh admission and its accepted file cards are mandatory; public discovery alone never calls this. */
    suspend fun restore(
        scope: CanvasTransferScope,
        resources: List<CanvasTransferResource>,
    ): Result<List<CanvasRestoredTransfer>> = serialized { restoration.restore(scope, resources) }

    /** Metadata/progress is exposed only after every stored chunk's offset, length and digest has been checked. */
    suspend fun pending(
        scope: CanvasTransferScope,
        resources: List<CanvasTransferResource>,
    ): Result<List<CanvasTransferCheckpoint>> = serialized { restoration.pending(scope, resources) }

    /** Load one already consented receiver at a time, so an active buffer never competes with another whole-file read. */
    suspend fun load(
        scope: CanvasTransferScope,
        resource: CanvasTransferResource,
    ): Result<CanvasRestoredTransfer?> =
        serialized {
            restoration.load(scope, resource)
        }

    /** Explicit cancellation/leave/revocation deletes consent and all chunks in one guarded transaction. */
    suspend fun remove(
        scope: CanvasTransferScope,
        assetId: String? = null,
    ): Result<Unit> =
        serialized {
            val removed = checkpoints.getAll().filter { it.matches(scope) && (assetId == null || it.assetId == assetId) }
            checkpoints.replace(removed, emptyList(), removed.map { it.id })
        }

    /** An old completion can delete only its own checkpoint, never a later same-resource request. */
    suspend fun removeById(
        id: String,
        scope: CanvasTransferScope,
    ): Result<Unit> =
        serialized {
            val row = checkpoints.getById(id)?.takeIf { it.matches(scope) }
            if (row != null) checkpoints.replace(listOf(row), emptyList(), listOf(row.id))
        }

    /** Only a fresh, accepted admission may supply ancestry or retire consent belonging to an unrelated activity. */
    suspend fun prune(
        scope: CanvasTransferScope,
        resources: List<CanvasTransferResource>,
        validatedAncestorDocumentIds: List<String>? = null,
    ): Result<Unit> =
        serialized {
            if (validatedAncestorDocumentIds != null) {
                CanvasTransferAdmission(checkpoints).reconcile(scope, resources, validatedAncestorDocumentIds, nowEpochMillis())
            }
            val removed =
                checkpoints.getAll().filter { row ->
                    val sameOwnerActivity = row.ownerProfileId == scope.ownerProfileId && row.activityId == scope.activityId
                    val sameDocument = sameOwnerActivity && row.documentId == scope.documentId
                    sameDocument && (!row.matches(scope) || resources.none { row.toModel().resource.matches(it) })
                }
            checkpoints.replace(removed, emptyList(), removed.map { it.id })
        }

    /**
     * Only the repository's admitted lineage coordinator may call this after validating accepted ancestry.
     * It preserves consent solely for exact pinned resource digests; a Clear or changed local owner cannot inherit it.
     */
    suspend fun rebindValidated(
        from: CanvasTransferScope,
        to: CanvasTransferScope,
        resources: List<CanvasTransferResource>,
    ): Result<Int> = serialized { CanvasTransferRebinding(checkpoints).rebind(from, to, resources, nowEpochMillis()) }

    private suspend fun <T> serialized(action: suspend () -> T): Result<T> =
        background.execute { mutex.withLock { Result.success(action()) } }
}

internal fun CanvasTransferCheckpointEntity.matches(scope: CanvasTransferScope): Boolean =
    ownerProfileId == scope.ownerProfileId && activityId == scope.activityId && documentId == scope.documentId &&
        generation == scope.generation && hostProfileId == scope.hostProfileId
