package com.kotlinfoundation.koko.data.source.local.canvas

import com.kotlinfoundation.koko.domain.model.canvas.CanvasBounds
import com.kotlinfoundation.koko.domain.model.canvas.CanvasCrop
import com.kotlinfoundation.koko.domain.model.canvas.CanvasPoint
import com.kotlinfoundation.koko.domain.model.canvas.CanvasTransform

internal fun CanvasPoint.asDto() = CanvasPointDto(x, y)

internal fun CanvasPointDto.asDomain() = CanvasPoint(x, y)

internal fun CanvasBounds.asDto() = CanvasBoundsDto(x, y, width, height)

internal fun CanvasBoundsDto.asDomain() = CanvasBounds(x, y, width, height)

internal fun CanvasCrop.asDto() = CanvasCropDto(left, top, right, bottom)

internal fun CanvasCropDto.asDomain() = CanvasCrop(left, top, right, bottom)

internal fun CanvasTransform.asDto() = CanvasTransformDto(translationX, translationY, scale, rotationDegrees, pivot.asDto())

internal fun CanvasTransformDto.asDomain() = CanvasTransform(translationX, translationY, scale, rotationDegrees, pivot.asDomain())
