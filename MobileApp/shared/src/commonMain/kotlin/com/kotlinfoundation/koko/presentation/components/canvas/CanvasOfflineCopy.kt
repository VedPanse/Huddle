package com.kotlinfoundation.koko.presentation.components.canvas

import androidx.compose.runtime.Composable
import com.kotlinfoundation.koko.generated.resources.Res
import com.kotlinfoundation.koko.generated.resources.canvas_offline_add_change
import com.kotlinfoundation.koko.generated.resources.canvas_offline_apply
import com.kotlinfoundation.koko.generated.resources.canvas_offline_applying
import com.kotlinfoundation.koko.generated.resources.canvas_offline_choose_hint
import com.kotlinfoundation.koko.generated.resources.canvas_offline_cleared
import com.kotlinfoundation.koko.generated.resources.canvas_offline_conflict_add
import com.kotlinfoundation.koko.generated.resources.canvas_offline_conflict_delete_edit
import com.kotlinfoundation.koko.generated.resources.canvas_offline_conflict_deleted
import com.kotlinfoundation.koko.generated.resources.canvas_offline_conflict_edit
import com.kotlinfoundation.koko.generated.resources.canvas_offline_conflict_protected
import com.kotlinfoundation.koko.generated.resources.canvas_offline_conflict_revision
import com.kotlinfoundation.koko.generated.resources.canvas_offline_copy_name
import com.kotlinfoundation.koko.generated.resources.canvas_offline_create
import com.kotlinfoundation.koko.generated.resources.canvas_offline_current
import com.kotlinfoundation.koko.generated.resources.canvas_offline_current_hint
import com.kotlinfoundation.koko.generated.resources.canvas_offline_default_name
import com.kotlinfoundation.koko.generated.resources.canvas_offline_delete_change
import com.kotlinfoundation.koko.generated.resources.canvas_offline_dismiss
import com.kotlinfoundation.koko.generated.resources.canvas_offline_edit_change
import com.kotlinfoundation.koko.generated.resources.canvas_offline_empty
import com.kotlinfoundation.koko.generated.resources.canvas_offline_finish_review
import com.kotlinfoundation.koko.generated.resources.canvas_offline_intro
import com.kotlinfoundation.koko.generated.resources.canvas_offline_keep_shared
import com.kotlinfoundation.koko.generated.resources.canvas_offline_limit
import com.kotlinfoundation.koko.generated.resources.canvas_offline_local_value
import com.kotlinfoundation.koko.generated.resources.canvas_offline_new_object
import com.kotlinfoundation.koko.generated.resources.canvas_offline_next
import com.kotlinfoundation.koko.generated.resources.canvas_offline_no_changes
import com.kotlinfoundation.koko.generated.resources.canvas_offline_page
import com.kotlinfoundation.koko.generated.resources.canvas_offline_pending
import com.kotlinfoundation.koko.generated.resources.canvas_offline_previous
import com.kotlinfoundation.koko.generated.resources.canvas_offline_refresh
import com.kotlinfoundation.koko.generated.resources.canvas_offline_rejoin
import com.kotlinfoundation.koko.generated.resources.canvas_offline_removed
import com.kotlinfoundation.koko.generated.resources.canvas_offline_restore_change
import com.kotlinfoundation.koko.generated.resources.canvas_offline_return
import com.kotlinfoundation.koko.generated.resources.canvas_offline_review
import com.kotlinfoundation.koko.generated.resources.canvas_offline_review_title
import com.kotlinfoundation.koko.generated.resources.canvas_offline_selected
import com.kotlinfoundation.koko.generated.resources.canvas_offline_shared_value
import com.kotlinfoundation.koko.generated.resources.canvas_offline_stale
import com.kotlinfoundation.koko.generated.resources.canvas_offline_unresolved
import com.kotlinfoundation.koko.generated.resources.canvas_offline_use_copy
import com.kotlinfoundation.koko.generated.resources.canvas_offline_working
import org.jetbrains.compose.resources.StringResource
import org.jetbrains.compose.resources.stringResource

/** Copy stays beside the offline inspector rather than enlarging the main canvas copy catalogue. */
internal enum class CanvasOfflineCopy(
    val resource: StringResource,
) {
    Intro(Res.string.canvas_offline_intro),
    CopyName(Res.string.canvas_offline_copy_name),
    DefaultName(Res.string.canvas_offline_default_name),
    Create(Res.string.canvas_offline_create),
    Current(Res.string.canvas_offline_current),
    CurrentHint(Res.string.canvas_offline_current_hint),
    Return(Res.string.canvas_offline_return),
    Pending(Res.string.canvas_offline_pending),
    Empty(Res.string.canvas_offline_empty),
    Review(Res.string.canvas_offline_review),
    Rejoin(Res.string.canvas_offline_rejoin),
    ReviewTitle(Res.string.canvas_offline_review_title),
    Selected(Res.string.canvas_offline_selected),
    Unresolved(Res.string.canvas_offline_unresolved),
    KeepShared(Res.string.canvas_offline_keep_shared),
    UseCopy(Res.string.canvas_offline_use_copy),
    ChooseHint(Res.string.canvas_offline_choose_hint),
    Refresh(Res.string.canvas_offline_refresh),
    Apply(Res.string.canvas_offline_apply),
    Applying(Res.string.canvas_offline_applying),
    FinishReview(Res.string.canvas_offline_finish_review),
    Dismiss(Res.string.canvas_offline_dismiss),
    Stale(Res.string.canvas_offline_stale),
    Cleared(Res.string.canvas_offline_cleared),
    Limit(Res.string.canvas_offline_limit),
    SharedValue(Res.string.canvas_offline_shared_value),
    LocalValue(Res.string.canvas_offline_local_value),
    Removed(Res.string.canvas_offline_removed),
    NewObject(Res.string.canvas_offline_new_object),
    AddChange(Res.string.canvas_offline_add_change),
    EditChange(Res.string.canvas_offline_edit_change),
    DeleteChange(Res.string.canvas_offline_delete_change),
    RestoreChange(Res.string.canvas_offline_restore_change),
    ConflictAdd(Res.string.canvas_offline_conflict_add),
    ConflictEdit(Res.string.canvas_offline_conflict_edit),
    ConflictDeleted(Res.string.canvas_offline_conflict_deleted),
    ConflictDeleteEdit(Res.string.canvas_offline_conflict_delete_edit),
    ConflictRevision(Res.string.canvas_offline_conflict_revision),
    ConflictProtected(Res.string.canvas_offline_conflict_protected),
    Page(Res.string.canvas_offline_page),
    Previous(Res.string.canvas_offline_previous),
    Next(Res.string.canvas_offline_next),
    NoChanges(Res.string.canvas_offline_no_changes),
    Working(Res.string.canvas_offline_working),
}

@Composable
internal fun offlineText(
    copy: CanvasOfflineCopy,
    vararg arguments: Any,
): String = stringResource(copy.resource, *arguments)
