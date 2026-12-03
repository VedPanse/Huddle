package com.kotlinfoundation.koko.data.repository

import com.kotlinfoundation.koko.data.source.local.dao.CanvasTransferCheckpointDao
import com.kotlinfoundation.koko.data.source.local.entity.CanvasTransferCheckpointEntity
import com.kotlinfoundation.koko.data.source.local.entity.toModel
import com.kotlinfoundation.koko.domain.model.CanvasHuddleLineageLimits
import com.kotlinfoundation.koko.domain.model.CanvasTransferLimits
import com.kotlinfoundation.koko.domain.model.CanvasTransferResource
import com.kotlinfoundation.koko.domain.model.CanvasTransferScope

/** Rebinding is triggered only by accepted native admission plus host-authenticated ancestry, never discovery. */
internal class CanvasTransferAdmission(
    private val checkpoints: CanvasTransferCheckpointDao,
) {
    suspend fun reconcile(
        scope: CanvasTransferScope,
        resources: List<CanvasTransferResource>,
        ancestorDocumentIds: List<String>,
        nowMillis: Long,
    ) {
        require(ancestorDocumentIds.size <= CanvasHuddleLineageLimits.MAX_ANCESTORS) { "Invalid saved-download ancestry." }
        val rows = checkpoints.getAll()
        val withinCount = rows.size <= CanvasTransferLimits.MAX_PENDING
        val withinBytes = rows.sumOf { it.totalBytes.toLong() } <= CanvasTransferLimits.MAX_RESERVED_BYTES
        require(withinCount && withinBytes) { "Saved file downloads exceed their storage budget." }
        val owned = rows.filter { it.ownerProfileId == scope.ownerProfileId }
        val ancestors = owned.filter { mayRebind(it, scope, ancestorDocumentIds) }
        val obsolete = owned.filterNot { it.matches(scope) || it in ancestors }
        checkpoints.replace(obsolete, emptyList(), obsolete.map { it.id })
        for ((previous, candidates) in ancestors.groupBy { it.toModel().scope }) {
            val pinnedResources =
                candidates.mapNotNull { candidate ->
                    val pinned = candidate.toModel().resource
                    resources.firstOrNull { pinned.matches(it) }?.copy(sha256 = pinned.sha256)
                }
            CanvasTransferRebinding(checkpoints).rebind(previous, scope, pinnedResources, nowMillis)
        }
    }

    private fun mayRebind(
        row: CanvasTransferCheckpointEntity,
        scope: CanvasTransferScope,
        ancestors: List<String>,
    ): Boolean = row.generation == scope.generation && row.documentId in ancestors && !row.matches(scope)
}
