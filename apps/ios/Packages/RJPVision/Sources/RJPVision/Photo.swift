#if canImport(ImageIO)
import CoreGraphics
import Foundation
import ImageIO
import RJPCore
import UniformTypeIdentifiers

/// Reading and writing photos. Whatever comes in, what goes on is upright and in sRGB.
public enum Photo {
    /// The photo no larger than needed: its short side is at most `shortSide` pixels.
    public static func read(_ data: Data, shortSide: Int) throws -> CGImage {
        try read(data) { width, height in Double(shortSide) / Double(min(width, height)) }
    }

    /// The photo no larger than needed: its long side is at most `longSide` pixels.
    public static func read(_ data: Data, longSide: Int) throws -> CGImage {
        try read(data) { width, height in Double(longSide) / Double(max(width, height)) }
    }

    private static func read(_ data: Data, scale: (Int, Int) -> Double) throws -> CGImage {
        guard let source = CGImageSourceCreateWithData(data as CFData, [kCGImageSourceShouldCache: false] as CFDictionary),
              let properties = CGImageSourceCopyPropertiesAtIndex(source, 0, nil) as? [CFString: Any],
              let width = properties[kCGImagePropertyPixelWidth] as? Int, let height = properties[kCGImagePropertyPixelHeight] as? Int,
              width > 0, height > 0
        else { throw CoreError("not a photo") }
        let long = max(1, (Double(max(width, height)) * min(1, scale(width, height))).rounded())
        let options = [
            kCGImageSourceCreateThumbnailFromImageAlways: true, kCGImageSourceCreateThumbnailWithTransform: true,
            kCGImageSourceThumbnailMaxPixelSize: long, kCGImageSourceShouldCacheImmediately: true,
        ] as CFDictionary
        guard let image = CGImageSourceCreateThumbnailAtIndex(source, 0, options) else { throw CoreError("this photo cannot be read") }
        return image
    }

    /// Red, green and blue of every pixel, on white where the photo is transparent.
    public static func pixels(_ image: CGImage, width: Int? = nil, height: Int? = nil) throws -> Pixels {
        let context = try flat(image, width: width ?? image.width, height: height ?? image.height)
        guard let data = context.data else { throw CoreError("no pixels") }
        return Pixels(bytes: [UInt8](UnsafeRawBufferPointer(start: data, count: context.width * context.height * 4)), width: context.width, height: context.height)
    }

    /// The photo as it is kept in My plants (shared/user-db/README.md, Photos): smaller, and without the camera's metadata.
    public static func picture(_ data: Data) throws -> Picture {
        let photo = try read(data, longSide: 1024)
        let out = NSMutableData()
        guard let plain = try flat(photo, width: photo.width, height: photo.height).makeImage(),
              let destination = CGImageDestinationCreateWithData(out, UTType.jpeg.identifier as CFString, 1, nil)
        else { throw CoreError("no picture") }
        CGImageDestinationAddImage(destination, plain, [kCGImageDestinationLossyCompressionQuality: 0.82] as CFDictionary)
        guard CGImageDestinationFinalize(destination) else { throw CoreError("no picture") }
        return Picture(jpeg: out as Data, width: photo.width, height: photo.height)
    }

    private static func flat(_ image: CGImage, width: Int, height: Int) throws -> CGContext {
        guard let space = CGColorSpace(name: CGColorSpace.sRGB), let context = CGContext(
            data: nil, width: width, height: height, bitsPerComponent: 8, bytesPerRow: width * 4, space: space,
            bitmapInfo: CGImageAlphaInfo.noneSkipLast.rawValue,
        ) else { throw CoreError("no room for a photo") }
        let area = CGRect(x: 0, y: 0, width: width, height: height)
        context.setFillColor(CGColor(srgbRed: 1, green: 1, blue: 1, alpha: 1))
        context.fill(area)
        context.interpolationQuality = .high
        context.draw(image, in: area)
        return context
    }
}

extension PlantCutter {
    /// `look` at a photo as it is kept in My plants.
    public func look(jpeg: Data) throws -> Seen {
        // Smaller photos are made larger: the model wants its own size.
        let photo = try Photo.read(jpeg, longSide: side)
        let scale = try Double(side) / Double(max(photo.width, photo.height))
        return try look(Photo.pixels(photo, width: max(1, Int((Double(photo.width) * scale).rounded())), height: max(1, Int((Double(photo.height) * scale).rounded()))))
    }
}
#endif
