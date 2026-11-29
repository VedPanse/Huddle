package com.kotlinfoundation.koko.domain.canvas

import com.kotlinfoundation.koko.domain.model.canvas.CanvasCommand
import com.kotlinfoundation.koko.domain.model.canvas.CanvasContent
import com.kotlinfoundation.koko.domain.model.canvas.CanvasDocument
import com.kotlinfoundation.koko.domain.model.canvas.CanvasElement
import com.kotlinfoundation.koko.domain.model.canvas.CanvasLease
import com.kotlinfoundation.koko.domain.model.canvas.CanvasLimits
import com.kotlinfoundation.koko.domain.model.canvas.CanvasOperation
import com.kotlinfoundation.koko.domain.model.canvas.CanvasWidget
import com.kotlinfoundation.koko.domain.model.canvas.CanvasWidgetAction
import kotlin.random.Random

/**
 * Serialized host authority for a single canvas. Callers derive [actorId] from admitted endpoints,
 * serialize access, and supply the host clock; clients never choose ownership, revisions, or time.
 */
class CanvasHost(
    val hostId: String,
    document: CanvasDocument = CanvasDocument(),
    participants: Set<String> = setOf(hostId),
    private val rollDie: () -> Int = { Random.nextInt(1, 7) },
    private val validateDocument: (CanvasDocument) -> Unit = {},
) {
    var document: CanvasDocument = document
        private set
    private var members = participants + hostId
    private val seen = mutableSetOf<String>()
    private val versions = document.elements.associate { it.id to it.version }.toMutableMap()
    private val editLeases = mutableMapOf<String, CanvasLease>()
    private val undo = mutableMapOf<String, MutableList<HistoryAction>>()
    private val redo = mutableMapOf<String, MutableList<HistoryAction>>()

    init {
        require(members.size in 1..8) { "A canvas supports up to eight admitted people." }
        validateDocument(document)
    }

    /** Removes departing people's transient leases, without changing their accepted contributions. */
    fun updateParticipants(participants: Set<String>) {
        require(participants.size <= 8 && (participants + hostId).size <= 8) { "A canvas supports up to eight admitted people." }
        members = participants + hostId
        editLeases.entries.removeAll { it.value.actorId !in members }
    }

    fun leases(nowMillis: Long): List<CanvasLease> {
        expireLeases(nowMillis)
        return editLeases.values.toList()
    }

    fun canUndo(actorId: String): Boolean = canRestore(undo[actorId]?.lastOrNull())

    fun canRedo(actorId: String): Boolean = canRestore(redo[actorId]?.lastOrNull())

    /** Returns current state for retried IDs. Rejected operations leave accepted content unchanged. */
    fun apply(
        operation: CanvasOperation,
        actorId: String,
        nowMillis: Long,
    ): CanvasDocument {
        require(actorId in members) { "Accept an invitation before editing this canvas." }
        require(nowMillis in 0..Long.MAX_VALUE - CanvasLimits.LEASE_MILLIS) { "Invalid host time." }
        if (operation.id in seen) return document
        require(seen.size < CanvasLimits.MAX_OPERATIONS) { "This canvas has reached its edit limit. Save it and start a new huddle." }
        require(operation.generation == document.generation) { "The canvas was cleared. Refresh before editing." }
        expireLeases(nowMillis)
        when (val command = operation.command) {
            is CanvasCommand.Add -> {
                require(command.element.id !in versions) { "This object identifier has already been used." }
                validateNewWidget(command.element.content)
                commit(mapOf(command.element.id to command.element.copy(authorId = actorId)), actorId, nowMillis)
            }

            is CanvasCommand.Update -> {
                val previous = editable(command.elementId, command.expectedVersion, actorId)
                require(command.element.id == previous.id) { "An object identifier cannot change." }
                require(command.element.content::class == previous.content::class) { "Replace objects by adding a new object." }
                validateWidgetEdit(previous.content, command.element.content)
                commit(mapOf(previous.id to command.element.copy(authorId = previous.authorId)), actorId, nowMillis)
            }

            is CanvasCommand.Delete -> {
                editable(command.elementId, command.expectedVersion, actorId)
                commit(mapOf(command.elementId to null), actorId, nowMillis)
            }

            is CanvasCommand.Transform -> {
                require(
                    command.targets.size in 1..CanvasLimits.MAX_ELEMENTS && command.targets
                        .map { it.elementId }
                        .distinct()
                        .size == command.targets.size,
                ) { "Invalid group selection." }
                val changes =
                    command.targets.associate { target ->
                        val previous = editable(target.elementId, target.version, actorId)
                        val ink = previous.content as? CanvasContent.Ink
                        target.elementId to
                            previous.copy(
                                bounds = command.transform.apply(previous.bounds),
                                rotationDegrees = (previous.rotationDegrees + command.transform.rotationDegrees) % 360.0,
                                content = ink?.copy(width = ink.width * command.transform.scale) ?: previous.content,
                            )
                    }
                commit(changes, actorId, nowMillis)
            }

            is CanvasCommand.AcquireLease -> {
                val element =
                    requireNotNull(document.elements.firstOrNull { it.id == command.elementId }) { "This object no longer exists." }
                editable(element.id, element.version, actorId)
                editLeases[element.id] = CanvasLease(element.id, actorId, nowMillis + CanvasLimits.LEASE_MILLIS)
            }

            is CanvasCommand.ReleaseLease -> {
                if (editLeases[command.elementId]?.actorId == actorId) editLeases.remove(command.elementId)
            }

            is CanvasCommand.WidgetAction -> {
                widget(command, actorId, nowMillis)
            }

            CanvasCommand.Clear -> {
                clear(actorId)
            }

            CanvasCommand.Undo -> {
                restore(undo, redo, actorId, nowMillis)
            }

            CanvasCommand.Redo -> {
                restore(redo, undo, actorId, nowMillis)
            }
        }
        seen += operation.id
        return document
    }

    private fun editable(
        id: String,
        expectedVersion: Long,
        actorId: String,
    ): CanvasElement {
        val element = requireNotNull(document.elements.firstOrNull { it.id == id }) { "This object no longer exists." }
        require(element.version == expectedVersion) { "Someone changed this object. Refresh before editing." }
        require(editLeases[id]?.actorId.let { it == null || it == actorId }) { "Someone else is editing this object. Try again shortly." }
        return element
    }

    private fun commit(
        changes: Map<String, CanvasElement?>,
        actorId: String,
        nowMillis: Long,
        record: Boolean = true,
        acquireLeases: Boolean = true,
    ) {
        val before = changes.keys.associateWith { id -> document.elements.firstOrNull { it.id == id } }
        val nextVersions = changes.keys.associateWith { id -> next(versions[id] ?: 0) }
        val after = changes.mapValues { (id, element) -> element?.copy(version = nextVersions.getValue(id)) }
        val existingIds = document.elements.map { it.id }.toSet()
        val elements =
            document.elements.mapNotNull { if (it.id in changes) after[it.id] else it } +
                after.values.filterNotNull().filterNot { it.id in existingIds }
        val nextDocument = document.copy(revision = next(document.revision), elements = elements)
        validateDocument(nextDocument)
        document = nextDocument
        versions.putAll(nextVersions)
        changes.keys.forEach { id ->
            if (after[id] == null) {
                editLeases.remove(id)
            } else if (acquireLeases) {
                editLeases[id] = CanvasLease(id, actorId, nowMillis + CanvasLimits.LEASE_MILLIS)
            }
        }
        if (record) {
            push(undo, actorId, HistoryAction(before, after, nextVersions))
            redo.remove(actorId)
        }
    }

    private fun restore(
        source: MutableMap<String, MutableList<HistoryAction>>,
        destination: MutableMap<String, MutableList<HistoryAction>>,
        actorId: String,
        nowMillis: Long,
    ) {
        val action = requireNotNull(source[actorId]?.lastOrNull()) { "There is no action to undo or redo." }
        require(canRestore(action)) { "This action changed since you made it and cannot be undone safely." }
        action.restore.keys.forEach { id ->
            require(
                editLeases[id]?.actorId.let { it == null || it == actorId },
            ) { "Someone else is editing this object. Try again shortly." }
        }
        commit(action.restore, actorId, nowMillis, record = false)
        source.getValue(actorId).removeAt(source.getValue(actorId).lastIndex)
        push(
            destination,
            actorId,
            HistoryAction(action.reverse, action.restore, action.restore.keys.associateWith { versions.getValue(it) }),
        )
    }

    private fun canRestore(action: HistoryAction?): Boolean =
        action != null && action.expectedVersions.all { (id, version) -> versions[id] == version }

    private fun push(
        stacks: MutableMap<String, MutableList<HistoryAction>>,
        actorId: String,
        action: HistoryAction,
    ) {
        val stack = stacks.getOrPut(actorId) { mutableListOf() }
        if (stack.size >= CanvasLimits.MAX_UNDO_ACTIONS) stack.removeAt(0)
        stack += action
    }

    private fun clear(actorId: String) {
        require(actorId == hostId) { "Only the host can clear the whole canvas." }
        val nextVersions = document.elements.associate { it.id to next(versions[it.id] ?: 0) }
        val cleared = document.copy(revision = next(document.revision), generation = next(document.generation), elements = emptyList())
        validateDocument(cleared)
        document = cleared
        versions.putAll(nextVersions)
        editLeases.clear()
        undo.clear()
        redo.clear()
    }

    private fun widget(
        command: CanvasCommand.WidgetAction,
        actorId: String,
        nowMillis: Long,
    ) {
        val element = requireNotNull(document.elements.firstOrNull { it.id == command.elementId }) { "This widget no longer exists." }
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
                    widget.copy(value = rollDie().also { require(it in 1..6) { "Invalid host die result." } })
                }
            }
        // Voting and widget buttons do not acquire edit-focus leases that block other participants.
        commit(mapOf(element.id to element.copy(content = CanvasContent.Widget(changed))), actorId, nowMillis, acquireLeases = false)
    }

    private fun validateNewWidget(content: CanvasContent) {
        val widget = (content as? CanvasContent.Widget)?.widget
        require(widget !is CanvasWidget.Vote || widget.votes.isEmpty()) { "New votes cannot contain other people's answers." }
        require(widget !is CanvasWidget.Timer || widget.startedAtMillis == null) { "Start timers with the timer action." }
    }

    private fun validateWidgetEdit(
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
        }
    }

    private fun expireLeases(nowMillis: Long) {
        editLeases.entries.removeAll { it.value.expiresAtMillis <= nowMillis }
    }

    private fun next(value: Long): Long = (value + 1).also { check(value < Long.MAX_VALUE) { "The canvas revision limit was reached." } }

    private data class HistoryAction(
        val restore: Map<String, CanvasElement?>,
        val reverse: Map<String, CanvasElement?>,
        val expectedVersions: Map<String, Long>,
    )
}
