package com.kotlinfoundation.koko.data.source.nearby

import com.kotlinfoundation.koko.domain.model.canvas.CanvasContent
import com.kotlinfoundation.koko.domain.model.canvas.CanvasDocument
import com.kotlinfoundation.koko.domain.model.canvas.CanvasElement

/** Holds queued ink for display until canonical publication. Observers may receive a sampled outline. */
internal class CanvasSubmittedInk {
    private data class Scope(val id: String, val generation: Long)
    private data class Receipt(val actor: String, val operationId: String)

    private data class Pending(val element: CanvasElement, val expiresAt: Long?)

    private val pending = linkedMapOf<Receipt, Pending>()
    val nextExpiryAtMillis: Long? get() = pending.values.mapNotNull { it.expiresAt }.minOrNull()

    fun expire(now: Long) {
        val iterator = pending.iterator()
        while (iterator.hasNext()) {
            val (receipt, entry) = iterator.next()
            if (entry.expiresAt?.let { it <= now } == true) {
                retire(receipt)
                iterator.remove()
            }
        }
    }
    private val retired = linkedSetOf<Receipt>()
    private var scope: Scope? = null

    fun clear() {
        pending.clear()
        retired.clear()
        scope = null
    }

    fun reconcile(document: CanvasDocument) {
        val current = Scope(document.id, document.generation)
        if (scope != current) {
            clear()
            scope = current
            return
        }
        if (pending.isEmpty()) return
        val ids = document.elements.mapTo(mutableSetOf()) { it.id }
        val iterator = pending.iterator()
        while (iterator.hasNext()) {
            val (receipt, entry) = iterator.next()
            if (entry.element.id in ids) {
                retire(receipt)
                iterator.remove()
            }
        }
    }

    fun refine(document: CanvasDocument): Boolean {
        if (pending.isEmpty() || scope != Scope(document.id, document.generation)) return false
        val byId = document.elements.associateBy { it.id }
        var points = pending.values.sumOf { (it.element.content as CanvasContent.Ink).points.size }
        var changed = false
        for (entry in pending.entries) {
            val current = entry.value
            val exact = byId[current.element.id] ?: continue
            val ink = exact.content as? CanvasContent.Ink ?: continue
            if (exact.authorId != entry.key.actor || exact.version != current.element.version ||
                ink.breaks.isNotEmpty() || exact == current.element
            ) continue
            val total = points + ink.points.size - (current.element.content as CanvasContent.Ink).points.size
            if (total > MAX_POINTS) continue
            entry.setValue(current.copy(element = exact))
            points = total
            changed = true
        }
        return changed
    }

    fun offer(
        document: CanvasDocument,
        operationId: String,
        element: CanvasElement,
        expiresAt: Long? = null,
    ): Boolean {
        reconcile(document)
        val ink = element.content as? CanvasContent.Ink ?: return false
        if (ink.breaks.isNotEmpty()) return false
        val receipt = Receipt(element.authorId, operationId)
        if (receipt in retired || document.elements.any { it.id == element.id }) return false
        val previous = pending[receipt]
        if (previous != null) {
            // Only a validated, queued full Add may replace the early outline. Retries never extend its deadline.
            if (expiresAt != null || previous.expiresAt == null || previous.element.id != element.id) return false
        } else if (pending.size >= MAX_PENDING || pending.values.any { it.element.id == element.id }) {
            return false
        }
        val existingPoints = pending.values.sumOf { (it.element.content as CanvasContent.Ink).points.size }
        val replacedPoints = (previous?.element?.content as? CanvasContent.Ink)?.points?.size ?: 0
        if (existingPoints - replacedPoints + ink.points.size > MAX_POINTS) return false
        pending[receipt] = Pending(element, expiresAt)
        return true
    }

    fun withdraw(operationId: String, actor: String): CanvasElement? {
        val receipt = Receipt(actor, operationId)
        retire(receipt)
        return pending.remove(receipt)?.element
    }

    fun outline(operationId: String, actor: String): CanvasElement? =
        pending[Receipt(actor, operationId)]?.takeIf { it.expiresAt != null }?.element

    fun submittedBy(actor: String): List<String> = pending.keys.filter { it.actor == actor }.map { it.operationId }

    fun removeActor(actor: String) {
        submittedBy(actor).forEach { withdraw(it, actor) }
    }

    fun displayWith(previews: List<CanvasElement>): List<CanvasElement> {
        if (pending.isEmpty()) return previews
        val submitted = pending.values.map { it.element }
        val ids = submitted.mapTo(mutableSetOf()) { it.id }
        return submitted + previews.filterNot { it.id in ids }
    }

    private fun retire(receipt: Receipt) {
        retired.add(receipt)
        if (retired.size > MAX_RETIRED) retired.remove(retired.first())
    }

    private companion object {
        const val MAX_PENDING = 32
        const val MAX_POINTS = 32 * 1024
        const val MAX_RETIRED = 128
    }
}
