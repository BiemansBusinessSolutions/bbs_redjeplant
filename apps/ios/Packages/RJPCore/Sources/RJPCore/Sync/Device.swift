import Foundation

/// A device of a garden (shared/sync/SPEC.md §9).
public struct Device: Hashable, Sendable, Identifiable {
    /// In hex.
    public let id: String
    /// Empty when it could not be read.
    public let name: String
    public let app: String?
    public let seen: LocalDate?

    private static let maxName = 60

    init(id: String, name: String, app: String?, seen: LocalDate?) { (self.id, self.name, self.app, self.seen) = (id, name, app, seen) }

    /// What another device wrote about itself, checked.
    init(id: String, json: String) throws {
        let json = try JSON.parse(json)
        let app = json["app"]?.string
        self.init(
            id: id, name: String(String.UnicodeScalarView((json["name"]?.string ?? "").unicodeScalars.prefix(Self.maxName))),
            app: ["web", "android", "ios"].contains(app) ? app : nil, seen: json["seen"]?.string.flatMap { LocalDate($0) },
        )
    }

    var json: String {
        JSON.object(["name": .string(name), "app": app.map(JSON.string) ?? .null, "seen": seen.map { .string($0.description) } ?? .null]).text
    }

    static func newId() -> String { hex(Data((0..<16).map { _ in UInt8.random(in: 0...255) })) }

    /// All devices in the garden: `own` first, then the one that was seen last.
    static func all(_ garden: Garden, _ keys: GardenKeys, own: Device) -> [Device] {
        let others = garden.devices.filter { $0.key != own.id }.map { id, data in
            (try? Device(id: id, json: keys.openDevice(id, data))) ?? Device(id: id, name: "", app: nil, seen: nil)
        }
        return [own] + others.sorted { ($0.seen?.description ?? "", $1.id) > ($1.seen?.description ?? "", $0.id) }
    }
}
