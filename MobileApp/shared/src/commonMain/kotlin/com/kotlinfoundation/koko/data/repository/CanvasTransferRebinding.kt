package com.kotlinfoundation.koko.data.repository

import com.kotlinfoundation.koko.data.source.local.dao.CanvasTransferCheckpointDao
import com.kotlinfoundation.koko.data.source.local.entity.CanvasTransferCheckpointEntity
import com.kotlinfoundation.koko.data.source.local.entity.toEntity
import com.kotlinfoundation.koko.data.source.local.entity.toModel
import com.kotlinfoundation.koko.domain.model.CanvasTransferLimits
import com.kotlinfoundation.koko.domain.model.CanvasTransferResource
import com.kotlinfoundation.koko.domain.model.CanvasTransferScope

/** Caller-validated ancestry is necessary but never sufficient without matching pinned file identity. */
internal class CanvasTransferRebinding(
    private val checkpoints: CanvasTransferCheckpointDao,
) {
    suspend fun rebind(
        from: CanvasTransferScope,
        to: CanvasTransferScope,
        resources: List<CanvasTransferResource>,
        nowMillis: Long,
    ): Int {
        require(from.ownerProfileId == to.ownerProfileId && from.generation == to.generation) {
            "A changed owner or cleared canvas cannot inherit download consent."
        }
        if (from == to) return 0
        val rows = checkpoints.getAll()
        val withinCount = rows.size <= CanvasTransferLimits.MAX_PENDING
        val withinBytes = rows.sumOf { it.totalBytes.toLong() } <= CanvasTransferLimits.MAX_RESERVED_BYTES
        require(withinCount && withinBytes) { "Saved file downloads exceed their storage budget." }
        val original = rows.filter { it.matches(from) }
        val kept = mutableListOf<CanvasTransferCheckpointEntity>()
        val removed = original.map { it.id }.toMutableList()
        val expected = original.toMutableList()
        for (row in original) {
            val current = row.toModel()
            if (resources.any { hasPinnedResource(current.resource, it) }) {
                val duplicate = rows.firstOrNull { it.matches(to) && it.assetId == row.assetId && it.id != row.id }
                val selected = preferredCheckpoint(row, duplicate, current.resource)
                if (duplicate != null) {
                    expected += duplicate
                    removed += duplicate.id
                }
                kept +=
                    selected
                        .toModel()
                        .copy(
                            scope = to,
                            resource = current.resource,
                            sourcePeerId = to.hostProfileId,
                            updatedAtEpochMillis = maxOf(nowMillis, selected.updatedAtEpochMillis),
                        ).toEntity()
            }
        }
        val keptIds = kept.map { it.id }.toSet()
        checkpoints.replace(expected.distinctBy { it.id }, kept, removed.distinct().filterNot { it in keptIds })
        return kept.size
    }

    private fun preferredCheckpoint(
        original: CanvasTransferCheckpointEntity,
        duplicate: CanvasTransferCheckpointEntity?,
        resource: CanvasTransferResource,
    ): CanvasTransferCheckpointEntity =
        duplicate?.takeIf { hasPinnedResource(resource, it.toModel().resource) && it.receivedBytes >= original.receivedBytes } ?: original

    private fun hasPinnedResource(
        current: CanvasTransferResource,
        other: CanvasTransferResource,
    ): Boolean = current.sha256 != null && other.sha256 == current.sha256 && current.matches(other)
}
