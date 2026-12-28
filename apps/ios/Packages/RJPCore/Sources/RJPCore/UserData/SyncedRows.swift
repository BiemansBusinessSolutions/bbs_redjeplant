import Foundation

/// The rows that go between devices (shared/user-db/README.md, Rows from another device), and a strict check of them. They are
/// untrusted: every value is checked before anything is written. A port of apps/web/src/lib/userdb/rows.ts; keep the two in step.
enum SyncedRows {
    private static let maxText = 2000

    /// Checks one value (never null) and returns it as it goes into the database, or nil when it is invalid.
    typealias Check = @Sendable (JSON) -> Bind?

    struct Column: Sendable {
        let name: String
        let optional: Bool
        let read: Check
    }

    private static func string(_ valid: @escaping @Sendable (String) -> Bool) -> Check { { v in v.string.flatMap { valid($0) ? .text($0) : nil } } }
    private static func oneOf(_ values: String...) -> Check { string { values.contains($0) } }
    private static func upTo(_ max: Int) -> Check { { v in v.int.flatMap { (1...max).contains($0) ? .int($0) : nil } } }

    @Sendable private static func isUtc(_ s: String) -> Bool {
        s.wholeMatch(of: /[0-9]{4}-[0-9]{2}-[0-9]{2}T[0-9]{2}:[0-9]{2}:[0-9]{2}(\.[0-9]{1,9})?Z/) != nil
    }
    @Sendable private static func isName(_ s: String) -> Bool {
        (1...40).contains(s.utf8.count) && s.utf8.allSatisfy { (97...122).contains($0) || (48...57).contains($0) || $0 == UInt8(ascii: "_") }
    }

    private static let uuid = string { Uuids.isCanonical($0) }
    private static let utc = string(isUtc)
    private static let text = string { $0.utf16.count <= maxText }

    // The shape alone lets month 19 through, and the app would get stuck on such a date.
    private static let date = string { LocalDate($0) != nil }
    private static let local = string { LocalTime.moment($0) != nil }
    /// The user chose or kept a rhythm at this moment: the app compares with it, so it must exist.
    private static let realUtc = string { isUtc($0) && LocalTime.moment($0) != nil }

    private static let hlc = string { s in
        let c = Array(s.utf8)
        return c.count == 55 && c[13] == UInt8(ascii: "-") && c[18] == UInt8(ascii: "-") && digits(c[0..<13]) != nil
            && c[14..<18].allSatisfy { (48...57).contains($0) || (97...102).contains($0) } && Uuids.isCanonical(String(decoding: c[19...], as: UTF8.self))
    }

    /// A name from a list that may grow; an app that does not know it draws what it would without one.
    private static let name = string(isName)

    /// A list of names as the compact JSON text that is in the database, such as ["too_wet"], at most 20 long.
    private static func names(needed: Bool) -> Check {
        string { s in
            guard let all = (try? JSON.parse(s))?.strings, all.count <= 20, all.allSatisfy(isName), !needed || !all.isEmpty else { return false }
            return s == JSON.array(all.map(JSON.string)).text
        }
    }
    /// [["soil","wet"]]
    private static let answers = string { s in
        guard let all = (try? JSON.parse(s))?.array, all.count <= 20 else { return false }
        let pairs = all.compactMap(\.strings).filter { $0.count == 2 && $0.allSatisfy(isName) }
        return pairs.count == all.count && s == JSON.array(all).text
    }

    /// Base64 of 8192 bytes (shared/cutout/README.md).
    private static let cutout: Check = { v in
        guard let s = v.string, let bits = Data(base64Encoded: s), bits.count == Cutout.bytes, bits.base64EncodedString() == s else { return nil }
        return .blob(bits)
    }

    private static func needed(_ name: String, _ read: @escaping Check) -> Column { Column(name: name, optional: false, read: read) }
    private static func optional(_ name: String, _ read: @escaping Check) -> Column { Column(name: name, optional: true, read: read) }
    private static let record = [needed("created_at", utc), needed("updated_at", utc), optional("deleted_at", utc), needed("hlc", hlc)]

    /// The tables in insert order, with their columns; the first is the id.
    static let tables: [(name: String, columns: [Column])] = [
        ("plant", [
            needed("id", uuid), optional("species_id", uuid), optional("nickname", text), optional("location", text),
            optional("light_at_location", oneOf("full_sun", "bright_indirect", "partial_shade", "shade")), optional("acquired_on", date),
            optional("pot_colour", name), optional("pot_shape", name), optional("pot_decoration", name), optional("pot_decoration_colour", name),
            optional("pot_diameter_cm", upTo(200)), optional("height_cm", upTo(1000)), optional("drawing", text),
            optional("water_interval_days", upTo(3650)), optional("rhythm_since", realUtc), optional("shown_as", name),
        ] + record),
        ("care_event", [
            needed("id", uuid), needed("plant_id", uuid),
            needed("type", oneOf("watered", "soil_wet", "fertilised", "repotted", "moved", "pruned", "pest_treated", "note")),
            needed("occurred_at", local), optional("note", text),
        ] + record),
        ("reminder", [
            needed("id", uuid), needed("plant_id", uuid), needed("kind", oneOf("water", "fertilise", "repot")),
            needed("interval_days", upTo(36_500)), needed("next_due_at", date),
        ] + record),
        // Its picture travels by itself, and lives in a table of its own.
        ("photo", [needed("id", uuid), needed("plant_id", uuid), needed("width", upTo(2048)), needed("height", upTo(2048)), optional("cutout", cutout)] + record),
        ("observation", [
            needed("id", uuid), needed("plant_id", uuid), needed("symptoms", names(needed: true)), needed("source", oneOf("user", "photo")),
            needed("occurred_at", local), optional("answers", answers), optional("result", name),
            optional("causes", names(needed: false)), optional("outcome", oneOf("better", "same", "unknown")),
        ] + record),
    ]

    /// One row from another device (shared/sync/SPEC.md §5), checked, in the order of the columns. Nil
    /// when a value does not pass: a newer app may know what it means.
    static func values(_ row: [String: JSON], _ columns: [Column]) -> [Bind]? {
        var values: [Bind] = []
        for column in columns {
            let value = row[column.name] ?? .null
            if value == .null, column.optional { values.append(.null) } else if let read = column.read(value) { values.append(read) } else { return nil }
        }
        return values
    }
}
