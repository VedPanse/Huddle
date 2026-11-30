package com.kotlinfoundation.koko.domain.canvas

import com.kotlinfoundation.koko.domain.model.canvas.CanvasCommand
import com.kotlinfoundation.koko.domain.model.canvas.CanvasConnectFour
import com.kotlinfoundation.koko.domain.model.canvas.CanvasContent
import com.kotlinfoundation.koko.domain.model.canvas.CanvasElement
import com.kotlinfoundation.koko.domain.model.canvas.CanvasWidget
import com.kotlinfoundation.koko.domain.model.canvas.CanvasWidgetAction

/** Pure widget validation and action construction; the host alone commits canonical revisions. */
internal object CanvasWidgetPolicy {
    fun apply(
        command: CanvasCommand.WidgetAction,
        elements: List<CanvasElement>,
        rollDie: () -> Int,
        actorId: String,
        nowMillis: Long,
    ): CanvasElement {
        val element = requireNotNull(elements.firstOrNull { it.id == command.elementId }) { "This widget no longer exists." }
        require(element.version == command.expectedVersion) { "This widget changed. Try again." }
        val widget = (element.content as? CanvasContent.Widget)?.widget ?: error("This object is not a widget.")
        val changed =
            when (val action = command.action) {
                is CanvasWidgetAction.Vote -> {
                    require(widget is CanvasWidget.Vote && action.optionIndex in widget.options.indices) { "Invalid vote option." }
                    widget.copy(votes = widget.votes + (actorId to action.optionIndex))
                }

                CanvasWidgetAction.StartTimer -> {
                    require(widget is CanvasWidget.Timer) { "This widget is not a timer." }
                    widget.copy(startedAtMillis = nowMillis)
                }

                CanvasWidgetAction.ResetTimer -> {
                    require(widget is CanvasWidget.Timer) { "This widget is not a timer." }
                    widget.copy(startedAtMillis = null)
                }

                CanvasWidgetAction.RollDice -> {
                    require(widget is CanvasWidget.Dice) { "This widget is not a die." }
                    widget.copy(value = rollDie().also { require(it in 1..DIE_SIDES) { "Invalid host die result." } })
                }

                CanvasWidgetAction.JoinConnectFour -> {
                    require(widget is CanvasConnectFour) { "This widget is not Connect Four." }
                    widget.join(actorId)
                }

                is CanvasWidgetAction.PlayConnectFour -> {
                    require(widget is CanvasConnectFour) { "This widget is not Connect Four." }
                    widget.play(actorId, action.column)
                }

                CanvasWidgetAction.ResetConnectFour -> {
                    require(widget is CanvasConnectFour) { "This widget is not Connect Four." }
                    widget.restart(actorId)
                }
            }
        return element.copy(content = CanvasContent.Widget(changed))
    }

    fun validateNew(content: CanvasContent) {
        val widget = (content as? CanvasContent.Widget)?.widget
        require(widget !is CanvasWidget.Vote || widget.votes.isEmpty()) { "New votes cannot contain other people's answers." }
        require(widget !is CanvasWidget.Timer || widget.startedAtMillis == null) { "Start timers with the timer action." }
        require(widget !is CanvasConnectFour || (widget.players.isEmpty() && widget.moves.isEmpty())) {
            "New Connect Four boards start with empty seats."
        }
    }

    fun validateEdit(
        previous: CanvasContent,
        updated: CanvasContent,
    ) {
        val old = (previous as? CanvasContent.Widget)?.widget ?: return
        val next = (updated as CanvasContent.Widget).widget
        require(old::class == next::class) { "A widget kind cannot change." }
        when (old) {
            is CanvasWidget.Vote -> {
                require((next as CanvasWidget.Vote).votes == old.votes && next.options == old.options) {
                    "Use the vote action to answer a vote."
                }
            }

            is CanvasWidget.Timer -> {
                require((next as CanvasWidget.Timer).startedAtMillis == old.startedAtMillis) {
                    "Use timer actions to start or reset a timer."
                }
            }

            is CanvasWidget.Dice -> {
                require((next as CanvasWidget.Dice).value == old.value) { "Use the roll action to roll a die." }
            }

            is CanvasWidget.Sticker -> {}

            is CanvasConnectFour -> {
                require(next == old) { "Use Connect Four actions to join or play." }
            }
        }
    }

    private const val DIE_SIDES = 6
}
