package com.kotlinfoundation.koko.data.source.local.canvas

import com.kotlinfoundation.koko.domain.model.canvas.CanvasCommand
import com.kotlinfoundation.koko.domain.model.canvas.CanvasVersion
import com.kotlinfoundation.koko.domain.model.canvas.CanvasWidgetAction

internal fun CanvasCommand.asDto(): CanvasCommandDto =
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
            asWidgetActionDto()
        }

        is CanvasCommand.Merge -> {
            CanvasCommandDto("merge", merge = asMergeDto())
        }

        is CanvasCommand.Rename -> {
            CanvasCommandDto("rename", expectedTitle = expectedTitle, title = title)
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

internal fun CanvasCommandDto.asDomain(): CanvasCommand =
    when (kind) {
        "add" -> {
            CanvasCommand.Add(requiredCanvasField(element).asDomain())
        }

        "update" -> {
            CanvasCommand.Update(
                requiredCanvasField(elementId),
                requiredCanvasField(expectedVersion),
                requiredCanvasField(element).asDomain(),
            )
        }

        "delete" -> {
            CanvasCommand.Delete(requiredCanvasField(elementId), requiredCanvasField(expectedVersion))
        }

        "transform" -> {
            CanvasCommand.Transform(targets.map { CanvasVersion(it.elementId, it.version) }, requiredCanvasField(transform).asDomain())
        }

        "acquire_lease" -> {
            CanvasCommand.AcquireLease(requiredCanvasField(elementId))
        }

        "release_lease" -> {
            CanvasCommand.ReleaseLease(requiredCanvasField(elementId))
        }

        "widget_action" -> {
            CanvasCommand.WidgetAction(
                requiredCanvasField(elementId),
                requiredCanvasField(expectedVersion),
                widgetActionDomain(),
            )
        }

        "merge" -> {
            requiredCanvasField(merge).asDomain()
        }

        "rename" -> {
            CanvasCommand.Rename(requiredCanvasField(expectedTitle), requiredCanvasField(title))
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

private fun CanvasCommand.WidgetAction.asWidgetActionDto(): CanvasCommandDto =
    CanvasCommandDto(
        "widget_action",
        elementId = elementId,
        expectedVersion = expectedVersion,
        widgetAction =
            when (action) {
                is CanvasWidgetAction.Vote -> "vote"
                CanvasWidgetAction.StartTimer -> "start_timer"
                CanvasWidgetAction.ResetTimer -> "reset_timer"
                CanvasWidgetAction.RollDice -> "roll_dice"
                CanvasWidgetAction.JoinConnectFour -> "join_connect_four"
                is CanvasWidgetAction.PlayConnectFour -> "play_connect_four"
                CanvasWidgetAction.ResetConnectFour -> "reset_connect_four"
            },
        optionIndex = (action as? CanvasWidgetAction.Vote)?.optionIndex,
        column = (action as? CanvasWidgetAction.PlayConnectFour)?.column,
    )

private fun CanvasCommandDto.widgetActionDomain(): CanvasWidgetAction =
    when (widgetAction) {
        "vote" -> CanvasWidgetAction.Vote(requiredCanvasField(optionIndex))
        "start_timer" -> CanvasWidgetAction.StartTimer
        "reset_timer" -> CanvasWidgetAction.ResetTimer
        "roll_dice" -> CanvasWidgetAction.RollDice
        "join_connect_four" -> CanvasWidgetAction.JoinConnectFour
        "play_connect_four" -> CanvasWidgetAction.PlayConnectFour(requiredCanvasField(column))
        "reset_connect_four" -> CanvasWidgetAction.ResetConnectFour
        else -> error("Unsupported widget action.")
    }
