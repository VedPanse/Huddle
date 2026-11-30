package com.kotlinfoundation.koko.domain.model

/** Takes ownership of a private IO buffer; the caller must neither retain nor mutate it afterwards. */
internal fun ownedCanvasAssetBytes(bytes: ByteArray): List<Byte> = CompactCanvasAssetBytes(bytes)

/** Copies caller-owned collections, while already immutable asset buffers can be safely shared. */
internal fun List<Byte>.immutableCanvasAssetBytes(): List<Byte> = (this as? CompactCanvasAssetBytes) ?: ownedCanvasAssetBytes(toByteArray())

/** Produces an owned IO copy without boxing or visiting millions of individual list elements. */
internal fun List<Byte>.copyCanvasAssetBytes(): ByteArray = if (this is CompactCanvasAssetBytes) copyBuffer() else toByteArray()

/** Avoids one boxed list entry per byte for large files without exposing a mutable array. */
private class CompactCanvasAssetBytes(
    private val buffer: ByteArray,
) : AbstractList<Byte>(),
    RandomAccess {
    override val size: Int get() = buffer.size

    override fun get(index: Int): Byte = buffer[index]

    fun copyBuffer(): ByteArray = buffer.copyOf()
}
