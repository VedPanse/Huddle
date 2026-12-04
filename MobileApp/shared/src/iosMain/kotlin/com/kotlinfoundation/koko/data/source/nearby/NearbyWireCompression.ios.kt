@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)

package com.kotlinfoundation.koko.data.source.nearby

import kotlinx.cinterop.ULongVar
import kotlinx.cinterop.addressOf
import kotlinx.cinterop.alloc
import kotlinx.cinterop.memScoped
import kotlinx.cinterop.ptr
import kotlinx.cinterop.reinterpret
import kotlinx.cinterop.usePinned
import kotlinx.cinterop.value
import platform.zlib.Z_BEST_SPEED
import platform.zlib.Z_BUF_ERROR
import platform.zlib.Z_OK
import platform.zlib.compress2
import platform.zlib.uncompress2

internal actual fun compressNearbyWireBytes(raw: ByteArray): ByteArray? =
    memScoped {
        val output = ByteArray(raw.size)
        val written = alloc<ULongVar>().apply { value = output.size.toULong() }
        val status =
            output.usePinned { destination ->
                raw.usePinned { source ->
                    compress2(
                        destination.addressOf(0).reinterpret(),
                        written.ptr,
                        source.addressOf(0).reinterpret(),
                        raw.size.toULong(),
                        Z_BEST_SPEED,
                    )
                }
            }
        if (status == Z_BUF_ERROR) return@memScoped null
        check(status == Z_OK && written.value <= output.size.toULong()) { "Nearby compression could not finish." }
        output.copyOf(written.value.toInt())
    }

internal actual fun decompressNearbyWireBytes(
    compressed: ByteArray,
    expectedBytes: Int,
): ByteArray =
    memScoped {
        val output = ByteArray(expectedBytes + 1)
        val written = alloc<ULongVar>().apply { value = output.size.toULong() }
        val consumed = alloc<ULongVar>().apply { value = compressed.size.toULong() }
        val status =
            output.usePinned { destination ->
                compressed.usePinned { source ->
                    uncompress2(destination.addressOf(0).reinterpret(), written.ptr, source.addressOf(0).reinterpret(), consumed.ptr)
                }
            }
        require(status == Z_OK && written.value == expectedBytes.toULong() && consumed.value == compressed.size.toULong()) {
            NEARBY_COMPRESSION_ERROR
        }
        output.copyOf(expectedBytes)
    }
