package com.kotlinfoundation.koko.data.source.local.canvas

import com.kotlinfoundation.koko.domain.model.canvas.CanvasCommand
import com.kotlinfoundation.koko.domain.model.canvas.CanvasMergeChange
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

@Serializable
internal data class CanvasMergeCommandDto(
    @SerialName("document_id") val documentId: String,
    @SerialName("generation") val generation: Long,
    @SerialName("revision") val revision: Long,
    @SerialName("changes") val changes: List<CanvasMergeChangeDto>,
)

@Serializable
internal data class CanvasMergeChangeDto(
    @SerialName("kind") val kind: String,
    @SerialName("element") val element: CanvasElementDto? = null,
    @SerialName("element_id") val elementId: String? = null,
    @SerialName("version") val version: Long? = null,
)

internal fun CanvasCommand.Merge.asMergeDto(): CanvasMergeCommandDto =
    CanvasMergeCommandDto(documentId, expectedGeneration, expectedRevision, changes.map { it.asDto() })

internal fun CanvasMergeCommandDto.asDomain(): CanvasCommand.Merge =
    CanvasCommand.Merge(documentId, generation, revision, changes.map { it.asDomain() })

private fun CanvasMergeChange.asDto(): CanvasMergeChangeDto =
    when (this) {
        is CanvasMergeChange.Add -> CanvasMergeChangeDto("add", element = element.asDto())
        is CanvasMergeChange.Update -> CanvasMergeChangeDto("update", element = element.asDto(), version = expectedVersion)
        is CanvasMergeChange.Delete -> CanvasMergeChangeDto("delete", elementId = elementId, version = expectedVersion)
        is CanvasMergeChange.Restore -> CanvasMergeChangeDto("restore", element = element.asDto(), version = baseVersion)
    }

private fun CanvasMergeChangeDto.asDomain(): CanvasMergeChange =
    when (kind) {
        "add" -> CanvasMergeChange.Add(requiredCanvasField(element).asDomain())
        "update" -> CanvasMergeChange.Update(requiredCanvasField(version), requiredCanvasField(element).asDomain())
        "delete" -> CanvasMergeChange.Delete(requiredCanvasField(elementId), requiredCanvasField(version))
        "restore" -> CanvasMergeChange.Restore(requiredCanvasField(version), requiredCanvasField(element).asDomain())
        else -> error("This offline merge needs a newer Huddle app.")
    }
