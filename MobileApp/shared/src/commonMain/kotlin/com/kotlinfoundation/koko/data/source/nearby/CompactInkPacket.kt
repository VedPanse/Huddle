package com.kotlinfoundation.koko.data.source.nearby

import com.kotlinfoundation.koko.data.source.local.canvas.CanvasDocumentCodec
import com.kotlinfoundation.koko.domain.model.canvas.CanvasDocument
import com.kotlinfoundation.koko.domain.model.canvas.CanvasElement
import kotlinx.io.Buffer
import kotlinx.io.readByteArray

/** HDL12's self-contained preview. Decoding feeds the same admission, actor and terminal fences as JSON. */
internal object CompactInkPacket {
    private const val MAGIC = 0xBA
    private const val VERSION = 1
    private const val FINISHED_OUTLINE = 3
    private val phases = listOf("update", "finished", "cancelled")

    fun matches(bytes: ByteArray): Boolean = bytes.firstOrNull() == MAGIC.toByte()

    fun encode(message: NearbyMessage): ByteArray? =
        when (message) {
            is CanvasPreviewRequest -> {
                message.ink?.let { encode(message.activityId, null, message.gameId, message.element, it) }
            }

            is CanvasPreviewResponse -> {
                message.ink?.let {
                    encode(message.activityId, message.personId, message.gameId, message.element, it)
                }
            }

            else -> {
                null
            }
        }

    private fun encode(
        activityId: String,
        actor: String?,
        gameId: String?,
        geometry: String?,
        envelope: CanvasInkEnvelope,
    ): ByteArray? {
        if (!envelope.canEncode(geometry)) return null
        val element = geometry?.let { previewElement(it, envelope) }
        return if (geometry != null && element == null) null else encodePreview(activityId, actor, gameId, envelope, element)
    }

    private fun CanvasInkEnvelope.canEncode(geometry: String?): Boolean {
        val envelope = this
        val phase = phases.indexOf(envelope.phase)
        if (phase < 0 || (geometry != null) != (phase == 0)) return false
        val finish = envelope.finishSequence
        val canFinish = phase == 0 && envelope.sequence > 0
        val invalidFinish = finish != null && (!canFinish || finish < envelope.sequence)
        return !invalidFinish
    }

    private fun encodePreview(
        activityId: String,
        actor: String?,
        gameId: String?,
        envelope: CanvasInkEnvelope,
        element: CanvasElement?,
    ): ByteArray? {
        val scope = envelope.scope
        if (scope.turnIndex != null && scope.turnIndex < 0) return null
        val out = Buffer()
        out.writeByte(MAGIC.toByte())
        out.writeByte(VERSION.toByte())
        val finish = envelope.finishSequence
        val phase = phases.indexOf(envelope.phase)
        out.writeByte((if (finish == null) phase else FINISHED_OUTLINE).toByte())
        val ids = listOf(activityId, actor, gameId, scope.documentId, scope.authorityToken, scope.connectionToken, envelope.gestureId)
        return if (ids.all { out.writeInkId(it) }) out.writePreview(envelope, element) else null
    }

    private fun Buffer.writePreview(
        envelope: CanvasInkEnvelope,
        element: CanvasElement?,
    ): ByteArray? {
        val scope = envelope.scope
        val finish = envelope.finishSequence
        writeLong(scope.generation)
        writeInt(scope.turnIndex ?: -1)
        writeLong(envelope.gestureOrdinal)
        writeLong(envelope.sequence)
        if (finish != null) writeLong(finish)
        if (element != null && !writeInkGeometry(element)) return null
        return if (size <= NearbyFramer.PREFERRED_CHUNK_BYTES) readByteArray() else null
    }

    private fun previewElement(
        geometry: String,
        envelope: CanvasInkEnvelope,
    ): CanvasElement? {
        if (!geometry.isPreviewJson()) return null
        val document = CanvasDocumentCodec.decode(geometry)
        val isPreviewDocument = document.title.isEmpty() && document.generation == 0L && document.revision == 0L
        return if (document.id != envelope.scope.documentId || !isPreviewDocument) {
            null
        } else {
            document.elements.singleOrNull()?.takeIf { it.id == envelope.gestureId }
        }
    }

    private fun String.isPreviewJson(): Boolean =
        length <= CanvasInkPreviewCodec.MAX_BYTES && startsWith('{') && encodeToByteArray().size <= CanvasInkPreviewCodec.MAX_BYTES

    fun decode(bytes: ByteArray): NearbyMessage {
        require(bytes.size <= NearbyFramer.PREFERRED_CHUNK_BYTES)
        val input = Buffer().apply { write(bytes) }
        require(input.readByte() == MAGIC.toByte() && input.readByte().toInt() == VERSION)
        val code = input.readByte().toInt()
        val phase = if (code == FINISHED_OUTLINE) "update" else requireNotNull(phases.getOrNull(code))
        val activityId = requireNotNull(input.readInkId())
        val actor = input.readInkId()
        val gameId = input.readInkId()
        val documentId = requireNotNull(input.readInkId())
        val authority = requireNotNull(input.readInkId())
        val connection = requireNotNull(input.readInkId())
        val gesture = requireNotNull(input.readInkId())
        val generation = input.readLong()
        val turn = input.readInt().also { require(it >= -1) }.takeUnless { it == -1 }
        val scope = CanvasInkScope(documentId, generation, authority, connection, turn)
        val ordinal = input.readLong()
        val sequence = input.readLong()
        val finish = if (code == FINISHED_OUTLINE) input.readLong().also { require(sequence > 0 && it >= sequence) } else null
        val envelope = CanvasInkEnvelope(scope, gesture, ordinal, sequence, phase, finish)
        val geometry =
            if (phase == "update") {
                val element = input.readInkGeometry(gesture)
                CanvasDocumentCodec.encode(CanvasDocument(documentId, elements = listOf(element))).also {
                    require(it.encodeToByteArray().size <= CanvasInkPreviewCodec.MAX_BYTES)
                }
            } else {
                null
            }
        require(input.exhausted()) { "Unexpected data in ink preview." }
        return if (actor == null) {
            CanvasPreviewRequest(activityId, geometry, gameId, envelope)
        } else {
            CanvasPreviewResponse(activityId, actor, geometry, gameId, envelope)
        }
    }
}
