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
    require(maximumDimension in 1..MAX_DECODE_EDGE && maximumBytes in 1..CanvasAssetLimits.MAX_PHOTO_BYTES)
    return withImageSource(source) { imageSource ->
        val decodeEdge = if (square) minOf(MAX_DECODE_EDGE, maximumDimension * PROFILE_CROP_OVERSAMPLE_FACTOR) else maximumDimension
        withOwnedCf(createThumbnail(imageSource, decodeEdge)) { thumbnail ->
            val width = CGImageGetWidth(thumbnail).toInt()
            val height = CGImageGetHeight(thumbnail).toInt()
            require(width in 1..decodeEdge && height in 1..decodeEdge) { "The prepared photo has unsupported dimensions." }
            val edges =
                if (square) {
                    listOf(maximumDimension)
                } else {
                    listOf(maximumDimension, maximumDimension * REDUCED_EDGE_NUMERATOR / REDUCED_EDGE_DENOMINATOR, maximumDimension / 2)
                }
            for (edge in edges) {
                val scale = minOf(1.0, edge.toDouble() / max(width, height))
                val targetWidth = if (square) edge else (width * scale).roundToInt().coerceAtLeast(1)
                val targetHeight = if (square) edge else (height * scale).roundToInt().coerceAtLeast(1)
                withOwnedCf(renderOpaqueImage(thumbnail, targetWidth, targetHeight, square)) { opaque ->
                    val qualities =
                        listOf(
                            JPEG_QUALITY_HIGH,
                            JPEG_QUALITY_BALANCED,
                            JPEG_QUALITY_MEDIUM,
                            JPEG_QUALITY_LOW,
                            JPEG_QUALITY_MINIMUM,
                        )
                    for (quality in qualities) {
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
                        width in 1..MAX_SOURCE_EDGE && height in 1..MAX_SOURCE_EDGE && width * height <= MAX_SOURCE_PIXELS,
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
                    BITS_PER_COMPONENT,
                    width.toULong() * NATIVE_RGBA_BYTES_PER_PIXEL,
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
                val encodedLimit =
                    CGImageGetWidth(image).toLong() * CGImageGetHeight(image).toLong() *
                        ENCODED_RGBA_BYTES_PER_PIXEL + ENCODED_METADATA_ALLOWANCE
                if (count !in MIN_JPEG_BYTES..encodedLimit) return@destinationScope null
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
    fun byte(index: Int) = encoded[index].toInt() and JPEG_MARKER_PREFIX

    fun word(index: Int) = byte(index) * BYTE_RADIX + byte(index + 1)
    require(encoded.size >= MIN_JPEG_BYTES && word(0) == JPEG_START_OF_IMAGE && word(encoded.size - 2) == JPEG_END_OF_IMAGE) {
        "The photo encoder returned an incomplete JPEG."
    }
    val result = ByteArray(encoded.size)
    encoded.copyInto(result, endIndex = 2)
    var input = 2
    var output = 2
    while (input + 1 < encoded.size) {
        val start = input
        require(byte(input) == JPEG_MARKER_PREFIX) { "The photo encoder returned an invalid JPEG marker." }
        while (input < encoded.size && byte(input) == JPEG_MARKER_PREFIX) input++
        require(input < encoded.size) { "The photo encoder returned an incomplete JPEG marker." }
        val marker = byte(input++)
        require(marker !in listOf(0, JPEG_START_MARKER, JPEG_END_MARKER)) { "The photo encoder returned an invalid JPEG header." }
        if (marker == 1 || marker in JPEG_RESTART_FIRST..JPEG_RESTART_LAST) {
            encoded.copyInto(result, output, start, input)
            output += input - start
            continue
        }
        require(input + 2 <= encoded.size) { "The photo encoder returned a truncated JPEG segment." }
        val length = word(input)
        require(length >= 2 && length <= encoded.size - input) { "The photo encoder returned a truncated JPEG segment." }
        if (marker == JPEG_START_OF_SCAN) {
            encoded.copyInto(result, output, start)
            return result.copyOf(output + encoded.size - start)
        }
        input += length
        if (marker !in listOf(JPEG_APP1_METADATA, JPEG_APP13_METADATA, JPEG_COMMENT_METADATA)) {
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

private const val MAX_DECODE_EDGE = 1024
private const val MAX_SOURCE_EDGE = 32768
private const val MAX_SOURCE_PIXELS = 100_000_000L
private const val BITS_PER_COMPONENT = 8uL
private const val JPEG_QUALITY_HIGH = 0.88
private const val JPEG_QUALITY_BALANCED = 0.72
private const val JPEG_QUALITY_MEDIUM = 0.56
private const val JPEG_QUALITY_LOW = 0.40
private const val JPEG_QUALITY_MINIMUM = 0.28
private const val JPEG_MARKER_PREFIX = 255
private const val BYTE_RADIX = 256
private const val JPEG_START_OF_IMAGE = 0xffd8
private const val JPEG_END_OF_IMAGE = 0xffd9
private const val JPEG_START_MARKER = 0xd8
private const val JPEG_END_MARKER = 0xd9
private const val JPEG_RESTART_FIRST = 0xd0
private const val JPEG_RESTART_LAST = 0xd7
private const val JPEG_START_OF_SCAN = 0xda
private const val JPEG_APP1_METADATA = 0xe1
private const val JPEG_APP13_METADATA = 0xed
private const val JPEG_COMMENT_METADATA = 0xfe
private const val MIN_JPEG_BYTES = 4

private const val PROFILE_CROP_OVERSAMPLE_FACTOR = 4
private const val REDUCED_EDGE_NUMERATOR = 3
private const val REDUCED_EDGE_DENOMINATOR = 4
private const val ENCODED_RGBA_BYTES_PER_PIXEL = 4
private const val NATIVE_RGBA_BYTES_PER_PIXEL = 4u
private const val ENCODED_METADATA_ALLOWANCE = 65536
