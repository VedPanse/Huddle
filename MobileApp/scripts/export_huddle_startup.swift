#!/usr/bin/env swift
// From MobileApp/: swift scripts/export_huddle_startup.swift
// Mechanical atlas export of the selected GIF; common Compose owns all playback and text.
import AppKit
import ImageIO
import UniformTypeIdentifiers
let source = CGImageSourceCreateWithURL(URL(fileURLWithPath: "branding/icons/concepts/huddle-drawn-together.gif") as CFURL, nil)!
precondition(CGImageSourceGetCount(source) == 60)
let cell = 240, columns = 10, rows = 5
let canvas = CGContext(data: nil, width: cell * columns, height: cell * rows, bitsPerComponent: 8,
                       bytesPerRow: cell * columns * 4, space: CGColorSpace(name: CGColorSpace.sRGB)!,
                       bitmapInfo: CGImageAlphaInfo.noneSkipLast.rawValue)!
for index in 0..<50 {
    let image = CGImageSourceCreateImageAtIndex(source, index, nil)!
    canvas.interpolationQuality = .high
    canvas.draw(image, in: CGRect(x: (index % columns) * cell, y: (rows - 1 - index / columns) * cell, width: cell, height: cell))
}
let target = URL(fileURLWithPath: "shared/src/commonMain/composeResources/drawable/huddle_startup_frames.png")
let destination = CGImageDestinationCreateWithURL(target as CFURL, UTType.png.identifier as CFString, 1, nil)!
CGImageDestinationAddImage(destination, canvas.makeImage()!, nil)
precondition(CGImageDestinationFinalize(destination))
print("Exported 50 frames at 240px in a 2400×1200 shared atlas.")
