package com.kotlinfoundation.koko.data.source.nearby

import com.kotlinfoundation.koko.data.source.local.canvas.CanvasDocumentCodec
import com.kotlinfoundation.koko.domain.model.canvas.CanvasCommand
import com.kotlinfoundation.koko.domain.model.canvas.CanvasContent
import com.kotlinfoundation.koko.domain.model.canvas.CanvasLimits
import com.kotlinfoundation.koko.domain.model.canvas.CanvasOperation
import kotlinx.io.Buffer
import kotlinx.io.readByteArray

/** Lossless encoding for a negotiated ink Add. Admission, voting and publication still use the ordinary operation path. */
internal object CompactInkOperationPacket {
    private const val MAGIC = 0xBB
    private const val VERSION = 1
    private const val ACK = 1
    private const val SCOPED = 2
    private const val WITHDRAWN = 4
    private const val ORIGIN = 8
    private const val MAX_BYTES = 40 * 1024

    fun matches(bytes: ByteArray): Boolean = bytes.firstOrNull() == MAGIC.toByte()

    fun encode(message: NearbyMessage): ByteArray? {
        if (message !is CanvasOperationRequest || !message.compactInk) return null
        val scope = message.submittedInk
        val output = header(message)
        val encoded = output.writeInkId(message.activityId) && output.writeScope(scope) && output.writeOperation(message)
        return if (encoded) output.readByteArray() else null
    }

    private fun header(message: CanvasOperationRequest): Buffer {
        val scope = message.submittedInk
        var flags = if (message.requestAck) ACK else 0
        if (scope != null) flags = flags or SCOPED
        if (scope?.withdrawn == true) flags = flags or WITHDRAWN
        if (scope?.origin == true) flags = flags or ORIGIN
        val output = Buffer()
        output.writeByte(MAGIC.toByte())
        output.writeByte(VERSION.toByte())
        output.writeByte(flags.toByte())
        return output
    }

    private fun Buffer.writeScope(scope: CanvasSubmittedInkScope?): Boolean {
        if (scope != null) {
            if (!writeInkId(scope.documentId) || !writeInkId(scope.authorId) ||
                !writeInkId(scope.streamId)
            ) {
                return false
            }
            writeLong(scope.generation)
        }
        return true
    }

    private fun Buffer.writeOperation(message: CanvasOperationRequest): Boolean {
        if (message.submittedInk?.withdrawn == true) return writeInkId(message.operation)
        val operation = message.inkOperation()
        return if (operation == null) false else writeInkAdd(operation)
    }

    private fun Buffer.writeInkAdd(operation: CanvasOperation): Boolean {
        val element = (operation.command as CanvasCommand.Add).element
        if (!writeInkId(operation.id) || !writeInkId(element.id)) return false
        writeLong(operation.generation)
        return writeInkGeometry(element, exact = true)
    }

    private fun CanvasOperationRequest.inkOperation(): CanvasOperation? {
        if (operation.length !in 1..CanvasLimits.MAX_OPERATION_BYTES) return null
        val decoded = CanvasDocumentCodec.decodeOperation(operation)
        return decoded.takeIf { (it.command as? CanvasCommand.Add)?.element?.content is CanvasContent.Ink }
    }

    fun decode(bytes: ByteArray): CanvasOperationRequest {
        require(bytes.size <= MAX_BYTES)
        val input = Buffer().apply { write(bytes) }
        require(input.readByte() == MAGIC.toByte() && input.readByte().toInt() == VERSION)
        val flags = input.readByte().toInt()
        require(flags in 0..(ACK or SCOPED or WITHDRAWN or ORIGIN))
        require(flags and SCOPED != 0 || flags and (WITHDRAWN or ORIGIN) == 0)
        val activity = requireNotNull(input.readInkId())
        val scope =
            if (flags and SCOPED == 0) {
                null
            } else {
                CanvasSubmittedInkScope(
                    documentId = requireNotNull(input.readInkId()),
                    authorId = requireNotNull(input.readInkId()),
                    streamId = requireNotNull(input.readInkId()),
                    generation = input.readLong(),
                    withdrawn = flags and WITHDRAWN != 0,
                    origin = flags and ORIGIN != 0,
                )
            }
        val operationId = requireNotNull(input.readInkId())
        val encoded =
            if (scope?.withdrawn == true) {
                operationId
            } else {
                val elementId = requireNotNull(input.readInkId())
                val generation = input.readLong()
                val element = input.readInkGeometry(elementId, exact = true)
                CanvasDocumentCodec.encodeOperation(CanvasOperation(operationId, generation, CanvasCommand.Add(element)))
            }
        require(input.exhausted()) { "Unexpected data in ink operation." }
        return CanvasOperationRequest(activity, encoded, requestAck = flags and ACK != 0, submittedInk = scope)
    }
}
