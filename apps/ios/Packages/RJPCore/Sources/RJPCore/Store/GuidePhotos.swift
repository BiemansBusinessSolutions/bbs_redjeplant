import Foundation
#if canImport(FoundationNetworking)
import FoundationNetworking
#endif

/// The photos of the plant guide, from the site. The phone may remove the kept copies when it needs the room.
public struct GuidePhotos: Sendable {
    private let folder: URL
    private let send: Site.Send

    public init(folder: URL, send: @escaping Site.Send) { (self.folder, self.send) = (folder, send) }

    /// The file at `path` of the site, or nil when it cannot be had.
    public func load(_ path: String) async -> Data? {
        guard let url = URL(string: Site.url + path) else { return nil }
        let file = folder.appendingPathComponent(url.lastPathComponent)
        if let data = try? Data(contentsOf: file) { return data }
        guard let answer = try? await send(URLRequest(url: url), 4 * 1024 * 1024), answer.status == 200 else { return nil }
        try? FileManager.default.createDirectory(at: folder, withIntermediateDirectories: true)
        try? answer.body.write(to: file, options: .atomic)
        return answer.body
    }
}
