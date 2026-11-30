package com.kotlinfoundation.koko.data.source.local.dao

import androidx.room3.Dao
import androidx.room3.Insert
import androidx.room3.Query
import androidx.room3.Transaction
import com.kotlinfoundation.koko.data.source.local.entity.CanvasBranchEntity
import com.kotlinfoundation.koko.data.source.local.entity.CanvasBranchSummaryEntity
import com.kotlinfoundation.koko.data.source.local.entity.CanvasSavedWorkEntity
import com.kotlinfoundation.koko.domain.model.CanvasBranchLimits
import com.kotlinfoundation.koko.domain.model.CanvasSavedWorkKind
import kotlinx.coroutines.flow.Flow

@Dao
abstract class CanvasBranchDao {
    @Query("SELECT * FROM canvas_branch WHERE id = :id")
    abstract suspend fun getById(id: String): CanvasBranchEntity?

    @Query(
        """
        SELECT b.id, w.title, b.source_activity_id, b.source_document_id, b.source_host_profile_id,
            b.owner_id, w.updated_at_epoch_millis, w.document_revision AS local_revision, b.merged_local_revision
        FROM canvas_branch b JOIN canvas_saved_work w ON w.id = b.id
        WHERE b.id = :id AND b.owner_id = :ownerId AND w.kind = 'DRAFT'
        """,
    )
    abstract suspend fun summary(
        id: String,
        ownerId: String,
    ): CanvasBranchSummaryEntity?

    @Query(
        """
        SELECT b.id, w.title, b.source_activity_id, b.source_document_id, b.source_host_profile_id,
            b.owner_id, w.updated_at_epoch_millis, w.document_revision AS local_revision, b.merged_local_revision
        FROM canvas_branch b JOIN canvas_saved_work w ON w.id = b.id
        WHERE b.source_activity_id = :activityId AND b.owner_id = :ownerId AND w.kind = 'DRAFT'
            AND (b.merged_local_revision IS NULL OR w.document_revision > b.merged_local_revision)
        ORDER BY w.updated_at_epoch_millis DESC, b.id DESC LIMIT 32
        """,
    )
    abstract fun observePending(
        activityId: String,
        ownerId: String,
    ): Flow<List<CanvasBranchSummaryEntity>>

    @Query(
        """
        SELECT COUNT(*) FROM canvas_branch b JOIN canvas_saved_work w ON w.id = b.id
        WHERE b.source_activity_id = :activityId AND b.owner_id = :ownerId AND w.kind = 'DRAFT'
            AND (b.merged_local_revision IS NULL OR w.document_revision > b.merged_local_revision)
        """,
    )
    abstract suspend fun pendingCount(
        activityId: String,
        ownerId: String,
    ): Int

    @Insert
    abstract suspend fun insertBranch(branch: CanvasBranchEntity)

    @Insert
    abstract suspend fun insertDraft(draft: CanvasSavedWorkEntity)

    /** Both records commit together; failure leaves no orphaned draft. */
    @Transaction
    open suspend fun createDraft(
        branch: CanvasBranchEntity,
        draft: CanvasSavedWorkEntity,
    ) {
        require(branch.id == draft.id && branch.ownerId == draft.ownerId && draft.kind == CanvasSavedWorkKind.DRAFT.name)
        require(pendingCount(branch.sourceActivityId, branch.ownerId) < CanvasBranchLimits.MAX_PENDING_PER_SOURCE) {
            "Merge an earlier offline copy before creating another for this huddle."
        }
        insertDraft(draft)
        insertBranch(branch)
    }

    @Query(
        """
        UPDATE canvas_branch SET merged_local_revision = :localRevision, merged_shared_revision = :sharedRevision
        WHERE id = :id AND owner_id = :ownerId AND EXISTS (
            SELECT 1 FROM canvas_saved_work w WHERE w.id = :id AND w.kind = 'DRAFT' AND w.document_revision = :localRevision
        )
        """,
    )
    abstract suspend fun markMerged(
        id: String,
        ownerId: String,
        localRevision: Long,
        sharedRevision: Long,
    ): Int
}
