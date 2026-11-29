#!/usr/bin/env swift
// Mechanical separation of the approved icon's bright mark from its presentation tile.
// No geometry is redrawn. Run from MobileApp before generate_huddle_icons.sh.
import AppKit
import ImageIO
import UniformTypeIdentifiers

let input = URL(fileURLWithPath: "branding/icons/concepts/huddle-cursive-approved.png")
let output = URL(fileURLWithPath: "branding/icons/huddle-orbital-source.png")
let decoder = CGImageSourceCreateWithURL(input as CFURL, nil)!
let image = CGImageSourceCreateImageAtIndex(decoder, 0, nil)!
precondition(image.width == 1254 && image.height == 1254, "Approved artwork dimensions changed; review the tile bounds.")
let canvas = CGContext(data: nil, width: image.width, height: image.height, bitsPerComponent: 8,
                       bytesPerRow: image.width * 4, space: CGColorSpace(name: CGColorSpace.sRGB)!,
                       bitmapInfo: CGImageAlphaInfo.premultipliedLast.rawValue | CGBitmapInfo.byteOrder32Big.rawValue)!
canvas.draw(image, in: CGRect(x: 0, y: 0, width: image.width, height: image.height))
let pixels = canvas.data!.assumingMemoryBound(to: UInt8.self)
// The accepted mark lies between these rows; the outer gray mockup is excluded.
for y in 0..<image.height {
    for x in 0..<image.width {
        let offset = y * canvas.bytesPerRow + x * 4
        let red = Int(pixels[offset]), green = Int(pixels[offset + 1]), blue = Int(pixels[offset + 2])
        let peak = max(red, green, blue)
        let inMark = x >= 105 && x <= 1149 && y >= 200 && y <= 980
        let alpha = inMark ? min(255, max(0, (peak - 24) * 255 / 156)) : 0
        for component in 0..<3 { pixels[offset + component] = UInt8(min(Int(pixels[offset + component]), alpha)) }
        pixels[offset + 3] = UInt8(alpha)
    }
}
// Keep the connected three-color stroke; discard disconnected mockup-corner pixels.
var visited = [Bool](repeating: false, count: image.width * image.height)
var largest: [Int] = []
for start in visited.indices where !visited[start] {
    visited[start] = true
    guard pixels[start * 4 + 3] > 0 else { continue }
    var component = [start], cursor = 0
    while cursor < component.count {
        let point = component[cursor]
        cursor += 1
        let x = point % image.width, y = point / image.width
        for neighbor in [x > 0 ? point - 1 : -1, x + 1 < image.width ? point + 1 : -1,
                         y > 0 ? point - image.width : -1, y + 1 < image.height ? point + image.width : -1] {
            guard neighbor >= 0 && !visited[neighbor] else { continue }
            visited[neighbor] = true
            if pixels[neighbor * 4 + 3] > 0 { component.append(neighbor) }
        }
    }
    if component.count > largest.count { largest = component }
}
var retained = [Bool](repeating: false, count: visited.count)
for point in largest { retained[point] = true }
for point in retained.indices where !retained[point] {
    for channel in 0..<4 { pixels[point * 4 + channel] = 0 }
}
let destination = CGImageDestinationCreateWithURL(output as CFURL, UTType.png.identifier as CFString, 1, nil)!
CGImageDestinationAddImage(destination, canvas.makeImage()!, nil)
precondition(CGImageDestinationFinalize(destination), "Could not save transparent master.")
print("Prepared exact approved cursive artwork: \(output.path)")
