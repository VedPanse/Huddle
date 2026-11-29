package com.kotlinfoundation.koko.data.source.local.canvas

import com.kotlinfoundation.koko.data.source.remote.drawing.DrawingProtocol
import com.kotlinfoundation.koko.data.source.remote.response.drawing.DrawingBoardResponse
import com.kotlinfoundation.koko.domain.model.canvas.CanvasDocument
import com.kotlinfoundation.koko.domain.model.canvas.CanvasLimits
import com.kotlinfoundation.koko.domain.model.canvas.CanvasOperation
import com.kotlinfoundation.koko.domain.model.canvas.DrawGuessProjection
import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject

/** Versioned storage/wire boundary. Checkpoints can be chunked; photos/files are separate assets. */
object CanvasDocumentCodec {
    const val SCHEMA_VERSION = 1

    @OptIn(ExperimentalSerializationApi::class)
    private val json =
        Json {
            ignoreUnknownKeys = false
            encodeDefaults = false
            explicitNulls = false
            allowSpecialFloatingPointValues = false
            exceptionsWithDebugInfo = false
        }

    fun encode(document: CanvasDocument): String =
        bounded(json.encodeToString(DocumentEnvelopeDto(SCHEMA_VERSION, document.asDto())), CanvasLimits.MAX_CHECKPOINT_BYTES)

    /** Old stroke-only JSON remains readable, mapped into its original 1024 × 768 world region. */
    fun decode(
        source: String,
        legacyId: String = "canvas",
    ): CanvasDocument {
        bounded(source, CanvasLimits.MAX_CHECKPOINT_BYTES)
        val objectValue = json.parseToJsonElement(source) as? JsonObject ?: error("Invalid canvas document.")
        if ("schema_version" !in objectValue) {
            require(source.encodeToByteArray().size <= DrawingProtocol.MAX_FRAME_BYTES) { "The legacy drawing is too large." }
            return CanvasDocument.fromLegacy(DrawingProtocol.json.decodeFromString<DrawingBoardResponse>(source).asDomain(), legacyId)
        }
        val envelope = json.decodeFromString<DocumentEnvelopeDto>(source)
        require(envelope.schemaVersion == SCHEMA_VERSION) { "This canvas version needs a newer Huddle app." }
        return envelope.document.asDomain()
    }

    fun encodeOperation(operation: CanvasOperation): String =
        bounded(
            json.encodeToString(
                OperationEnvelopeDto(SCHEMA_VERSION, CanvasOperationDto(operation.id, operation.generation, operation.command.asDto())),
            ),
            CanvasLimits.MAX_OPERATION_BYTES,
        )

    fun decodeOperation(source: String): CanvasOperation {
        bounded(source, CanvasLimits.MAX_OPERATION_BYTES)
        val envelope = json.decodeFromString<OperationEnvelopeDto>(source)
        require(envelope.schemaVersion == SCHEMA_VERSION) { "This canvas operation needs a newer Huddle app." }
        return envelope.operation.let { CanvasOperation(it.id, it.generation, it.command.asDomain()) }
    }

    /** Encode only an already recipient-filtered view, never the private game's words/state. */
    fun encodeProjection(projection: DrawGuessProjection): String =
        bounded(json.encodeToString(ProjectionEnvelopeDto(SCHEMA_VERSION, projection.asDto())), CanvasLimits.MAX_CHECKPOINT_BYTES)

    fun decodeProjection(source: String): DrawGuessProjection {
        bounded(source, CanvasLimits.MAX_CHECKPOINT_BYTES)
        val envelope = json.decodeFromString<ProjectionEnvelopeDto>(source)
        require(envelope.schemaVersion == SCHEMA_VERSION) { "This game version needs a newer Huddle app." }
        return envelope.projection.asDomain()
    }

    private fun bounded(
        source: String,
        limit: Int,
    ): String =
        source.also {
            require(it.length <= limit && it.encodeToByteArray().size <= limit) { "The canvas data exceeds its size limit." }
        }
}
