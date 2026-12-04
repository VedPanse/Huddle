package com.kotlinfoundation.koko.data.source.nearby

import com.kotlinfoundation.koko.domain.model.canvas.CanvasBounds
import com.kotlinfoundation.koko.domain.model.canvas.CanvasContent
import com.kotlinfoundation.koko.domain.model.canvas.CanvasElement
import com.kotlinfoundation.koko.domain.model.canvas.CanvasInkNib
import com.kotlinfoundation.koko.domain.model.canvas.CanvasLimits
import com.kotlinfoundation.koko.domain.model.canvas.CanvasPoint
import kotlinx.io.Buffer
import kotlinx.io.readByteArray
import kotlin.math.roundToInt

// Codes are wire values. Reordering the domain enum must not alter a saved nib's rendering.
private val nibs = listOf(CanvasInkNib.PEN, CanvasInkNib.PENCIL, CanvasInkNib.FOUNTAIN_PEN, CanvasInkNib.HIGHLIGHTER, CanvasInkNib.BRUSH)
private const val SCALE = 1000
private const val ID_BYTES = 16
private const val HEX_ID_TEXT_LENGTH = 32
private const val UUID_TEXT_LENGTH = 36
private val uuidFields = listOf(0, 8, 12, 16, 20, HEX_ID_TEXT_LENGTH)
private const val HEX_ID = 254
private const val UUID_ID = 255
private val uuidPattern = Regex("[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}")
private val tokenPattern = Regex("[0-9a-f]{32}")

/** UUIDs and lowercase hex session tokens keep all 128 bits. Other IDs round-trip as strict UTF-8. */
internal fun Buffer.writeInkId(id: String?): Boolean {
    when {
        id == null -> {
            writeByte(0)
        }

        id.length == UUID_TEXT_LENGTH && uuidPattern.matches(id) -> {
            writeByte(UUID_ID.toByte())
            write(id.replace("-", "").hexToByteArray())
        }

        id.length == HEX_ID_TEXT_LENGTH && tokenPattern.matches(id) -> {
            writeByte(HEX_ID.toByte())
            write(id.hexToByteArray())
        }

        else -> {
            val bytes = id.encodeToByteArray()
            if (bytes.size !in 1 until HEX_ID) return false
            writeByte(bytes.size.toByte())
            write(bytes)
        }
    }
    return true
}

internal fun Buffer.readInkId(): String? =
    when (val length = readByte().toInt() and 255) {
        0 -> {
            null
        }

        HEX_ID -> {
            readByteArray(ID_BYTES).toHexString()
        }

        UUID_ID -> {
            readByteArray(ID_BYTES).toHexString().let {
                uuidFields.zipWithNext().joinToString("-") { (start, end) -> it.substring(start, end) }
            }
        }

        else -> {
            readByteArray(length).decodeToString(throwOnInvalidSequence = true)
        }
    }

internal fun Buffer.writeInkGeometry(
    element: CanvasElement,
    exact: Boolean = false,
): Boolean {
    val ink = element.content as? CanvasContent.Ink ?: return false
    val canPreview = ink.breaks.isEmpty() && ink.points.size <= CanvasInkPreviewCodec.MAX_POINTS
    val canEncode = exact || canPreview
    val idsEncoded = canEncode && writeInkId(element.authorId) && writeInkId(element.groupId)
    return if (idsEncoded) {
        writeInkStyle(element, ink)
        writeInkPoints(ink, exact)
    } else {
        false
    }
}

private fun Buffer.writeInkStyle(
    element: CanvasElement,
    ink: CanvasContent.Ink,
) {
    with(element.bounds) {
        writeLong(x.toBits())
        writeLong(y.toBits())
        writeLong(width.toBits())
        writeLong(height.toBits())
    }
    writeLong(element.rotationDegrees.toBits())
    writeInt(element.zIndex)
    writeLong(element.version)
    writeInt(ink.colorArgb.toInt())
    writeLong(ink.width.toBits())
    writeByte(nibs.indexOf(ink.nib).toByte())
}

private fun Buffer.writeInkPoints(
    ink: CanvasContent.Ink,
    exact: Boolean,
): Boolean {
    val grid = ink.points.all { it.x.isExactGridCoordinate() && it.y.isExactGridCoordinate() }
    if (!exact && !grid) return false
    if (exact) writeShort((if (grid) ink.points.size else -ink.points.size).toShort()) else writeByte(ink.points.size.toByte())
    if (grid) {
        for (point in ink.points) {
            writeShort((point.x * SCALE).roundToInt().toShort())
            writeShort((point.y * SCALE).roundToInt().toShort())
        }
    } else {
        // Successive doubles on the same axis share more high bytes under the wire's lossless compression.
        ink.points.forEach { writeLong(it.x.toBits()) }
        ink.points.forEach { writeLong(it.y.toBits()) }
    }
    if (exact) {
        writeShort(ink.breaks.size.toShort())
        ink.breaks.forEach { writeShort(it.toShort()) }
    }
    return true
}

internal fun Buffer.readInkGeometry(
    gesture: String,
    exact: Boolean = false,
): CanvasElement {
    val author = requireNotNull(readInkId())
    val group = readInkId()
    val bounds = CanvasBounds(readDoubleBits(), readDoubleBits(), readDoubleBits(), readDoubleBits())
    val rotation = readDoubleBits()
    val order = readInt()
    val version = readLong()
    val color = readInt().toUInt().toLong()
    val width = readDoubleBits()
    val nib = requireNotNull(nibs.getOrNull(readByte().toInt()))
    val encodedCount = if (exact) readShort().toInt() else readByte().toInt()
    val count = kotlin.math.abs(encodedCount)
    val maximum = if (exact) CanvasLimits.MAX_POINTS_PER_INK else CanvasInkPreviewCodec.MAX_POINTS
    require(count in 1..maximum && (exact || encodedCount > 0))
    val points =
        if (encodedCount > 0) {
            List(count) { CanvasPoint(readShort().toDouble() / SCALE, readShort().toDouble() / SCALE) }
        } else {
            val xs = DoubleArray(count) { readDoubleBits() }
            List(count) { CanvasPoint(xs[it], readDoubleBits()) }
        }
    val breaks =
        if (exact) {
            val size = readShort().toInt().also { require(it in 0 until count) }
            List(size) { readShort().toInt() }
        } else {
            emptyList()
        }
    return CanvasElement(gesture, author, bounds, CanvasContent.Ink(points, color, width, nib, breaks), rotation, order, version, group)
}

private fun Double.isExactGridCoordinate(): Boolean = ((this * SCALE).roundToInt().toDouble() / SCALE).toBits() == toBits()

private fun Buffer.readDoubleBits(): Double = Double.fromBits(readLong())
