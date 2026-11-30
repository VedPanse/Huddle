package com.kotlinfoundation.koko.domain.canvas

import com.kotlinfoundation.koko.domain.model.canvas.CanvasConnectFour
import com.kotlinfoundation.koko.domain.model.canvas.CanvasContent
import com.kotlinfoundation.koko.domain.model.canvas.CanvasElement
import com.kotlinfoundation.koko.domain.model.canvas.CanvasMergeChange
import com.kotlinfoundation.koko.domain.model.canvas.CanvasWidget

/** Shared proposal/authority checks keep offline editing out of protected gameplay state. */
internal object CanvasMergeContentPolicy {
    fun update(
        base: CanvasElement?,
        local: CanvasElement,
        remote: CanvasElement,
        conflicting: Boolean,
    ): CanvasMergeChange.Update? {
        val ordinaryConflict = !conflicting || (ordinary(local.content) && ordinary(remote.content))
        val localAdditionAllowed = base != null || canAdd(local.content)
        return if (canEdit(remote.content, local.content) && ordinaryConflict && localAdditionAllowed) {
            CanvasMergeChange.Update(remote.version, local.copy(authorId = remote.authorId, version = remote.version))
        } else {
            null
        }
    }

    fun restore(
        base: CanvasElement,
        local: CanvasElement,
    ): CanvasMergeChange.Restore? =
        if (ordinary(base.content) && ordinary(local.content) && canEdit(base.content, local.content)) {
            CanvasMergeChange.Restore(base.version, local.copy(authorId = base.authorId, version = base.version))
        } else {
            null
        }

    fun ordinary(content: CanvasContent): Boolean = content !is CanvasContent.Widget && content !is CanvasContent.Activity

    fun canDelete(content: CanvasContent): Boolean = content !is CanvasContent.Activity

    fun canAdd(content: CanvasContent): Boolean {
        if (content is CanvasContent.Activity) return false
        return when (val widget = (content as? CanvasContent.Widget)?.widget) {
            is CanvasWidget.Vote -> widget.votes.isEmpty()
            is CanvasWidget.Timer -> widget.startedAtMillis == null
            is CanvasWidget.Dice -> widget.value == 1
            is CanvasConnectFour -> widget.players.isEmpty() && widget.moves.isEmpty()
            is CanvasWidget.Sticker, null -> true
        }
    }

    fun canEdit(
        before: CanvasContent,
        after: CanvasContent,
    ): Boolean =
        when {
            before::class != after::class -> false
            before is CanvasContent.Activity -> before == after
            else -> canEditWidget(before, after)
        }

    private fun canEditWidget(
        before: CanvasContent,
        after: CanvasContent,
    ): Boolean =
        try {
            CanvasWidgetPolicy.validateEdit(before, after)
            true
        } catch (_: IllegalArgumentException) {
            false
        }
}
