import Foundation
import RJPCore
import Testing
@testable import RJPVision

/// The shared photos and what the models in Python say about them (shared/conformance/identification and .../cutout).
private enum Shared {
    static let repo = URL(filePath: #filePath).deletingLastPathComponent().appending(path: "../../../../../..").standardizedFileURL
    static let photos = repo.appending(path: "shared/conformance/identification")

    static func json(_ path: String) throws -> [String: JSON] {
        guard let all = try JSON.parse(Data(contentsOf: repo.appending(path: "shared/conformance/\(path)"))).object?["photos"]?.object else { throw CoreError("no photos") }
        return all
    }

    /// The model as the app has it: the release's files next to model.json.
    static func model() throws -> URL? {
        guard let release = ["apps/ios/id-model", "apps/android/id-model"].map({ repo.appending(path: $0) })
            .first(where: { FileManager.default.fileExists(atPath: $0.appending(path: "species.json").path) })
        else {
            if ProcessInfo.processInfo.environment["RJP_REQUIRE_RELEASES"] != nil { throw CoreError("no identification model") }
            return nil
        }
        let folder = FileManager.default.temporaryDirectory.appending(path: "identify-\(UUID().uuidString)")
        try FileManager.default.copyItem(at: release, to: folder)
        try FileManager.default.copyItem(at: repo.appending(path: "shared/identification/model.json"), to: folder.appending(path: "model.json"))
        return folder
    }

    /// A computer with Linux can't read a JPEG by itself: there `RJP_RAW_PHOTOS` holds `<name>.<width>x<height>.rgbx` files.
    static func pixels(_ name: String, shortSide: Int? = nil, longSide: Int? = nil) throws -> Pixels? {
        #if canImport(ImageIO)
        let data = try Data(contentsOf: photos.appending(path: name))
        if let shortSide { return try Photo.pixels(Photo.read(data, shortSide: shortSide)) }
        return nil
        #else
        guard let folder = ProcessInfo.processInfo.environment["RJP_RAW_PHOTOS"] else { return nil }
        for file in try FileManager.default.contentsOfDirectory(atPath: folder) where file.hasPrefix(name) {
            let size = file.split(separator: ".").dropLast().last!.split(separator: "x").compactMap { Int($0) }
            if longSide == nil ? size.min()! <= shortSide! : size.max() == longSide {
                return Pixels(bytes: try [UInt8](Data(contentsOf: URL(filePath: folder).appending(path: file))), width: size[0], height: size[1])
            }
        }
        return nil
        #endif
    }
}

@Suite(.serialized) struct VisionTests {
    @Test func recognisesPlantsLikeTheReference() async throws {
        guard let folder = try Shared.model() else { return }
        defer { try? FileManager.default.removeItem(at: folder) }
        let identifier = PlantIdentifier(folder: folder)
        for (name, expected) in try Shared.json("identification/expected.json") {
            guard let photo = try Shared.pixels(name, shortSide: PlantIdentifier.photoSide) else { continue }
            let matches = try await identifier.identify(photo)
            #expect(matches.sure == expected.object?["sure"]?.bool, "\(name)")
            let candidates = expected.object?["candidates"]?.array ?? []
            #expect(matches.best.first?.scientificName == candidates.first?.object?["species"]?.string, "\(name)")
            for candidate in candidates.prefix(3) {
                let species = candidate.object?["species"]?.string
                let found = matches.best.first { $0.scientificName == species }
                let difference = abs(Double(found?.similarity ?? 0) - (candidate.object?["similarity"]?.double ?? 9))
                #expect(difference < 0.02, "\(name): \(species ?? "?")")
            }
        }
    }

    @Test func cutsPlantsOutLikeTheReference() async throws {
        let cutter = PlantCutter(folder: Shared.repo.appending(path: "shared/cutout"))
        for (name, value) in try Shared.json("cutout/cutout.json") {
            #if canImport(ImageIO)
            let seen = try await cutter.look(jpeg: Data(contentsOf: Shared.photos.appending(path: name)))
            #else
            guard let photo = try Shared.pixels(name, longSide: 1024) else { continue }
            let seen = try await cutter.look(photo)
            #endif
            let expected = try #require(value.string.flatMap { Data(base64Encoded: $0) })
            let found = try #require(try await cutter.cut(seen))
            let both = pixels(Data(zip(expected, found).map { $0 & $1 }))
            let either = pixels(Data(zip(expected, found).map { $0 | $1 }))
            // Reading a JPEG differs a little between systems, so a few pixels along the edge may too.
            #expect(Double(both) / Double(either) > 0.95, "\(name)")
            // The middle of these photos is in the plant, so a tap there takes something away.
            let tapped = try #require(try await cutter.tap(seen, found, x: 0.5, y: 0.5))
            #expect(pixels(tapped) < pixels(found), "\(name)")
        }
    }

    private func pixels(_ cutout: Data) -> Int { cutout.reduce(0) { $0 + $1.nonzeroBitCount } }
}
