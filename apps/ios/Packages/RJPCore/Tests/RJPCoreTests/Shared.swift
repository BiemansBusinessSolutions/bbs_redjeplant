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

extension Shared {
    /// What the app gets at build time (apps/android/scripts/fetch-*.sh). CI must have them, so that no test is skipped there.
    static let plantDb = release("plant-db", "plant.db")
    static let idModel = release("id-model", "text_vectors.npy")
    static let mustHaveReleases = ProcessInfo.processInfo.environment["RJP_REQUIRE_RELEASES"] != nil

    private static func release(_ name: String, _ file: String) -> URL? {
        [repository.appendingPathComponent("apps/ios/\(name)"), repository.appendingPathComponent("apps/android/\(name)")]
            .first { FileManager.default.fileExists(atPath: $0.appendingPathComponent(file).path) }
    }

    static func migrations() throws -> [Migration] {
        try files("user-db/migrations", ending: ".sql").map { Migration(name: ($0 as NSString).lastPathComponent, sql: String(decoding: try data($0), as: UTF8.self)) }
    }
    static func lock() throws -> [String: String] { try #require(try json("user-db/migrations.lock.json").object).compactMapValues(\.string) }

    static func rules() throws -> [Rule] { try files("care-rules/rules", ending: ".json").flatMap { try CareEngine.parseRules(data($0)) } }

    /// The tables of shared/plant-db/schema.sql, without what needs its comments.
    static func plantSchema() throws -> String { String(decoding: try data("plant-db/schema.sql"), as: UTF8.self) }
}
