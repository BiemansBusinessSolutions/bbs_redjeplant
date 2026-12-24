import Foundation
import Testing
@testable import RJPCore

/// Files the tests share with the other platforms.
enum Shared {
    static let repository = (0..<7).reduce(URL(fileURLWithPath: #filePath)) { url, _ in url.deletingLastPathComponent() }
    static let folder = repository.appendingPathComponent("shared")

    static func data(_ path: String) throws -> Data { try Data(contentsOf: folder.appendingPathComponent(path)) }
    static func json(_ path: String) throws -> JSON { try JSON.parse(data(path)) }
    static func files(_ path: String, ending: String) throws -> [String] {
        try FileManager.default.contentsOfDirectory(atPath: folder.appendingPathComponent(path).path).filter { $0.hasSuffix(ending) }.sorted().map { "\(path)/\($0)" }
    }

    static func temporaryFolder() throws -> URL {
        let url = FileManager.default.temporaryDirectory.appendingPathComponent("rjp-\(UUID().uuidString)")
        try FileManager.default.createDirectory(at: url, withIntermediateDirectories: true)
        return url
    }
}

extension JSON {
    func text(_ key: String) -> String? { self[key]?.string }
    func number(_ key: String) -> Int? { self[key]?.int }
    func list(_ key: String) -> [JSON] { self[key]?.array ?? [] }
}
