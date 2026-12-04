package com.kotlinfoundation.koko.data.source.local.canvas

import com.kotlinfoundation.koko.domain.model.canvas.CanvasConnectFour
import com.kotlinfoundation.koko.domain.model.canvas.CanvasContent
import com.kotlinfoundation.koko.domain.model.canvas.CanvasCrop
import com.kotlinfoundation.koko.domain.model.canvas.CanvasDocument
import com.kotlinfoundation.koko.domain.model.canvas.CanvasElement
import com.kotlinfoundation.koko.domain.model.canvas.CanvasInkNib
import com.kotlinfoundation.koko.domain.model.canvas.CanvasPhotoAdjustments
import com.kotlinfoundation.koko.domain.model.canvas.CanvasShapeKind
import com.kotlinfoundation.koko.domain.model.canvas.CanvasWidget

internal fun CanvasDocument.asDto() = CanvasDocumentDto(id, revision, generation, elements.map { it.asDto() }, title)

internal fun CanvasDocumentDto.asDomain() = CanvasDocument(id, revision, generation, elements.map { it.asDomain() }, title)

internal fun CanvasElement.asDto() =
    CanvasElementDto(id, authorId, bounds.asDto(), content.asDto(), rotationDegrees, zIndex, version, groupId)

internal fun CanvasElementDto.asDomain() =
    CanvasElement(id, authorId, bounds.asDomain(), content.asDomain(), rotationDegrees, zIndex, version, groupId)

internal fun CanvasContent.asDto(): CanvasContentDto =
    when (this) {
        is CanvasContent.Ink -> {
            CanvasContentDto(
                "ink",
                points = points.map { it.asDto() },
                colorArgb = colorArgb,
                width = width,
                nib = nib.takeUnless { it == CanvasInkNib.PEN }?.name,
                breaks = breaks,
            )
        }

        is CanvasContent.Text -> {
            CanvasContentDto("text", text = text, colorArgb = colorArgb, fontSize = fontSize)
        }

        is CanvasContent.Note -> {
            CanvasContentDto("note", text = text, colorArgb = colorArgb)
        }

        is CanvasContent.Photo -> {
            CanvasContentDto(
                "photo",
                assetId = assetId,
                crop = crop.asDto(),
                photoAdjustments = adjustments.takeUnless { it == CanvasPhotoAdjustments() }?.asDto(),
            )
        }

        is CanvasContent.FileCard -> {
            CanvasContentDto("file", assetId = assetId, name = name, mimeType = mimeType, sizeBytes = sizeBytes)
        }

        is CanvasContent.Shape -> {
            CanvasContentDto(
                "shape",
                shape = kind.name,
                fillArgb = fillArgb,
                strokeArgb = strokeArgb,
                strokeWidth = strokeWidth,
            )
        }

        is CanvasContent.Frame -> {
            CanvasContentDto("frame", text = title)
        }

        is CanvasContent.Widget -> {
            CanvasContentDto("widget", widget = widget.asDto())
        }

        is CanvasContent.Activity -> {
            CanvasContentDto("activity", activityId = activityId, activityKind = kind)
        }
    }

internal fun CanvasContentDto.asDomain(): CanvasContent =
    when (kind) {
        "ink" -> {
            CanvasContent.Ink(
                points.map { it.asDomain() },
                requiredCanvasField(colorArgb),
                requiredCanvasField(width),
                nib = nib?.let(CanvasInkNib::valueOf) ?: CanvasInkNib.PEN,
                breaks = breaks,
            )
        }

        "text" -> {
            CanvasContent.Text(requiredCanvasField(text), requiredCanvasField(colorArgb), requiredCanvasField(fontSize))
        }

        "note" -> {
            CanvasContent.Note(requiredCanvasField(text), requiredCanvasField(colorArgb))
        }

        "photo" -> {
            CanvasContent.Photo(
                requiredCanvasField(assetId),
                crop?.asDomain() ?: CanvasCrop(),
                photoAdjustments?.asDomain() ?: CanvasPhotoAdjustments(),
            )
        }

        "file" -> {
            CanvasContent.FileCard(
                requiredCanvasField(assetId),
                requiredCanvasField(name),
                requiredCanvasField(mimeType),
                requiredCanvasField(sizeBytes),
            )
        }

        "shape" -> {
            CanvasContent.Shape(
                CanvasShapeKind.valueOf(requiredCanvasField(shape)),
                requiredCanvasField(fillArgb),
                requiredCanvasField(strokeArgb),
                requiredCanvasField(strokeWidth),
            )
        }

        "frame" -> {
            CanvasContent.Frame(requiredCanvasField(text))
        }

        "widget" -> {
            CanvasContent.Widget(requiredCanvasField(widget).asDomain())
        }

        "activity" -> {
            CanvasContent.Activity(requiredCanvasField(activityId), requiredCanvasField(activityKind))
        }

        else -> {
            error("This canvas object needs a newer Huddle app.")
        }
    }

internal fun CanvasWidget.asDto(): CanvasWidgetDto =
    when (this) {
        is CanvasWidget.Vote -> CanvasWidgetDto("vote", question = question, options = options, votes = votes)
        is CanvasWidget.Timer -> CanvasWidgetDto("timer", durationSeconds = durationSeconds, startedAtMillis = startedAtMillis)
        is CanvasWidget.Dice -> CanvasWidgetDto("dice", value = value)
        is CanvasWidget.Sticker -> CanvasWidgetDto("sticker", emoji = emoji)
        is CanvasConnectFour -> CanvasWidgetDto("connect_four", players = players, moves = moves)
    }

internal fun CanvasWidgetDto.asDomain(): CanvasWidget =
    when (kind) {
        "vote" -> CanvasWidget.Vote(requiredCanvasField(question), options, votes)
        "timer" -> CanvasWidget.Timer(requiredCanvasField(durationSeconds), startedAtMillis)
        "dice" -> CanvasWidget.Dice(requiredCanvasField(value))
        "sticker" -> CanvasWidget.Sticker(requiredCanvasField(emoji))
        "connect_four" -> CanvasConnectFour(players, moves)
        else -> error("This widget needs a newer Huddle app.")
    }

internal fun <T : Any> requiredCanvasField(value: T?): T = requireNotNull(value) { "Canvas data is missing a required field." }
