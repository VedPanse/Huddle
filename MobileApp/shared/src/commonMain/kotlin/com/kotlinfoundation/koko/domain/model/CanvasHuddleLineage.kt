package com.kotlinfoundation.koko.domain.model

import com.kotlinfoundation.koko.domain.model.canvas.CanvasDocument
import com.kotlinfoundation.koko.domain.model.drawing.requireValidDrawingId

/** An actual accepted archive checkpoint from which a new huddle inherited its document. */
data class CanvasHuddleAncestor(
    val documentId: String,
    val generation: Long,
    val revision: Long,
    val checkpointSha256: String,
) {
    init {
        requireValidDrawingId(documentId)
        require(generation in 0..revision) { "Invalid huddle ancestry checkpoint." }
        require(
            checkpointSha256.length == CanvasAssetLimits.SHA256_HEX_LENGTH &&
                checkpointSha256.all { it in '0'..'9' || it in 'a'..'f' },
        ) {
            "Invalid huddle ancestry digest."
        }
    }
}

/** Locally recorded lineage from the current admitted host, never inferred from a discovered profile. */
data class CanvasHuddleLineage(
    val id: String,
    val ownerId: String,
    val hostProfileId: String,
    val ancestors: List<CanvasHuddleAncestor>,
    val createdAtEpochMillis: Long,
) {
    init {
        listOf(id, ownerId, hostProfileId).forEach(::requireValidDrawingId)
        require(createdAtEpochMillis >= 0) { "Invalid huddle ancestry date." }
        require(ancestors.size <= CanvasHuddleLineageLimits.MAX_ANCESTORS) { "This huddle has reached its restart ancestry limit." }
        val ids = ancestors.map { it.documentId }
        require(id !in ids && ids.distinct().size == ids.size) { "Huddle ancestry cannot contain a cycle." }
        require(
            ancestors.zipWithNext().all { (newer, older) ->
                newer.generation >= older.generation && newer.revision >= older.revision
            },
        ) {
            "Huddle ancestry checkpoints must retain their original counters."
        }
    }

    val sourceDocumentIds: List<String>
        get() =
            buildList {
                add(id)
                ancestors.forEach { add(it.documentId) }
            }

    fun ancestor(documentId: String): CanvasHuddleAncestor? = ancestors.firstOrNull { it.documentId == documentId }

    /** Restarting changes identity, while the source's revision and Clear generation stay monotonic. */
    fun requireCompatible(document: CanvasDocument) {
        require(document.id == id) { "The huddle ancestry belongs to another canvas." }
        ancestors.firstOrNull()?.let { source ->
            require(document.generation >= source.generation && document.revision >= source.revision) {
                "The restarted canvas is older than its source checkpoint."
            }
        }
    }
}

object CanvasHuddleLineageLimits {
    const val MAX_ANCESTORS = 32
    const val MAX_ENCODED_BYTES = 32 * 1024
}
