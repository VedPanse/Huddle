package com.kotlinfoundation.koko.data.source.local.canvas

import com.kotlinfoundation.koko.domain.model.canvas.CanvasPhotoAdjustments
import com.kotlinfoundation.koko.domain.model.canvas.CanvasPhotoFilter
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

@Serializable
internal data class CanvasPhotoAdjustmentsDto(
    @SerialName("brightness") val brightness: Double = 0.0,
    @SerialName("contrast") val contrast: Double = 1.0,
    @SerialName("saturation") val saturation: Double = 1.0,
    @SerialName("warmth") val warmth: Double = 0.0,
    @SerialName("filter") val filter: String = CanvasPhotoFilter.ORIGINAL.name,
)

internal fun CanvasPhotoAdjustments.asDto() = CanvasPhotoAdjustmentsDto(brightness, contrast, saturation, warmth, filter.name)

internal fun CanvasPhotoAdjustmentsDto.asDomain(): CanvasPhotoAdjustments {
    val selectedFilter =
        requireNotNull(CanvasPhotoFilter.entries.firstOrNull { it.name == filter }) { "This photo filter needs a newer Huddle app." }
    return CanvasPhotoAdjustments(brightness, contrast, saturation, warmth, selectedFilter)
}
