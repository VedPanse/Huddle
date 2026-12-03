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
            b.owner_id, w.updated_at_epoch_millis, w.document_revision AS local_revision,
            b.merged_local_revision, b.merged_target_document_id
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
            b.owner_id, w.updated_at_epoch_millis, w.document_revision AS local_revision,
            b.merged_local_revision, b.merged_target_document_id
        FROM canvas_branch b JOIN canvas_saved_work w ON w.id = b.id
        WHERE b.source_activity_id = :activityId AND b.owner_id = :ownerId AND w.kind = 'DRAFT'
            AND (b.merged_local_revision IS NULL OR w.document_revision > b.merged_local_revision
                OR COALESCE(b.merged_target_document_id, b.source_document_id) != b.source_document_id)
        ORDER BY w.updated_at_epoch_millis DESC, b.id DESC LIMIT 32
        """,
    )
    abstract fun observePending(
        activityId: String,
        ownerId: String,
    ): Flow<List<CanvasBranchSummaryEntity>>

    // Bundled SQLite's JSON1 json_each builtin is verified by real Room branch eligibility tests.
    @Suppress("AndroidUnresolvedRoomSqlReference")
    @Query(
        """
        SELECT b.id, w.title, b.source_activity_id, b.source_document_id, b.source_host_profile_id,
            b.owner_id, w.updated_at_epoch_millis, w.document_revision AS local_revision,
            b.merged_local_revision, b.merged_target_document_id
        FROM canvas_branch b JOIN canvas_saved_work w ON w.id = b.id
        WHERE b.source_document_id IN (:sourceDocumentIds) AND b.owner_id = :ownerId AND w.owner_id = :ownerId AND w.kind = 'DRAFT'
            AND EXISTS (SELECT 1 FROM json_each(w.participants_json) participant
                WHERE json_extract(participant.value, '$.id') = :hostProfileId)
            AND (b.merged_local_revision IS NULL OR w.document_revision > b.merged_local_revision
                OR COALESCE(b.merged_target_document_id, b.source_document_id) != :targetDocumentId)
        ORDER BY w.updated_at_epoch_millis DESC, b.id DESC LIMIT 32
        """,
    )
    abstract fun observeEligible(
        sourceDocumentIds: List<String>,
        targetDocumentId: String,
        ownerId: String,
        hostProfileId: String,
    ): Flow<List<CanvasBranchSummaryEntity>>

    // Bundled SQLite's JSON1 json_each builtin is verified by real Room original-host membership tests.
    @Suppress("AndroidUnresolvedRoomSqlReference")
    @Query(
        """
        SELECT EXISTS(SELECT 1 FROM canvas_branch b JOIN canvas_saved_work w ON w.id = b.id
            WHERE b.id = :id AND b.owner_id = :ownerId AND w.owner_id = :ownerId AND w.kind = 'DRAFT'
                AND EXISTS (SELECT 1 FROM json_each(w.participants_json) participant
                    WHERE json_extract(participant.value, '$.id') = :hostProfileId))
        """,
    )
    abstract suspend fun allowsHost(
        id: String,
        ownerId: String,
        hostProfileId: String,
    ): Boolean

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
        UPDATE canvas_branch SET merged_local_revision = :localRevision, merged_shared_revision = :sharedRevision,
            merged_target_document_id = COALESCE(:targetDocumentId, source_document_id)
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
        targetDocumentId: String? = null,
    ): Int
}
