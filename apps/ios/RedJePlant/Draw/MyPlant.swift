import RJPCore
import RJPVision
import SwiftUI

private nonisolated let frameShape: CGFloat = 3 / 4

/// The photos of someone's own plants, read from the user DB.
@Observable
final class OwnPhotos {
    /// Goes up when a photo is cut out in another way.
    private(set) var version = 0
    @ObservationIgnored private let users: UserStore
    /// The last photos, so that scrolling back or returning to a screen shows them at once.
    @ObservationIgnored private let images = NSCache<NSString, CGImage>()

    init(_ users: UserStore) {
        self.users = users
        images.totalCostLimit = 24 * 1024 * 1024
    }

    private func key(_ id: String, _ width: Int, _ cutout: Bool) -> NSString { "\(id) \(width) \(cutout ? "cut \(version)" : "whole")" as NSString }

    func changed() { version += 1 }

    func ready(_ id: String, width: Int, cutout: Bool) -> CGImage? { images.object(forKey: key(id, width, cutout)) }

    /// The photo just large enough to fill a frame of this width, or the plant without its background; nil if there is none.
    func load(_ id: String, width: Int, cutout: Bool) async -> CGImage? {
        let key = key(id, width, cutout)
        if let image = images.object(forKey: key) { return image }
        guard let picture = try? await users.read({ try $0.photo(id) }) else { return nil }
        guard let image = cutout ? await Self.cut(picture, width: width) : await Self.whole(picture, width: width) else { return nil }
        images.setObject(image, forKey: key, cost: image.bytesPerRow * image.height)
        return image
    }

    @concurrent private nonisolated static func whole(_ picture: Picture, width: Int) async -> CGImage? {
        let scale = max(CGFloat(width) / CGFloat(picture.width), CGFloat(width) / frameShape / CGFloat(picture.height))
        return try? Photo.read(picture.jpeg, longSide: Int((CGFloat(max(picture.width, picture.height)) * scale).rounded(.up)))
    }

    @concurrent private nonisolated static func cut(_ picture: Picture, width: Int) async -> CGImage? {
        guard let cutout = picture.cutout else { return nil }
        let box = Cutout.box(cutout)
        let (w, h) = (CGFloat(box.right - box.left) * CGFloat(picture.width), CGFloat(box.bottom - box.top) * CGFloat(picture.height))
        guard w > 0, h > 0 else { return nil }
        let scale = min(1, CGFloat(width) / w, CGFloat(width) / frameShape / h)
        return plant(picture, cutout, scale: scale, box: CGRect(x: box.left, y: box.top, width: box.right - box.left, height: box.bottom - box.top))
    }

    /// Only the plant in the photo, with a soft edge; `box` is the part to show, in fractions of the photo.
    nonisolated static func plant(_ picture: Picture, _ cutout: Data, scale: CGFloat, box: CGRect = CGRect(x: 0, y: 0, width: 1, height: 1)) -> CGImage? {
        guard let photo = try? Photo.read(picture.jpeg, longSide: max(1, Int((CGFloat(max(picture.width, picture.height)) * scale).rounded()))) else { return nil }
        let (w, h) = (CGFloat(photo.width), CGFloat(photo.height))
        let side = Cutout.side
        guard let provider = CGDataProvider(data: Data(Cutout.alpha(cutout)) as CFData), let mask = CGImage(
            width: side, height: side, bitsPerComponent: 8, bitsPerPixel: 8, bytesPerRow: side, space: CGColorSpaceCreateDeviceGray(),
            bitmapInfo: CGBitmapInfo(rawValue: CGImageAlphaInfo.none.rawValue), provider: provider, decode: nil, shouldInterpolate: true, intent: .defaultIntent,
        ), let context = CGContext(
            data: nil, width: max(1, Int((box.width * w).rounded())), height: max(1, Int((box.height * h).rounded())), bitsPerComponent: 8, bytesPerRow: 0,
            space: CGColorSpace(name: CGColorSpace.sRGB) ?? CGColorSpaceCreateDeviceRGB(), bitmapInfo: CGImageAlphaInfo.premultipliedLast.rawValue,
        ) else { return nil }
        // Here y goes up, so the bottom of the box is at 0.
        let area = CGRect(x: -box.minX * w, y: -(1 - box.maxY) * h, width: w, height: h)
        context.interpolationQuality = .high
        context.clip(to: area, mask: mask)
        context.draw(photo, in: area)
        return context.makeImage()
    }
}

/// A picture of an own photo that is as wide as its place.
private struct OwnPhoto<Empty: View>: View {
    let id: String
    let cutout: Bool
    @ViewBuilder let empty: Empty

    @Environment(OwnPhotos.self) private var photos
    @Environment(\.displayScale) private var pixels
    @State private var width = 0
    @State private var image: CGImage?
    @State private var none = false

    private struct Wanted: Hashable { let id: String, width: Int, version: Int }

    var body: some View {
        Color.clear
            .onGeometryChange(for: CGFloat.self) { $0.size.width } action: { width = Int(($0 * pixels).rounded()) }
            .overlay {
                if let image = image ?? photos.ready(id, width: width, cutout: cutout) {
                    if cutout {
                        Image(decorative: image, scale: pixels).resizable().scaledToFit().frame(maxWidth: .infinity, maxHeight: .infinity, alignment: .bottom)
                    } else {
                        Image(decorative: image, scale: pixels).resizable().scaledToFill()
                    }
                } else if none { empty }
            }
            .task(id: Wanted(id: id, width: width, version: cutout ? photos.version : 0)) {
                guard width > 0 else { return }
                let read = await photos.load(id, width: width, cutout: cutout)
                if !Task.isCancelled { (image, none) = (read, read == nil) }
            }
    }
}

/// The photo of someone's own plant in an arched frame, in the place of a drawing. Decoration next to its name.
struct Framed: View {
    let photoId: String

    var body: some View {
        GeometryReader { place in
            let width = place.size.width * 0.84
            let arch = UnevenRoundedRectangle(topLeadingRadius: width / 2, bottomLeadingRadius: width * 0.04, bottomTrailingRadius: width * 0.04, topTrailingRadius: width / 2)
            OwnPhoto(id: photoId, cutout: false) { EmptyView() }
                .frame(width: width, height: width / frameShape)
                .background(Rjp.floor)
                .clipShape(arch)
                .overlay { arch.strokeBorder(Rjp.accent, lineWidth: 6) }
                .frame(maxWidth: .infinity, maxHeight: .infinity, alignment: .bottom)
        }
        .aspectRatio(frameShape, contentMode: .fit)
        .accessibilityHidden(true)
    }
}

/// The plant in the photo, without its background, in the place of a drawing. Without a cut-out it is the photo in its frame.
struct CutoutPlant: View {
    let photoId: String

    var body: some View {
        OwnPhoto(id: photoId, cutout: true) { Framed(photoId: photoId) }
            .aspectRatio(frameShape, contentMode: .fit)
            .accessibilityHidden(true)
    }
}

/// A plant of someone's own, the way they chose: cut out of its photo, its photo in a frame, or its drawing.
struct MyPlant: View {
    let id: String
    let species: String
    let look: PlantLook
    let photoId: String?
    var droop = 0.0
    /// What was just done for it.
    var done: Done?

    var body: some View {
        if let photoId, look.shownAs == PlantLook.cutout {
            CutoutPlant(photoId: photoId).doneOnPhoto(done)
        } else if let photoId, look.shownAs == PlantLook.framed {
            Framed(photoId: photoId).doneOnPhoto(done)
        } else {
            Plant(species: species, seed: id, look: look, droop: droop, done: done)
        }
    }
}

/// The whole photo, with what is not in the cut-out faded. `tap` gets the place as fractions of its width and height.
struct CutoutPhoto: View {
    let picture: Picture
    let tap: (Double, Double) -> Void
    @State private var whole: CGImage?
    @State private var plant: CGImage?

    var body: some View {
        GeometryReader { place in
            ZStack {
                if let whole { Image(decorative: whole, scale: 1).resizable().opacity(0.3) }
                if let plant { Image(decorative: plant, scale: 1).resizable() }
            }
            .frame(width: place.size.width, height: place.size.height)
            .contentShape(.rect)
            .onTapGesture { tap($0.x / place.size.width, $0.y / place.size.height) }
        }
        .aspectRatio(CGFloat(picture.width) / CGFloat(picture.height), contentMode: .fit)
        .background(Rjp.floor)
        .clipShape(.rect(cornerRadius: Corner.medium))
        .accessibilityElement()
        .accessibilityLabel(t("look_cutout_photo"))
        .accessibilityAddTraits(.isImage)
        .task(id: picture.jpeg) { whole = await Self.read(picture) }
        .task(id: picture) { if let read = await Self.cut(picture), !Task.isCancelled { plant = read } }
    }

    @concurrent private nonisolated static func read(_ picture: Picture) async -> CGImage? { try? Photo.read(picture.jpeg, longSide: max(picture.width, picture.height)) }

    @concurrent private nonisolated static func cut(_ picture: Picture) async -> CGImage? {
        picture.cutout.flatMap { OwnPhotos.plant(picture, $0, scale: 1) }
    }
}
