@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)

package com.kotlinfoundation.koko.util.canvas

import com.kotlinfoundation.koko.domain.model.CanvasAssetLimits
import kotlinx.cinterop.CPointed
import kotlinx.cinterop.CPointer
import kotlinx.cinterop.DoubleVar
import kotlinx.cinterop.IntVar
import kotlinx.cinterop.LongVar
import kotlinx.cinterop.addressOf
import kotlinx.cinterop.alloc
import kotlinx.cinterop.memScoped
import kotlinx.cinterop.ptr
import kotlinx.cinterop.readBytes
import kotlinx.cinterop.reinterpret
import kotlinx.cinterop.usePinned
import kotlinx.cinterop.value
import platform.CoreFoundation.CFDataCreate
import platform.CoreFoundation.CFDataCreateMutable
import platform.CoreFoundation.CFDataGetBytePtr
import platform.CoreFoundation.CFDataGetLength
import platform.CoreFoundation.CFDictionaryCreateMutable
import platform.CoreFoundation.CFDictionaryGetValue
import platform.CoreFoundation.CFDictionaryRef
import platform.CoreFoundation.CFDictionarySetValue
import platform.CoreFoundation.CFGetTypeID
import platform.CoreFoundation.CFNumberCreate
import platform.CoreFoundation.CFNumberGetTypeID
import platform.CoreFoundation.CFNumberGetValue
import platform.CoreFoundation.CFNumberRef
import platform.CoreFoundation.CFRelease
import platform.CoreFoundation.CFStringCreateWithCString
import platform.CoreFoundation.CFStringRef
import platform.CoreFoundation.kCFBooleanFalse
import platform.CoreFoundation.kCFBooleanTrue
import platform.CoreFoundation.kCFNumberDoubleType
import platform.CoreFoundation.kCFNumberIntType
import platform.CoreFoundation.kCFNumberSInt64Type
import platform.CoreFoundation.kCFStringEncodingUTF8
import platform.CoreGraphics.CGBitmapContextCreate
import platform.CoreGraphics.CGBitmapContextCreateImage
import platform.CoreGraphics.CGColorSpaceCreateDeviceRGB
import platform.CoreGraphics.CGContextDrawImage
import platform.CoreGraphics.CGContextFillRect
import platform.CoreGraphics.CGContextRelease
import platform.CoreGraphics.CGContextSetInterpolationQuality
import platform.CoreGraphics.CGContextSetRGBFillColor
import platform.CoreGraphics.CGImageAlphaInfo
import platform.CoreGraphics.CGImageGetHeight
import platform.CoreGraphics.CGImageGetWidth
import platform.CoreGraphics.CGImageRef
import platform.CoreGraphics.CGRectMake
import platform.CoreGraphics.kCGInterpolationHigh
import platform.ImageIO.CGImageDestinationAddImage
import platform.ImageIO.CGImageDestinationCreateWithData
import platform.ImageIO.CGImageDestinationFinalize
import platform.ImageIO.CGImageSourceCopyPropertiesAtIndex
import platform.ImageIO.CGImageSourceCreateThumbnailAtIndex
import platform.ImageIO.CGImageSourceCreateWithData
import platform.ImageIO.CGImageSourceGetCount
import platform.ImageIO.CGImageSourceRef
import platform.ImageIO.kCGImageDestinationLossyCompressionQuality
import platform.ImageIO.kCGImagePropertyPixelHeight
import platform.ImageIO.kCGImagePropertyPixelWidth
import platform.ImageIO.kCGImageSourceCreateThumbnailFromImageAlways
import platform.ImageIO.kCGImageSourceCreateThumbnailWithTransform
import platform.ImageIO.kCGImageSourceShouldCache
import platform.ImageIO.kCGImageSourceShouldCacheImmediately
import platform.ImageIO.kCGImageSourceThumbnailMaxPixelSize
import kotlin.math.max
import kotlin.math.roundToInt

/**
 * Inspects the source header before decoding, then creates a bounded, orientation-correct image.
 * Only fresh pixels enter the JPEG destination; source EXIF, location and comment metadata do not.
 * Canvas photos preserve aspect ratio; public profile thumbnails are a centered opaque square.
 */
internal fun prepareIosJpeg(
    source: ByteArray,
    maximumDimension: Int,
    maximumBytes: Int,
    square: Boolean,
): PreparedCanvasImage {
    require(source.size in 1..CanvasAssetLimits.MAX_SOURCE_BYTES) { "Choose a photo smaller than 20 MB." }
    require(maximumDimension in 1..1024 && maximumBytes in 1..CanvasAssetLimits.MAX_PHOTO_BYTES)
    return withImageSource(source) { imageSource ->
        val decodeEdge = if (square) minOf(1024, maximumDimension * 4) else maximumDimension
        withOwnedCf(createThumbnail(imageSource, decodeEdge)) { thumbnail ->
            val width = CGImageGetWidth(thumbnail).toInt()
            val height = CGImageGetHeight(thumbnail).toInt()
            require(width in 1..decodeEdge && height in 1..decodeEdge) { "The prepared photo has unsupported dimensions." }
            val edges = if (square) listOf(maximumDimension) else listOf(maximumDimension, maximumDimension * 3 / 4, maximumDimension / 2)
            for (edge in edges) {
                val scale = minOf(1.0, edge.toDouble() / max(width, height))
                val targetWidth = if (square) edge else (width * scale).roundToInt().coerceAtLeast(1)
                val targetHeight = if (square) edge else (height * scale).roundToInt().coerceAtLeast(1)
                withOwnedCf(renderOpaqueImage(thumbnail, targetWidth, targetHeight, square)) { opaque ->
                    for (quality in listOf(0.88, 0.72, 0.56, 0.40, 0.28)) {
                        val encoded = encodeJpeg(opaque, quality, maximumBytes) ?: continue
                        require(
                            canvasJpegDimensions(encoded) == targetWidth to targetHeight,
                        ) { "The photo encoder returned inconsistent dimensions." }
                        return@withImageSource PreparedCanvasImage(encoded, targetWidth, targetHeight)
                    }
                }
            }
            error("This photo could not be prepared within the supported size limit.")
        }
    }
}

/** Keeps the encoded input alive while ImageIO reads it; caching is disabled until bounds pass. */
private inline fun <T> withImageSource(
    bytes: ByteArray,
    block: (CGImageSourceRef) -> T,
): T {
    val data = bytes.usePinned { CFDataCreate(null, it.addressOf(0).reinterpret(), bytes.size.toLong()) }
    return withOwnedCf(data) { encoded ->
        withOwnedCf(CFDictionaryCreateMutable(null, 0, null, null)) { options ->
            CFDictionarySetValue(options, kCGImageSourceShouldCache, kCFBooleanFalse)
            withOwnedCf(CGImageSourceCreateWithData(encoded, options)) { source ->
                require(CGImageSourceGetCount(source) > 0uL) { "Choose a photo supported by this device." }
                withOwnedCf(CGImageSourceCopyPropertiesAtIndex(source, 0u, options)) { properties ->
                    val width = imageDimension(properties, kCGImagePropertyPixelWidth)
                    val height = imageDimension(properties, kCGImagePropertyPixelHeight)
                    require(
                        width in 1..32768 && height in 1..32768 && width * height <= 100_000_000L,
                    ) { "This photo has unsupported dimensions." }
                }
                block(source)
            }
        }
    }
}

private fun imageDimension(
    properties: CFDictionaryRef,
    key: CFStringRef?,
): Long =
    memScoped {
        val number: CFNumberRef =
            requireNotNull(
                CFDictionaryGetValue(properties, key),
            ) { "The photo dimensions are missing." }.reinterpret()
        require(CFGetTypeID(number) == CFNumberGetTypeID()) { "The photo dimensions are invalid." }
        val value = alloc<LongVar>()
        require(CFNumberGetValue(number, kCFNumberSInt64Type, value.ptr)) { "The photo dimensions are invalid." }
        value.value
    }

private fun createThumbnail(
    source: CGImageSourceRef,
    edge: Int,
): CGImageRef =
    memScoped {
        val size = alloc<IntVar>().apply { value = edge }
        withOwnedCf(CFNumberCreate(null, kCFNumberIntType, size.ptr)) { number ->
            withOwnedCf(CFDictionaryCreateMutable(null, 0, null, null)) { options ->
                CFDictionarySetValue(options, kCGImageSourceThumbnailMaxPixelSize, number)
                CFDictionarySetValue(options, kCGImageSourceCreateThumbnailFromImageAlways, kCFBooleanTrue)
                CFDictionarySetValue(options, kCGImageSourceCreateThumbnailWithTransform, kCFBooleanTrue)
                CFDictionarySetValue(options, kCGImageSourceShouldCacheImmediately, kCFBooleanTrue)
                requireNotNull(
                    CGImageSourceCreateThumbnailAtIndex(source, 0u, options),
                ) { "This photo could not be decoded on this device." }
            }
        }
    }

private fun renderOpaqueImage(
    source: CGImageRef,
    width: Int,
    height: Int,
    crop: Boolean,
): CGImageRef =
    withOwnedCf(CGColorSpaceCreateDeviceRGB()) { colorSpace ->
        val context =
            requireNotNull(
                CGBitmapContextCreate(
                    null,
                    width.toULong(),
                    height.toULong(),
                    8u,
                    width.toULong() * 4u,
                    colorSpace,
                    CGImageAlphaInfo.kCGImageAlphaNoneSkipLast.value,
                ),
            ) {
                "This device could not prepare the photo."
            }
        try {
            CGContextSetRGBFillColor(context, 1.0, 1.0, 1.0, 1.0)
            CGContextFillRect(context, CGRectMake(0.0, 0.0, width.toDouble(), height.toDouble()))
            CGContextSetInterpolationQuality(context, kCGInterpolationHigh)
            val scale = max(width.toDouble() / CGImageGetWidth(source).toDouble(), height.toDouble() / CGImageGetHeight(source).toDouble())
            val drawWidth = if (crop) CGImageGetWidth(source).toDouble() * scale else width.toDouble()
            val drawHeight = if (crop) CGImageGetHeight(source).toDouble() * scale else height.toDouble()
            CGContextDrawImage(context, CGRectMake((width - drawWidth) / 2, (height - drawHeight) / 2, drawWidth, drawHeight), source)
            requireNotNull(CGBitmapContextCreateImage(context)) { "This device could not prepare the photo." }
        } finally {
            CGContextRelease(context)
        }
    }

private fun encodeJpeg(
    image: CGImageRef,
    quality: Double,
    maximumBytes: Int,
): ByteArray? =
    withOwnedCf(CFDataCreateMutable(null, 0)) { data ->
        withOwnedCf(CFStringCreateWithCString(null, "public.jpeg", kCFStringEncodingUTF8)) { type ->
            withOwnedCf(CGImageDestinationCreateWithData(data, type, 1u, null)) destinationScope@{ destination ->
                memScoped {
                    val value = alloc<DoubleVar>().apply { this.value = quality }
                    withOwnedCf(CFNumberCreate(null, kCFNumberDoubleType, value.ptr)) { number ->
                        withOwnedCf(CFDictionaryCreateMutable(null, 0, null, null)) { options ->
                            CFDictionarySetValue(options, kCGImageDestinationLossyCompressionQuality, number)
                            CGImageDestinationAddImage(destination, image, options)
                            check(CGImageDestinationFinalize(destination)) { "This device could not encode the photo." }
                        }
                    }
                }
                val count = CFDataGetLength(data)
                // ImageIO adds default EXIF even to a fresh CGImage. Bound the native encoding before
                // copying it, then apply the wire budget after removing those generated header tags.
                val encodedLimit = CGImageGetWidth(image).toLong() * CGImageGetHeight(image).toLong() * 4 + 65536
                if (count !in 4..encodedLimit) return@destinationScope null
                val encoded = requireNotNull(CFDataGetBytePtr(data)).reinterpret<kotlinx.cinterop.ByteVar>().readBytes(count.toInt())
                stripGeneratedJpegMetadata(encoded).takeIf { it.size <= maximumBytes }
            }
        }
    }

/**
 * Removes ImageIO's generated EXIF, Photoshop and comment headers from a freshly encoded JPEG.
 * JFIF, ICC/color coding, quantization/Huffman tables and the complete entropy-coded scan remain
 * byte-for-byte intact. Received-photo validators stay strict and never use this preparation step.
 */
private fun stripGeneratedJpegMetadata(encoded: ByteArray): ByteArray {
    fun byte(index: Int) = encoded[index].toInt() and 255

    fun word(index: Int) = byte(index) * 256 + byte(index + 1)
    require(encoded.size >= 4 && word(0) == 0xffd8 && word(encoded.size - 2) == 0xffd9) { "The photo encoder returned an incomplete JPEG." }
    val result = ByteArray(encoded.size)
    encoded.copyInto(result, endIndex = 2)
    var input = 2
    var output = 2
    while (input + 1 < encoded.size) {
        val start = input
        require(byte(input) == 255) { "The photo encoder returned an invalid JPEG marker." }
        while (input < encoded.size && byte(input) == 255) input++
        require(input < encoded.size) { "The photo encoder returned an incomplete JPEG marker." }
        val marker = byte(input++)
        require(marker !in listOf(0, 0xd8, 0xd9)) { "The photo encoder returned an invalid JPEG header." }
        if (marker == 1 || marker in 0xd0..0xd7) {
            encoded.copyInto(result, output, start, input)
            output += input - start
            continue
        }
        require(input + 2 <= encoded.size) { "The photo encoder returned a truncated JPEG segment." }
        val length = word(input)
        require(length >= 2 && length <= encoded.size - input) { "The photo encoder returned a truncated JPEG segment." }
        if (marker == 0xda) {
            encoded.copyInto(result, output, start)
            return result.copyOf(output + encoded.size - start)
        }
        input += length
        if (marker !in listOf(0xe1, 0xed, 0xfe)) {
            encoded.copyInto(result, output, start, input)
            output += input - start
        }
    }
    error("The photo encoder returned no JPEG scan data.")
}

/** Every Create/Copy reference is released on success, rejection and encoding failure. */
private inline fun <T : CPointed, R> withOwnedCf(
    reference: CPointer<T>?,
    block: (CPointer<T>) -> R,
): R {
    val owned = requireNotNull(reference) { "This device could not process the selected image." }
    try {
        return block(owned)
    } finally {
        CFRelease(owned)
    }
}
