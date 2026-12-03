package com.kotlinfoundation.koko.data.repository

import com.kotlinfoundation.koko.data.source.nearby.HostHandoffDocumentPart
import com.kotlinfoundation.koko.domain.model.canvas.CanvasLimits
import com.kotlinfoundation.koko.util.canvas.canvasSha256
import kotlin.io.encoding.Base64

/** One strictly bounded staged checkpoint; it never replaces a live document before promotion. */
internal class HandoffDocumentParts(
    private val total: Int,
    private val hash: String,
) {
    private val bytes: ByteArray
    private val received: BooleanArray
    private var count = 0

    init {
        require(total in 1..CanvasLimits.MAX_CHECKPOINT_BYTES) { "The hosting checkpoint is too large." }
        requireHandoffHash(hash)
        bytes = ByteArray(total)
        received = BooleanArray((total + HANDOFF_CHUNK_BYTES - 1) / HANDOFF_CHUNK_BYTES)
    }

    fun accept(packet: HostHandoffDocumentPart): ByteArray? {
        require(packet.total == total && packet.snapshotHash == hash && packet.index in received.indices)
        val expected = minOf(HANDOFF_CHUNK_BYTES, total - packet.index * HANDOFF_CHUNK_BYTES)
        require(packet.data.length <= MAX_HANDOFF_ENCODED_CHUNK_BYTES) { "The hosting checkpoint page is too large." }
        val part = Base64.decode(packet.data)
        require(part.size == expected) { "Invalid hosting checkpoint page length." }
        val offset = packet.index * HANDOFF_CHUNK_BYTES
        if (received[packet.index]) {
            require(part.indices.all { bytes[offset + it] == part[it] }) { "Conflicting hosting checkpoint page." }
        } else {
            part.copyInto(bytes, offset)
            received[packet.index] = true
            count++
        }
        if (count != received.size) return null
        require(canvasSha256(bytes) == hash) { "The hosting checkpoint digest does not match." }
        return bytes
    }
}

internal const val HANDOFF_CHUNK_BYTES = 2 * 1024
private const val MAX_HANDOFF_ENCODED_CHUNK_BYTES = 8 * 1024
