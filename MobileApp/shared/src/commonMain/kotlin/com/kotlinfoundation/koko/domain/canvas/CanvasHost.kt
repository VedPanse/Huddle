package com.kotlinfoundation.koko.domain.canvas

import com.kotlinfoundation.koko.domain.model.canvas.CanvasCommand
import com.kotlinfoundation.koko.domain.model.canvas.CanvasContent
import com.kotlinfoundation.koko.domain.model.canvas.CanvasDocument
import com.kotlinfoundation.koko.domain.model.canvas.CanvasElement
import com.kotlinfoundation.koko.domain.model.canvas.CanvasLease
import com.kotlinfoundation.koko.domain.model.canvas.CanvasLimits
import com.kotlinfoundation.koko.domain.model.canvas.CanvasOperation
import kotlin.random.Random

/**
 * Serialized host authority for a single canvas. Callers derive each actor ID from admitted endpoints,
 * serialize access, and supply the host clock; clients never choose ownership, revisions, or time.
 */
class CanvasHost(
    val hostId: String,
    document: CanvasDocument = CanvasDocument(),
    participants: Set<String> = setOf(hostId),
    private val rollDie: () -> Int = { Random.nextInt(1, DIE_SIDES + 1) },
    private val validateDocument: (CanvasDocument) -> Unit = {},
) {
    var document: CanvasDocument = document
        private set
    private var members = participants + hostId
    private val seen = mutableSetOf<String>()
    private val versions = document.elements.associate { it.id to it.version }.toMutableMap()
    private val authors = document.elements.associate { it.id to it.authorId }.toMutableMap()
    private val contentKinds = document.elements.associate { it.id to it.content::class }.toMutableMap()
    private val deletedGenerations = mutableMapOf<String, Long>()
    private val editLeases = mutableMapOf<String, CanvasLease>()
    private val history =
        CanvasUndoHistory(versions, { id, actor -> editLeases[id]?.actorId.let { it == null || it == actor } }) { changes, actor, now ->
            commit(changes, actor, now, record = false)
        }

    init {
        require(members.size in 1..MAX_PARTICIPANTS) { "A canvas supports up to eight admitted people." }
        validateDocument(document)
    }

    /** Removes departing people's transient leases, without changing their accepted contributions. */
    fun updateParticipants(participants: Set<String>) {
        require(participants.size <= MAX_PARTICIPANTS && (participants + hostId).size <= MAX_PARTICIPANTS) {
            "A canvas supports up to eight admitted people."
        }
        members = participants + hostId
        editLeases.entries.removeAll { it.value.actorId !in members }
    }

    fun leases(nowMillis: Long): List<CanvasLease> {
        editLeases.entries.removeAll { it.value.expiresAtMillis <= nowMillis }
        return editLeases.values.toList()
    }

    fun canUndo(actorId: String): Boolean = history.canUndo(actorId)

    fun canRedo(actorId: String): Boolean = history.canRedo(actorId)

    /** Geometry eligible for display while the queued Add awaits its durable decision. Never mutates authority. */
    internal fun submittedInk(
        operation: CanvasOperation,
        actorId: String,
    ): CanvasElement? {
        val element = (operation.command as? CanvasCommand.Add)?.element
        val ink = element?.content as? CanvasContent.Ink
        val currentOperation = actorId in members && operation.generation == document.generation && operation.id !in seen
        val hasOperationBudget = seen.size < CanvasLimits.MAX_OPERATIONS && versions.size < MAX_TRACKED_CANVAS_IDS
        val hasDocumentBudget = document.elements.size < CanvasLimits.MAX_ELEMENTS && document.revision != Long.MAX_VALUE
        val continuousInk = ink != null && ink.breaks.isEmpty()
        val eligible = continuousInk && element != null && element.id !in versions
        val withinBudgets = hasOperationBudget && hasDocumentBudget
        return if (eligible && currentOperation && withinBudgets) {
            val points = document.elements.sumOf { (it.content as? CanvasContent.Ink)?.points?.size ?: 0 }
            requireNotNull(element)
                .copy(authorId = actorId, version = 1)
                .takeIf { points + requireNotNull(ink).points.size <= CanvasLimits.MAX_TOTAL_POINTS }
        } else {
            null
        }
    }

    /**
     * Stages an edit without publishing or changing accepted authority. Callers replace the original
     * only after durable replication and exact session/base validation; a document alone loses tombstones and undo.
     */
    internal fun fork(): CanvasHost {
        val staged = CanvasHost(hostId, document, members, rollDie, validateDocument)
        staged.seen.addAll(seen)
        staged.versions.putAll(versions)
        staged.authors.putAll(authors)
        staged.contentKinds.putAll(contentKinds)
        staged.deletedGenerations.putAll(deletedGenerations)
        staged.editLeases.putAll(editLeases)
        history.copyTo(staged.history)
        return staged
    }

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
        editLeases.entries.removeAll { it.value.expiresAtMillis <= nowMillis }
        when (val command = operation.command) {
            is CanvasCommand.Add, is CanvasCommand.Update, is CanvasCommand.Delete, is CanvasCommand.Transform -> {
                applyEdit(command, actorId, nowMillis)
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
                // Widget buttons do not acquire edit-focus leases that block other participants.
                val element = CanvasWidgetPolicy.apply(command, document.elements, rollDie, actorId, nowMillis)
                commit(mapOf(element.id to element), actorId, nowMillis, acquireLeases = false)
            }

            is CanvasCommand.Merge -> {
                val authority = CanvasMergeAuthority(versions, authors, contentKinds, deletedGenerations, editLeases)
                val changes = CanvasMergePolicy.prepare(command, document, actorId, authority)
                commit(changes, actorId, nowMillis)
            }

            is CanvasCommand.Rename -> {
                require(document.title == command.expectedTitle) { "Someone renamed this huddle. Open its name and try again." }
                if (document.title != command.title) {
                    val next = document.copy(title = command.title, revision = nextCanvasVersion(document.revision))
                    validateDocument(next)
                    document = next
                }
            }

            CanvasCommand.Clear -> {
                clear(actorId)
            }

            CanvasCommand.Undo -> {
                history.restore(actorId, nowMillis, undoing = true)
            }

            CanvasCommand.Redo -> {
                history.restore(actorId, nowMillis, undoing = false)
            }
        }
        seen += operation.id
        return document
    }

    private fun applyEdit(
        command: CanvasCommand,
        actorId: String,
        nowMillis: Long,
    ) {
        when (command) {
            is CanvasCommand.Add -> {
                require(versions.size < MAX_TRACKED_CANVAS_IDS) { "Save this board and start a new huddle." }
                require(command.element.id !in versions) { "This object identifier has already been used." }
                CanvasWidgetPolicy.validateNew(command.element.content)
                commit(mapOf(command.element.id to command.element.copy(authorId = actorId)), actorId, nowMillis)
            }

            is CanvasCommand.Update -> {
                val previous = editable(command.elementId, command.expectedVersion, actorId)
                require(command.element.id == previous.id) { "An object identifier cannot change." }
                require(command.element.content::class == previous.content::class) { "Replace objects by adding a new object." }
                CanvasWidgetPolicy.validateEdit(previous.content, command.element.content)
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
                                rotationDegrees = (previous.rotationDegrees + command.transform.rotationDegrees) % FULL_TURN_DEGREES,
                                content = ink?.copy(width = ink.width * command.transform.scale) ?: previous.content,
                            )
                    }
                commit(changes, actorId, nowMillis)
            }

            else -> {
                error("Only element edits belong to the edit dispatcher.")
            }
        }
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
        val nextVersions = changes.keys.associateWith { id -> nextCanvasVersion(versions[id] ?: 0) }
        val after = changes.mapValues { (id, element) -> element?.copy(version = nextVersions.getValue(id)) }
        val existingIds = document.elements.map { it.id }.toSet()
        val elements =
            document.elements.mapNotNull { if (it.id in changes) after[it.id] else it } +
                after.values.filterNotNull().filterNot { it.id in existingIds }
        val nextDocument = document.copy(revision = nextCanvasVersion(document.revision), elements = elements)
        validateDocument(nextDocument)
        document = nextDocument
        versions.putAll(nextVersions)
        changes.keys.forEach { id ->
            if (after[id] == null) {
                deletedGenerations[id] = document.generation
                editLeases.remove(id)
            } else {
                authors[id] = requireNotNull(after[id]).authorId
                contentKinds[id] = requireNotNull(after[id]).content::class
                deletedGenerations.remove(id)
                if (acquireLeases) editLeases[id] = CanvasLease(id, actorId, nowMillis + CanvasLimits.LEASE_MILLIS)
            }
        }
        if (record) {
            history.record(actorId, before, after, nextVersions)
        }
    }

    private fun clear(actorId: String) {
        require(actorId == hostId) { "Only the host can clear the whole canvas." }
        val nextVersions = document.elements.associate { it.id to nextCanvasVersion(versions[it.id] ?: 0) }
        val cleared =
            document.copy(
                revision = nextCanvasVersion(document.revision),
                generation = nextCanvasVersion(document.generation),
                elements = emptyList(),
            )
        validateDocument(cleared)
        document = cleared
        versions.putAll(nextVersions)
        deletedGenerations.clear()
        editLeases.clear()
        history.clear()
    }

    private companion object {
        const val MAX_PARTICIPANTS = 8
        const val DIE_SIDES = 6
        const val FULL_TURN_DEGREES = 360.0
    }
}

/** Checked increments are shared by document versions and per-object tombstones. */
private fun nextCanvasVersion(value: Long): Long =
    (value + 1).also { check(value < Long.MAX_VALUE) { "The canvas revision limit was reached." } }
