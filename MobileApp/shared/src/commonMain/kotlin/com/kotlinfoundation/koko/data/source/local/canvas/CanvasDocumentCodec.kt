package com.kotlinfoundation.koko.data.source.local.canvas

import com.kotlinfoundation.koko.data.source.remote.drawing.DrawingProtocol
import com.kotlinfoundation.koko.data.source.remote.response.drawing.DrawingBoardResponse
import com.kotlinfoundation.koko.domain.model.canvas.CanvasBounds
import com.kotlinfoundation.koko.domain.model.canvas.CanvasCommand
import com.kotlinfoundation.koko.domain.model.canvas.CanvasContent
import com.kotlinfoundation.koko.domain.model.canvas.CanvasCrop
import com.kotlinfoundation.koko.domain.model.canvas.CanvasDocument
import com.kotlinfoundation.koko.domain.model.canvas.CanvasElement
import com.kotlinfoundation.koko.domain.model.canvas.CanvasLimits
import com.kotlinfoundation.koko.domain.model.canvas.CanvasOperation
import com.kotlinfoundation.koko.domain.model.canvas.CanvasPoint
import com.kotlinfoundation.koko.domain.model.canvas.CanvasShapeKind
import com.kotlinfoundation.koko.domain.model.canvas.CanvasTransform
import com.kotlinfoundation.koko.domain.model.canvas.CanvasVersion
import com.kotlinfoundation.koko.domain.model.canvas.CanvasWidget
import com.kotlinfoundation.koko.domain.model.canvas.CanvasWidgetAction
import com.kotlinfoundation.koko.domain.model.canvas.DrawGuessGuess
import com.kotlinfoundation.koko.domain.model.canvas.DrawGuessPhase
import com.kotlinfoundation.koko.domain.model.canvas.DrawGuessPlayer
import com.kotlinfoundation.koko.domain.model.canvas.DrawGuessProjection
import com.kotlinfoundation.koko.domain.model.canvas.DrawGuessRoundGallery
import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.decodeFromString
import kotlinx.serialization.encodeToString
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

private fun CanvasPoint.asDto() = CanvasPointDto(x, y)

private fun CanvasPointDto.asDomain() = CanvasPoint(x, y)

private fun CanvasBounds.asDto() = CanvasBoundsDto(x, y, width, height)

private fun CanvasBoundsDto.asDomain() = CanvasBounds(x, y, width, height)

private fun CanvasCrop.asDto() = CanvasCropDto(left, top, right, bottom)

private fun CanvasCropDto.asDomain() = CanvasCrop(left, top, right, bottom)

private fun CanvasDocument.asDto() = CanvasDocumentDto(id, revision, generation, elements.map { it.asDto() })

private fun CanvasDocumentDto.asDomain() = CanvasDocument(id, revision, generation, elements.map { it.asDomain() })

private fun CanvasElement.asDto() =
    CanvasElementDto(id, authorId, bounds.asDto(), content.asDto(), rotationDegrees, zIndex, version, groupId)

private fun CanvasElementDto.asDomain() =
    CanvasElement(id, authorId, bounds.asDomain(), content.asDomain(), rotationDegrees, zIndex, version, groupId)

private fun CanvasContent.asDto(): CanvasContentDto =
    when (this) {
        is CanvasContent.Ink -> {
            CanvasContentDto("ink", points = points.map { it.asDto() }, colorArgb = colorArgb, width = width)
        }

        is CanvasContent.Text -> {
            CanvasContentDto("text", text = text, colorArgb = colorArgb, fontSize = fontSize)
        }

        is CanvasContent.Note -> {
            CanvasContentDto("note", text = text, colorArgb = colorArgb)
        }

        is CanvasContent.Photo -> {
            CanvasContentDto("photo", assetId = assetId, crop = crop.asDto())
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

private fun CanvasContentDto.asDomain(): CanvasContent =
    when (kind) {
        "ink" -> {
            CanvasContent.Ink(points.map { it.asDomain() }, required(colorArgb), required(width))
        }

        "text" -> {
            CanvasContent.Text(required(text), required(colorArgb), required(fontSize))
        }

        "note" -> {
            CanvasContent.Note(required(text), required(colorArgb))
        }

        "photo" -> {
            CanvasContent.Photo(required(assetId), crop?.asDomain() ?: CanvasCrop())
        }

        "file" -> {
            CanvasContent.FileCard(required(assetId), required(name), required(mimeType), required(sizeBytes))
        }

        "shape" -> {
            CanvasContent.Shape(
                CanvasShapeKind.valueOf(required(shape)),
                required(fillArgb),
                required(strokeArgb),
                required(strokeWidth),
            )
        }

        "frame" -> {
            CanvasContent.Frame(required(text))
        }

        "widget" -> {
            CanvasContent.Widget(required(widget).asDomain())
        }

        "activity" -> {
            CanvasContent.Activity(required(activityId), required(activityKind))
        }

        else -> {
            error("This canvas object needs a newer Huddle app.")
        }
    }

private fun CanvasWidget.asDto(): CanvasWidgetDto =
    when (this) {
        is CanvasWidget.Vote -> CanvasWidgetDto("vote", question = question, options = options, votes = votes)
        is CanvasWidget.Timer -> CanvasWidgetDto("timer", durationSeconds = durationSeconds, startedAtMillis = startedAtMillis)
        is CanvasWidget.Dice -> CanvasWidgetDto("dice", value = value)
        is CanvasWidget.Sticker -> CanvasWidgetDto("sticker", emoji = emoji)
    }

private fun CanvasWidgetDto.asDomain(): CanvasWidget =
    when (kind) {
        "vote" -> CanvasWidget.Vote(required(question), options, votes)
        "timer" -> CanvasWidget.Timer(required(durationSeconds), startedAtMillis)
        "dice" -> CanvasWidget.Dice(required(value))
        "sticker" -> CanvasWidget.Sticker(required(emoji))
        else -> error("This widget needs a newer Huddle app.")
    }

private fun CanvasTransform.asDto() = CanvasTransformDto(translationX, translationY, scale, rotationDegrees, pivot.asDto())

private fun CanvasTransformDto.asDomain() = CanvasTransform(translationX, translationY, scale, rotationDegrees, pivot.asDomain())

private fun CanvasCommand.asDto(): CanvasCommandDto =
    when (this) {
        is CanvasCommand.Add -> {
            CanvasCommandDto("add", element = element.asDto())
        }

        is CanvasCommand.Update -> {
            CanvasCommandDto("update", element = element.asDto(), elementId = elementId, expectedVersion = expectedVersion)
        }

        is CanvasCommand.Delete -> {
            CanvasCommandDto("delete", elementId = elementId, expectedVersion = expectedVersion)
        }

        is CanvasCommand.Transform -> {
            CanvasCommandDto(
                "transform",
                targets = targets.map { CanvasVersionDto(it.elementId, it.version) },
                transform = transform.asDto(),
            )
        }

        is CanvasCommand.AcquireLease -> {
            CanvasCommandDto("acquire_lease", elementId = elementId)
        }

        is CanvasCommand.ReleaseLease -> {
            CanvasCommandDto("release_lease", elementId = elementId)
        }

        is CanvasCommand.WidgetAction -> {
            when (val action = action) {
                is CanvasWidgetAction.Vote -> {
                    CanvasCommandDto(
                        "widget_action",
                        elementId = elementId,
                        expectedVersion = expectedVersion,
                        widgetAction = "vote",
                        optionIndex = action.optionIndex,
                    )
                }

                CanvasWidgetAction.StartTimer -> {
                    CanvasCommandDto(
                        "widget_action",
                        elementId = elementId,
                        expectedVersion = expectedVersion,
                        widgetAction = "start_timer",
                    )
                }

                CanvasWidgetAction.ResetTimer -> {
                    CanvasCommandDto(
                        "widget_action",
                        elementId = elementId,
                        expectedVersion = expectedVersion,
                        widgetAction = "reset_timer",
                    )
                }

                CanvasWidgetAction.RollDice -> {
                    CanvasCommandDto(
                        "widget_action",
                        elementId = elementId,
                        expectedVersion = expectedVersion,
                        widgetAction = "roll_dice",
                    )
                }
            }
        }

        CanvasCommand.Clear -> {
            CanvasCommandDto("clear")
        }

        CanvasCommand.Undo -> {
            CanvasCommandDto("undo")
        }

        CanvasCommand.Redo -> {
            CanvasCommandDto("redo")
        }
    }

private fun CanvasCommandDto.asDomain(): CanvasCommand =
    when (kind) {
        "add" -> {
            CanvasCommand.Add(required(element).asDomain())
        }

        "update" -> {
            CanvasCommand.Update(required(elementId), required(expectedVersion), required(element).asDomain())
        }

        "delete" -> {
            CanvasCommand.Delete(required(elementId), required(expectedVersion))
        }

        "transform" -> {
            CanvasCommand.Transform(targets.map { CanvasVersion(it.elementId, it.version) }, required(transform).asDomain())
        }

        "acquire_lease" -> {
            CanvasCommand.AcquireLease(required(elementId))
        }

        "release_lease" -> {
            CanvasCommand.ReleaseLease(required(elementId))
        }

        "widget_action" -> {
            CanvasCommand.WidgetAction(
                required(elementId),
                required(expectedVersion),
                when (widgetAction) {
                    "vote" -> CanvasWidgetAction.Vote(required(optionIndex))
                    "start_timer" -> CanvasWidgetAction.StartTimer
                    "reset_timer" -> CanvasWidgetAction.ResetTimer
                    "roll_dice" -> CanvasWidgetAction.RollDice
                    else -> error("Unsupported widget action.")
                },
            )
        }

        "clear" -> {
            CanvasCommand.Clear
        }

        "undo" -> {
            CanvasCommand.Undo
        }

        "redo" -> {
            CanvasCommand.Redo
        }

        else -> {
            error("This canvas action needs a newer Huddle app.")
        }
    }

private fun DrawGuessProjection.asDto() =
    DrawGuessProjectionDto(
        id,
        phase.name,
        players.map {
            GamePlayerDto(it.id, it.name)
        },
        artistId,
        turnIndex,
        totalTurns,
        endsAtMillis,
        scores,
        guessedPlayerIds,
        secretWord,
        lastRevealedWord,
        guesses.map {
            GameGuessDto(it.playerId, it.text, it.correct)
        },
        gallery.map { GameGalleryDto(it.roundIndex, it.artistId, it.word, it.document.asDto()) },
    )

private fun DrawGuessProjectionDto.asDomain() =
    DrawGuessProjection(
        id,
        DrawGuessPhase.valueOf(phase),
        players.map {
            DrawGuessPlayer(it.id, it.name)
        },
        artistId,
        turnIndex,
        totalTurns,
        endsAtMillis,
        scores,
        guessedPlayerIds,
        secretWord,
        lastRevealedWord,
        guesses.map {
            DrawGuessGuess(it.playerId, it.text, it.correct)
        },
        gallery.map { DrawGuessRoundGallery(it.roundIndex, it.artistId, it.word, it.document.asDomain()) },
    )

private fun <T : Any> required(value: T?): T = requireNotNull(value) { "Canvas data is missing a required field." }
