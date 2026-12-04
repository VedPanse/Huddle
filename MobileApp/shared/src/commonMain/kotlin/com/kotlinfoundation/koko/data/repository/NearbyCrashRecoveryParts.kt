package com.kotlinfoundation.koko.data.repository

import com.kotlinfoundation.koko.data.source.nearby.NearbyWireCompression
import com.kotlinfoundation.koko.data.source.nearby.RecoveryPart
import com.kotlinfoundation.koko.domain.model.CanvasRecoveryLimits
import com.kotlinfoundation.koko.util.canvas.canvasSha256
import kotlin.io.encoding.Base64

/** One bounded private control payload. It never becomes a document until its full digest is verified. */
internal class NearbyCrashRecoveryParts(
    private val total: Int?,
    private val sha256: String,
) {
    private var bytes: ByteArray? = null
    private var pages: BooleanArray? = null
    private var received = 0
    val receivedParts: Int get() = received

    init {
        require(total == null || total in 1..CanvasRecoveryLimits.MAX_VALUE_BYTES)
        requireRecoveryHash(sha256)
    }

    fun accept(part: RecoveryPart): String? {
        val maximum = total ?: CanvasRecoveryLimits.MAX_VALUE_BYTES
        require(part.total in 1..maximum && part.sha256 == sha256)
        if (bytes == null) {
            bytes = ByteArray(part.total)
            pages = BooleanArray((part.total + RECOVERY_PART_BYTES - 1) / RECOVERY_PART_BYTES)
        }
        val bytes = requireNotNull(bytes)
        val pages = requireNotNull(pages)
        require(part.total == bytes.size && part.index in pages.indices)
        require(part.data.length <= MAX_ENCODED_PAGE_BYTES)
        val decoded = Base64.decode(part.data)
        val offset = part.index * RECOVERY_PART_BYTES
        require(decoded.size == minOf(RECOVERY_PART_BYTES, bytes.size - offset))
        if (pages[part.index]) {
            require(decoded.indices.all { decoded[it] == bytes[offset + it] }) { "Conflicting recovery page." }
        } else {
            decoded.copyInto(bytes, offset)
            pages[part.index] = true
            received++
        }
        if (received != pages.size) return null
        val raw = NearbyWireCompression.decode(bytes, maximum)
        require(total == null || raw.size == total) { "The recovery checkpoint size does not match." }
        require(canvasSha256(raw) == sha256) { "The recovery checkpoint digest does not match." }
        return raw.decodeToString(throwOnInvalidSequence = true)
    }
}

internal const val RECOVERY_PART_BYTES = 2 * 1024
private const val MAX_ENCODED_PAGE_BYTES = 8 * 1024
