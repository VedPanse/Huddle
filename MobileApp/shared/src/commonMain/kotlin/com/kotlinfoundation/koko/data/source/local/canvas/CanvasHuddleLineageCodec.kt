package com.kotlinfoundation.koko.data.source.local.canvas

import com.kotlinfoundation.koko.domain.model.CanvasHuddleAncestor
import com.kotlinfoundation.koko.domain.model.CanvasHuddleLineageLimits
import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/** The bounded body is shared by durable rows and authenticated snapshot lineage blobs. */
object CanvasHuddleLineageCodec {
    const val SCHEMA_VERSION = 1

    @OptIn(ExperimentalSerializationApi::class)
    private val json =
        Json {
            ignoreUnknownKeys = false
            exceptionsWithDebugInfo = false
        }

    fun encode(ancestors: List<CanvasHuddleAncestor>): String {
        require(ancestors.size <= CanvasHuddleLineageLimits.MAX_ANCESTORS) { "This huddle has reached its restart ancestry limit." }
        return bounded(json.encodeToString(LineageEnvelope(SCHEMA_VERSION, ancestors.map { it.asDto() })))
    }

    fun decode(source: String): List<CanvasHuddleAncestor> {
        val value = json.decodeFromString<LineageEnvelope>(bounded(source))
        require(value.schemaVersion == SCHEMA_VERSION) { "This huddle ancestry needs a newer Huddle app." }
        require(value.ancestors.size <= CanvasHuddleLineageLimits.MAX_ANCESTORS) { "This huddle has too many restart ancestors." }
        return value.ancestors.map { it.asDomain() }
    }

    private fun bounded(source: String): String =
        source.also {
            require(
                it.length <= CanvasHuddleLineageLimits.MAX_ENCODED_BYTES &&
                    it.encodeToByteArray().size <= CanvasHuddleLineageLimits.MAX_ENCODED_BYTES,
            ) { "The huddle ancestry is too large." }
        }
}

@Serializable
private data class LineageEnvelope(
    @SerialName("schema_version") val schemaVersion: Int,
    @SerialName("ancestors") val ancestors: List<LineageAncestorDto>,
)

@Serializable
private data class LineageAncestorDto(
    @SerialName("document_id") val documentId: String,
    @SerialName("generation") val generation: Long,
    @SerialName("revision") val revision: Long,
    @SerialName("checkpoint_sha256") val checkpointSha256: String,
)

private fun CanvasHuddleAncestor.asDto() = LineageAncestorDto(documentId, generation, revision, checkpointSha256)

private fun LineageAncestorDto.asDomain() = CanvasHuddleAncestor(documentId, generation, revision, checkpointSha256)
