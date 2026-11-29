#!/usr/bin/env swift
// Mechanical exports only. Usage: swift scripts/export_huddle_icons.swift --source art.png --root /path/to/MobileApp
// Positional form is also accepted: swift scripts/export_huddle_icons.swift art.png /path/to/MobileApp
import AppKit
import ImageIO
import UniformTypeIdentifiers

struct IconExportError: LocalizedError {
    let message: String
    var errorDescription: String? { message }
}
func require(_ condition: Bool, _ message: String) throws {
    if !condition { throw IconExportError(message: message) }
}
func context(_ width: Int, _ height: Int, opaque: Bool = false) throws -> CGContext {
    let alpha = opaque ? CGImageAlphaInfo.noneSkipLast : CGImageAlphaInfo.premultipliedLast
    guard let result = CGContext(data: nil, width: width, height: height, bitsPerComponent: 8,
                                 bytesPerRow: width * 4, space: CGColorSpace(name: CGColorSpace.sRGB)!,
                                 bitmapInfo: alpha.rawValue | CGBitmapInfo.byteOrder32Big.rawValue) else {
        throw IconExportError(message: "Could not allocate an icon bitmap.")
    }
    result.interpolationQuality = .high
    return result
}
func png(_ image: CGImage) throws -> Data {
    let data = NSMutableData()
    guard let destination = CGImageDestinationCreateWithData(data, UTType.png.identifier as CFString, 1, nil) else {
        throw IconExportError(message: "Could not create a PNG encoder.")
    }
    CGImageDestinationAddImage(destination, image, nil)
    try require(CGImageDestinationFinalize(destination), "PNG encoding failed.")
    return data as Data
}
func write(_ data: Data, _ path: URL) throws {
    try FileManager.default.createDirectory(at: path.deletingLastPathComponent(), withIntermediateDirectories: true)
    try data.write(to: path, options: .atomic)
}
func resize(_ image: CGImage, _ side: Int, opaque: Bool = false) throws -> CGImage {
    let canvas = try context(side, side, opaque: opaque)
    if opaque { canvas.setFillColor(CGColor(gray: 0, alpha: 1)); canvas.fill(CGRect(x: 0, y: 0, width: side, height: side)) }
    canvas.draw(image, in: CGRect(x: 0, y: 0, width: side, height: side))
    return canvas.makeImage()!
}

struct Artwork {
    let image: CGImage
    let alphaRadius: CGFloat
    init(source: URL) throws {
        guard let decoder = CGImageSourceCreateWithURL(source as CFURL, nil),
              let decoded = CGImageSourceCreateImageAtIndex(decoder, 0, nil) else {
            throw IconExportError(message: "The source image could not be decoded.")
        }
        try require(decoded.width >= 1024 && decoded.height >= 1024, "Use a source of at least 1024 × 1024 pixels.")
        let rgba = try context(decoded.width, decoded.height)
        rgba.draw(decoded, in: CGRect(x: 0, y: 0, width: decoded.width, height: decoded.height))
        let bytes = rgba.data!.assumingMemoryBound(to: UInt8.self)
        var minX = decoded.width, minY = decoded.height, maxX = -1, maxY = -1
        var transparent = false
        for y in 0..<decoded.height {
            for x in 0..<decoded.width {
                let alpha = bytes[y * rgba.bytesPerRow + x * 4 + 3]
                if alpha < 255 { transparent = true }
                if alpha > 8 { minX = min(minX, x); minY = min(minY, y); maxX = max(maxX, x); maxY = max(maxY, y) }
            }
        }
        try require(maxX >= minX && maxY >= minY && transparent, "The source must contain artwork on a transparent background.")
        let margin = max(2, Int(Double(max(maxX - minX, maxY - minY)) * 0.02))
        let bounds = CGRect(x: max(0, minX - margin), y: max(0, minY - margin),
                            width: min(decoded.width, maxX + margin + 1) - max(0, minX - margin),
                            height: min(decoded.height, maxY + margin + 1) - max(0, minY - margin))
        let center = CGPoint(x: bounds.midX, y: bounds.midY)
        var radius: CGFloat = 0
        for y in minY...maxY {
            for x in minX...maxX where bytes[y * rgba.bytesPerRow + x * 4 + 3] > 8 {
                radius = max(radius, hypot(CGFloat(x) + 0.5 - center.x, CGFloat(y) + 0.5 - center.y))
            }
        }
        image = rgba.makeImage()!.cropping(to: bounds)!
        alphaRadius = radius
        print("Source: \(decoded.width)×\(decoded.height); alpha bounds: \(Int(bounds.width))×\(Int(bounds.height))")
    }
    func draw(on canvas: CGContext, center: CGPoint, maxDimension: CGFloat, safeRadius: CGFloat? = nil) {
        var scale = maxDimension / CGFloat(max(image.width, image.height))
        if let safeRadius { scale = min(scale, safeRadius / alphaRadius) }
        let width = CGFloat(image.width) * scale, height = CGFloat(image.height) * scale
        canvas.draw(image, in: CGRect(x: center.x - width / 2, y: center.y - height / 2, width: width, height: height))
    }
}

enum Surface { case square, round, mac, adaptiveCircle, adaptiveSquircle, foreground }
func render(_ art: Artwork, side: Int, surface: Surface) throws -> CGImage {
    let canvas = try context(side, side, opaque: surface == .square)
    let length = CGFloat(side), full = CGRect(x: 0, y: 0, width: side, height: side)
    var frame = full, artFraction: CGFloat = 0.82, safeRadius: CGFloat? = nil
    canvas.setFillColor(CGColor(gray: 0, alpha: 1))
    switch surface {
    case .square: canvas.fill(full)
    case .round:
        canvas.addEllipse(in: full); canvas.fillPath(); artFraction = 0.68
    case .mac:
        frame = full.insetBy(dx: length * 0.08, dy: length * 0.08)
        canvas.addPath(CGPath(roundedRect: frame, cornerWidth: length * 0.18, cornerHeight: length * 0.18, transform: nil)); canvas.fillPath()
    case .adaptiveCircle:
        canvas.addEllipse(in: full); canvas.fillPath(); artFraction = 62 / 72; safeRadius = length * 31 / 72
    case .adaptiveSquircle:
        canvas.addPath(CGPath(roundedRect: full, cornerWidth: length * 0.23, cornerHeight: length * 0.23, transform: nil)); canvas.fillPath()
        artFraction = 62 / 72; safeRadius = length * 31 / 72
    case .foreground: artFraction = 62 / 108; safeRadius = length * 31 / 108
    }
    art.draw(on: canvas, center: CGPoint(x: frame.midX, y: frame.midY), maxDimension: frame.width * artFraction, safeRadius: safeRadius)
    return canvas.makeImage()!
}
func appendLittleEndian<T: FixedWidthInteger>(_ value: T, to data: inout Data) {
    var little = value.littleEndian
    withUnsafeBytes(of: &little) { data.append(contentsOf: $0) }
}
func ico(_ image: CGImage) throws -> Data {
    let sizes = [16, 32, 48, 64, 128, 256]
    let payloads = try sizes.map { try png(resize(image, $0, opaque: true)) }
    var directory = Data(), offset = UInt32(6 + sizes.count * 16)
    appendLittleEndian(UInt16(0), to: &directory); appendLittleEndian(UInt16(1), to: &directory)
    appendLittleEndian(UInt16(sizes.count), to: &directory)
    for (size, payload) in zip(sizes, payloads) {
        directory.append(contentsOf: [size == 256 ? 0 : UInt8(size), size == 256 ? 0 : UInt8(size), 0, 0])
        appendLittleEndian(UInt16(1), to: &directory); appendLittleEndian(UInt16(32), to: &directory)
        appendLittleEndian(UInt32(payload.count), to: &directory); appendLittleEndian(offset, to: &directory)
        offset += UInt32(payload.count)
    }
    payloads.forEach { directory.append($0) }
    return directory
}

func exportSplash(_ art: Artwork, root: URL) throws {
    let splash = root.appendingPathComponent("iosApp/iosApp/Assets.xcassets/HuddleLaunchIcon.imageset")
    for scale in [1, 2, 3] {
        let side = 120 * scale
        let canvas = try context(side, side)
        art.draw(on: canvas, center: CGPoint(x: side / 2, y: side / 2), maxDimension: CGFloat(side) * 0.82)
        let suffix = scale == 1 ? "" : "@\(scale)x"
        try write(png(canvas.makeImage()!), splash.appendingPathComponent("huddle-launch-icon\(suffix).png"))
    }
}

func exportReadability(_ art: Artwork, output: URL) throws {
    let sheet = try context(1440, 660, opaque: true)
    sheet.setFillColor(CGColor(gray: 0.12, alpha: 1))
    sheet.fill(CGRect(x: 0, y: 0, width: 1440, height: 660))
    func label(_ text: String, x: Int, y: Int, size: CGFloat = 20, color: NSColor = .white) {
        NSGraphicsContext.saveGraphicsState()
        NSGraphicsContext.current = NSGraphicsContext(cgContext: sheet, flipped: false)
        (text as NSString).draw(at: NSPoint(x: x, y: y), withAttributes: [
            .font: NSFont.systemFont(ofSize: size), .foregroundColor: color,
        ])
        NSGraphicsContext.restoreGraphicsState()
    }
    label("Huddle · Shared cursive h", x: 36, y: 597, size: 32)
    label("Cream, coral and mint · native platform masks · actual 24–64 px exports", x: 36, y: 562, size: 19, color: .lightGray)
    let surfaces: [(String, Surface)] = [
        ("iOS / Windows", .square), ("Android · circle", .adaptiveCircle),
        ("Android · squircle", .adaptiveSquircle), ("macOS", .mac),
    ]
    for (index, surface) in surfaces.enumerated() {
        let origin = index * 360
        let tile = try render(art, side: 1024, surface: surface.1)
        label(surface.0, x: origin + 36, y: 503)
        sheet.draw(try resize(tile, 224), in: CGRect(x: origin + 68, y: 250, width: 224, height: 224))
        var x = origin + 30
        for side in [64, 48, 32, 24] {
            sheet.draw(try resize(tile, side), in: CGRect(x: x, y: 129, width: side, height: side))
            label("\(side) px", x: x, y: 93, size: 16, color: .lightGray)
            x += side + 27
        }
    }
    label("Generated from one transparent master. Android artwork stays inside the central 62 dp safe circle.", x: 36, y: 35, size: 18, color: .lightGray)
    try write(png(sheet.makeImage()!), output.appendingPathComponent("huddle-readability.png"))
}

func export(source: URL, root: URL) throws {
    let art = try Artwork(source: source)
    let output = root.appendingPathComponent("branding/icons")
    let master = try render(art, side: 1024, surface: .square)
    let mac = try render(art, side: 1024, surface: .mac)
    try write(png(master), output.appendingPathComponent("huddle-master.png"))
    try write(png(mac), output.appendingPathComponent("huddle-macos.png"))
    try write(png(master), output.appendingPathComponent("huddle-linux.png"))
    try write(ico(master), output.appendingPathComponent("huddle.ico"))
    let appIcons = root.appendingPathComponent("iosApp/iosApp/Assets.xcassets/AppIcon.appiconset")
    let json = try JSONSerialization.jsonObject(with: Data(contentsOf: appIcons.appendingPathComponent("Contents.json"))) as? [String: Any]
    guard let images = json?["images"] as? [[String: Any]] else { throw IconExportError(message: "AppIcon Contents.json has no image mappings.") }
    var written: [String: Int] = [:]
    for image in images {
        guard let filename = image["filename"] as? String, let size = image["size"] as? String, let scale = image["scale"] as? String,
              let points = Double(size.split(separator: "x")[0]), let factor = Double(scale.replacingOccurrences(of: "x", with: "")) else { continue }
        try require(!filename.contains("/") && filename.hasSuffix(".png"), "Unexpected AppIcon filename: \(filename)")
        let pixels = Int((points * factor).rounded())
        if let previous = written[filename] { try require(previous == pixels, "Conflicting AppIcon mapping: \(filename)"); continue }
        try write(png(resize(master, pixels, opaque: true)), appIcons.appendingPathComponent(filename))
        written[filename] = pixels
    }
    let android = root.appendingPathComponent("androidApp/src/main/res")
    for (density, foreground, legacy) in [("mdpi", 108, 48), ("hdpi", 162, 72), ("xhdpi", 216, 96), ("xxhdpi", 324, 144), ("xxxhdpi", 432, 192)] {
        let folder = android.appendingPathComponent("mipmap-\(density)")
        for (name, image) in [("ic_launcher_foreground", try render(art, side: foreground, surface: .foreground)),
                              ("ic_launcher", try resize(master, legacy, opaque: true)),
                              ("ic_launcher_round", try render(art, side: legacy, surface: .round))] {
            try write(png(image), folder.appendingPathComponent("\(name).png"))
            let old = folder.appendingPathComponent("\(name).webp")
            if FileManager.default.fileExists(atPath: old.path) { try FileManager.default.removeItem(at: old) }
        }
    }
    let iconset = output.appendingPathComponent("huddle.iconset")
    for points in [16, 32, 128, 256, 512] {
        for factor in [1, 2] {
            let filename = "icon_\(points)x\(points)\(factor == 2 ? "@2x" : "").png"
            try write(png(resize(mac, points * factor)), iconset.appendingPathComponent(filename))
        }
    }
    let preview = try context(1024, 480, opaque: true)
    preview.setFillColor(CGColor(gray: 0.18, alpha: 1)); preview.fill(CGRect(x: 0, y: 0, width: 1024, height: 480))
    let tiles = [master, try render(art, side: 1024, surface: .adaptiveCircle), try render(art, side: 1024, surface: .adaptiveSquircle), mac]
    for (index, tile) in tiles.enumerated() {
        preview.draw(tile, in: CGRect(x: 24 + index * 250, y: 128, width: 226, height: 226))
        preview.draw(try resize(tile, 48), in: CGRect(x: 113 + index * 250, y: 48, width: 48, height: 48))
    }
    try write(png(preview.makeImage()!), output.appendingPathComponent("huddle-preview.png"))
    try exportSplash(art, root: root)
    try exportReadability(art, output: output)
    print("Exported \(written.count) opaque iOS PNGs, 15 Android PNGs, 3 splash PNGs, desktop PNG/ICO/iconset, and previews.")
    print("Build ICNS: iconutil -c icns '\(iconset.path)' -o '\(output.appendingPathComponent("huddle-macos.icns").path)'")
}

do {
    let arguments = Array(CommandLine.arguments.dropFirst())
    if arguments.contains("--help") || arguments.contains("-h") {
        print("Usage: swift export_huddle_icons.swift --source transparent.png --root /path/to/MobileApp")
    } else {
        var source: String?, root: String?, index = 0
        if arguments.count == 2 && !arguments[0].hasPrefix("--") { source = arguments[0]; root = arguments[1] }
        else {
            while index < arguments.count {
                try require(index + 1 < arguments.count, "Each option needs a value.")
                switch arguments[index] {
                case "--source": source = arguments[index + 1]
                case "--root": root = arguments[index + 1]
                default: throw IconExportError(message: "Unknown option: \(arguments[index])")
                }
                index += 2
            }
        }
        guard let source, let root else { throw IconExportError(message: "Specify --source PATH and --root PATH.") }
        let rootURL = URL(fileURLWithPath: root).standardizedFileURL
        try require(FileManager.default.fileExists(atPath: rootURL.appendingPathComponent("androidApp").path), "--root must point to MobileApp.")
        try export(source: URL(fileURLWithPath: source).standardizedFileURL, root: rootURL)
    }
} catch {
    FileHandle.standardError.write(Data("Icon export failed: \(error.localizedDescription)\n".utf8))
    exit(1)
}
