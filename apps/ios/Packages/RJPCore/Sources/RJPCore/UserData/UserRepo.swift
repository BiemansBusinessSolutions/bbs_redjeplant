import Foundation

/// Reads and writes My plants, the care log and reminders in the user DB (shared/user-db/migrations).
/// A port of apps/web/src/lib/userdb/repo.ts; keep the two in step. Not thread-safe: use one place.
public final class UserRepo {
    /// The care event types, in the order the log buttons show them.
    public static let quickEvents = ["watered", "fertilised", "repotted", "pruned", "pest_treated", "moved"]
    static let eventTypes = quickEvents + ["soil_wet", "note"]
    public static let maxIntervalDays = 3650

    let db: Database
    var clock: HlcClock
    private let now: () -> Date
    private let zone: () -> TimeZone

    /// Reads or creates this device's id and continues the clock above every stored `hlc`.
    public init(_ db: Database, now: @escaping () -> Date = { Date() }, zone: @escaping () -> TimeZone = { .autoupdatingCurrent }) throws {
        (self.db, self.now, self.zone) = (db, now, zone)
        let millis = { LocalTime.millis(now()) }
        let deviceId: String
        if let known = try db.rows("SELECT value FROM setting WHERE key = 'device_id'", [], { $0.text(0) }).first {
            deviceId = known
        } else {
            deviceId = Uuids.v7(millis())
            try db.run("INSERT INTO setting (key, value) VALUES ('device_id', ?)", [.text(deviceId)])
        }
        let all = ["plant", "care_event", "photo", "observation", "reminder"].map { "SELECT max(hlc) AS hlc FROM \($0)" }.joined(separator: " UNION ALL ")
        let last = try db.rows("SELECT max(hlc) FROM (\(all))", [], { $0.textOrNil(0) }).first ?? nil
        clock = HlcClock(deviceId: deviceId, last: last, now: millis)
    }

    public var today: LocalDate { LocalDate(now(), in: zone()) }

    /// This moment on the user's clock, for a care event.
    public var localNow: String { LocalTime.local(now(), zone()) }

    // MARK: Helpers

    struct Stamp {
        let at: Bind
        let hlc: Bind
    }

    /// Runs a write in a transaction with one record timestamp and a fresh hlc.
    func write<T>(_ block: (Stamp) throws -> T) throws -> T {
        try db.transaction { try block(Stamp(at: .text(LocalTime.utc(now())), hlc: .text(clock.tick()))) }
    }

    private func newId() -> String { Uuids.v7(LocalTime.millis(now())) }

    func count(_ sql: String, _ values: [Bind]) throws -> Int { try db.rows(sql, values) { $0.int(0) }.first ?? 0 }

    private func requirePlant(_ id: String) throws {
        try require(try count("SELECT count(*) FROM plant WHERE id = ? AND deleted_at IS NULL", [.text(id)]) == 1, "no plant \(id)")
    }

    /// Trimmed text, with an empty result stored as null.
    private func clean(_ v: String?) -> Bind {
        let text = v?.trimmingCharacters(in: .whitespacesAndNewlines) ?? ""
        return text.isEmpty ? .null : .text(text)
    }

    // MARK: Plants

    private static func last(_ type: String) -> String {
        """
        (SELECT e.occurred_at FROM care_event e WHERE e.plant_id = p.id AND e.type = '\(type)' AND e.deleted_at IS NULL
          ORDER BY e.occurred_at DESC, e.hlc DESC LIMIT 1)
        """
    }

    private static let plantSelect = """
        SELECT p.id, p.species_id, p.nickname, p.location, p.created_at,
        \(last("watered")), \(last("fertilised")), \(last("repotted")),
        p.pot_colour, p.pot_shape, p.pot_decoration, p.pot_diameter_cm, p.height_cm, p.drawing, p.light_at_location,
        \(last("soil_wet")), p.water_interval_days, p.rhythm_since, p.shown_as,
        -- Only with its picture: with sync, that can come later than the photo's row.
        (SELECT f.id FROM photo f JOIN photo_file x ON x.photo_id = f.id WHERE f.plant_id = p.id AND f.deleted_at IS NULL ORDER BY f.hlc DESC LIMIT 1),
        p.pot_decoration_colour
        FROM plant p WHERE p.deleted_at IS NULL
        """

    private func plant(_ r: Row) -> PlantRow {
        PlantRow(
            id: r.text(0), speciesId: r.textOrNil(1), nickname: r.textOrNil(2), location: r.textOrNil(3), createdAt: r.text(4),
            lastWateredAt: r.textOrNil(5), lastFertilisedAt: r.textOrNil(6), lastRepottedAt: r.textOrNil(7),
            look: PlantLook(
                potColour: r.textOrNil(8), potShape: r.textOrNil(9), potDecoration: r.textOrNil(10), potDecorationColour: r.textOrNil(20),
                potDiameterCm: r.intOrNil(11), heightCm: r.intOrNil(12), drawing: r.textOrNil(13), light: r.textOrNil(14), shownAs: r.textOrNil(18),
            ),
            lastWetAt: r.textOrNil(15), waterIntervalDays: r.intOrNil(16), rhythmSince: r.textOrNil(17), photoId: r.textOrNil(19),
        )
    }

    public func listPlants() throws -> [PlantRow] { try db.rows("\(Self.plantSelect) ORDER BY p.created_at DESC, p.hlc DESC", [], plant) }

    public func plant(id: String) throws -> PlantRow? { try db.rows("\(Self.plantSelect) AND p.id = ?", [.text(id)], plant).first }

    @discardableResult
    public func addPlant(speciesId: String?, nickname: String? = nil, location: String? = nil) throws -> String {
        let id = newId()
        try write { s in
            try db.run(
                "INSERT INTO plant (id, species_id, nickname, location, created_at, updated_at, hlc) VALUES (?, ?, ?, ?, ?, ?, ?)",
                [.text(id), Bind(speciesId), clean(nickname), clean(location), s.at, s.at, s.hlc],
            )
        }
        return id
    }

    public func updatePlant(_ id: String, nickname: String?, location: String?) throws {
        try write { s in
            try db.run(
                "UPDATE plant SET nickname = ?, location = ?, updated_at = ?, hlc = ? WHERE id = ? AND deleted_at IS NULL",
                [clean(nickname), clean(location), s.at, s.hlc, .text(id)],
            )
        }
    }

    /// Replaces the whole look; the database refuses values out of range.
    public func setLook(_ id: String, _ look: PlantLook) throws {
        try write { s in
            try db.run(
                """
                UPDATE plant SET pot_colour = ?, pot_shape = ?, pot_decoration = ?, pot_decoration_colour = ?, pot_diameter_cm = ?, height_cm = ?, drawing = ?,
                  light_at_location = ?, shown_as = ?, updated_at = ?, hlc = ? WHERE id = ? AND deleted_at IS NULL
                """,
                [
                    Bind(look.potColour), Bind(look.potShape), Bind(look.potDecoration), Bind(look.potDecorationColour), Bind(look.potDiameterCm), Bind(look.heightCm), Bind(look.drawing),
                    Bind(look.light), Bind(look.shownAs), s.at, s.hlc, .text(id),
                ],
            )
        }
    }

    /// Sets a rhythm of the user's own (nil: what the app suggests); a live water reminder follows with `days`.
    public func setRhythm(_ id: String, own: Int?, days: Int) throws {
        try require((1...Self.maxIntervalDays).contains(days), "invalid interval \(days)")
        try write { s in
            try db.run(
                "UPDATE plant SET water_interval_days = ?, rhythm_since = ?, updated_at = ?, hlc = ? WHERE id = ? AND deleted_at IS NULL",
                [Bind(own), s.at, s.at, s.hlc, .text(id)],
            )
            try db.run(
                """
                UPDATE reminder SET interval_days = ?, next_due_at = ?, updated_at = ?, hlc = ?
                 WHERE plant_id = ? AND kind = 'water' AND deleted_at IS NULL
                """,
                [.int(days), .text(try dueDate(id, .water, days).description), s.at, s.hlc, .text(id)],
            )
        }
    }

    /// The user keeps the rhythm as it is: offering another one starts from scratch.
    public func keepRhythm(_ id: String) throws { try write { try rhythmSince(id, $0) } }

    private func rhythmSince(_ id: String, _ s: Stamp) throws {
        try db.run("UPDATE plant SET rhythm_since = ?, updated_at = ?, hlc = ? WHERE id = ? AND deleted_at IS NULL", [s.at, s.at, s.hlc, .text(id)])
    }

    /// Tombstones the plant with its care events, reminders, checks and photos.
    public func deletePlant(_ id: String) throws {
        try write { s in
            try db.run("UPDATE plant SET deleted_at = ?, updated_at = ?, hlc = ? WHERE id = ? AND deleted_at IS NULL", [s.at, s.at, s.hlc, .text(id)])
            for table in ["care_event", "reminder", "observation"] {
                try db.run("UPDATE \(table) SET deleted_at = ?, updated_at = ?, hlc = ? WHERE plant_id = ? AND deleted_at IS NULL", [s.at, s.at, s.hlc, .text(id)])
            }
            try dropPhotos(id, s)
        }
    }

    // MARK: The photo of a plant (shared/user-db/README.md, Photos)

    /// Tombstones the plant's photos; the pictures themselves are gone for good.
    private func dropPhotos(_ plantId: String, _ s: Stamp) throws {
        try db.run("DELETE FROM photo_file WHERE photo_id IN (SELECT id FROM photo WHERE plant_id = ?)", [.text(plantId)])
        try db.run("UPDATE photo SET deleted_at = ?, updated_at = ?, hlc = ? WHERE plant_id = ? AND deleted_at IS NULL", [s.at, s.at, s.hlc, .text(plantId)])
    }

    private func show(_ plantId: String, as shownAs: String?, _ s: Stamp) throws {
        try db.run("UPDATE plant SET shown_as = ?, updated_at = ?, hlc = ? WHERE id = ?", [Bind(shownAs), s.at, s.hlc, .text(plantId)])
    }

    /// Stores the plant's photo, in place of the one it had, and shows it. Returns the photo's id.
    @discardableResult
    public func setPhoto(_ plantId: String, _ picture: Picture) throws -> String {
        let id = newId()
        try write { s in
            try requirePlant(plantId)
            try dropPhotos(plantId, s)
            try db.run(
                "INSERT INTO photo (id, plant_id, width, height, cutout, created_at, updated_at, hlc) VALUES (?, ?, ?, ?, ?, ?, ?, ?)",
                [.text(id), .text(plantId), .int(picture.width), .int(picture.height), Bind(picture.cutout), s.at, s.at, s.hlc],
            )
            try db.run("INSERT INTO photo_file (photo_id, jpeg) VALUES (?, ?)", [.text(id), .blob(picture.jpeg)])
            try show(plantId, as: picture.cutout != nil ? PlantLook.cutout : PlantLook.framed, s)
        }
        return id
    }

    /// Keeps which part of the photo is the plant (shared/cutout/README.md), and shows only that.
    public func setCutout(_ plantId: String, photoId: String, _ cutout: Data) throws {
        try write { s in
            try db.run(
                "UPDATE photo SET cutout = ?, updated_at = ?, hlc = ? WHERE id = ? AND plant_id = ? AND deleted_at IS NULL",
                [.blob(cutout), s.at, s.hlc, .text(photoId), .text(plantId)],
            )
            try require(try count("SELECT changes()", []) == 1, "no photo \(photoId)")
            try show(plantId, as: PlantLook.cutout, s)
        }
    }

    public func removePhoto(_ plantId: String) throws {
        try write { s in
            try dropPhotos(plantId, s)
            try show(plantId, as: nil, s)
        }
    }

    public func photo(_ id: String) throws -> Picture? {
        try db.rows("SELECT f.jpeg, p.width, p.height, p.cutout FROM photo p JOIN photo_file f ON f.photo_id = p.id WHERE p.id = ?", [.text(id)]) {
            Picture(jpeg: $0.blob(0), width: $0.int(1), height: $0.int(2), cutout: $0.isNull(3) ? nil : $0.blob(3))
        }.first
    }

    // MARK: Plant checks (shared/user-db/README.md, Plant checks)

    /// Keeps a finished check. A later one for the same symptom on the same day replaces it, unless its outcome is known.
    @discardableResult
    public func saveCheck(_ plantId: String, symptom: String, answers: [Answer], advised: Advised, at occurredAt: String) throws -> String {
        func list(_ all: [String]) -> JSON { .array(all.map(JSON.string)) }
        let new = newId()
        let symptoms = Bind.text(list([symptom]).text)
        let given = Bind.text(JSON.array(answers.map { list([$0.question, $0.answer]) }).text)
        let causes = Bind.text(list(advised.causes).text)
        return try write { s in
            try requirePlant(plantId)
            let same = try db.rows(
                """
                SELECT id FROM observation WHERE plant_id = ? AND symptoms = ? AND substr(occurred_at, 1, 10) = ?
                   AND result IS NOT NULL AND outcome IS NULL AND deleted_at IS NULL
                """, [.text(plantId), symptoms, .text(String(occurredAt.prefix(10)))],
            ) { $0.text(0) }.first
            if let same {
                try db.run(
                    "UPDATE observation SET occurred_at = ?, answers = ?, result = ?, causes = ?, updated_at = ?, hlc = ? WHERE id = ?",
                    [.text(occurredAt), given, .text(advised.result), causes, s.at, s.hlc, .text(same)],
                )
            } else {
                try db.run(
                    """
                    INSERT INTO observation (id, plant_id, symptoms, source, occurred_at, answers, result, causes, created_at, updated_at, hlc)
                    VALUES (?, ?, ?, 'user', ?, ?, ?, ?, ?, ?, ?)
                    """, [.text(new), .text(plantId), symptoms, .text(occurredAt), given, .text(advised.result), causes, s.at, s.at, s.hlc],
                )
            }
            return same ?? new
        }
    }

    /// Nil takes the outcome back.
    public func setOutcome(_ checkId: String, _ outcome: Outcome?) throws {
        try write { s in
            try db.run("UPDATE observation SET outcome = ?, updated_at = ?, hlc = ? WHERE id = ? AND deleted_at IS NULL", [Bind(outcome?.rawValue), s.at, s.hlc, .text(checkId)])
        }
    }

    public func deleteCheck(_ id: String) throws {
        try write { s in
            try db.run("UPDATE observation SET deleted_at = ?, updated_at = ?, hlc = ? WHERE id = ? AND deleted_at IS NULL", [s.at, s.at, s.hlc, .text(id)])
        }
    }

    /// Brings back a deleted check (undo of `deleteCheck`), but not that of a deleted plant.
    public func restoreCheck(_ id: String) throws {
        try write { s in
            try db.run(
                """
                UPDATE observation SET deleted_at = NULL, updated_at = ?, hlc = ? WHERE id = ? AND deleted_at IS NOT NULL
                   AND plant_id IN (SELECT id FROM plant WHERE deleted_at IS NULL)
                """, [s.at, s.hlc, .text(id)],
            )
        }
    }

    /// The checks of one plant, or of all, newest first.
    public func listChecks(_ plantId: String? = nil) throws -> [PastCheck] {
        try db.rows(
            """
            SELECT id, symptoms, answers, result, causes, occurred_at, outcome, plant_id FROM observation
             WHERE deleted_at IS NULL AND result IS NOT NULL AND (?1 IS NULL OR plant_id = ?1) ORDER BY occurred_at DESC, hlc DESC
            """, [Bind(plantId)],
        ) { r in
            func list(_ i: Int) throws -> [JSON] { r.isNull(i) ? [] : try JSON.parse(r.text(i)).array ?? [] }
            return PastCheck(
                id: r.text(0), symptom: try list(1).first?.string ?? "",
                answers: try list(2).compactMap(\.strings).filter { $0.count == 2 }.map { Answer($0[0], $0[1]) },
                advised: Advised(r.text(3), try list(4).compactMap(\.string)), occurredAt: r.text(5),
                outcome: r.textOrNil(6).flatMap { Outcome(rawValue: $0) }, plantId: r.text(7),
            )
        }
    }

    // MARK: The care log

    /// Logs a care event at `occurredAt` (RFC 3339 with the local offset), and moves the matching reminder.
    @discardableResult
    public func logCare(_ plantId: String, _ type: String, at occurredAt: String, note: String? = nil) throws -> String {
        try require(Self.eventTypes.contains(type), "unknown care event type \(type)")
        let id = newId()
        try write { s in
            try requirePlant(plantId)
            try db.run(
                "INSERT INTO care_event (id, plant_id, type, occurred_at, note, created_at, updated_at, hlc) VALUES (?, ?, ?, ?, ?, ?, ?, ?)",
                [.text(id), .text(plantId), .text(type), .text(occurredAt), clean(note), s.at, s.at, s.hlc],
            )
            try recompute(plantId, type, s)
        }
        return id
    }

    public func listCareEvents(_ plantId: String) throws -> [CareEventRow] {
        try db.rows(
            """
            SELECT id, plant_id, type, occurred_at, note FROM care_event
             WHERE plant_id = ? AND deleted_at IS NULL ORDER BY occurred_at DESC, hlc DESC
            """, [.text(plantId)],
        ) { CareEventRow(id: $0.text(0), plantId: $0.text(1), type: $0.text(2), occurredAt: $0.text(3), note: $0.textOrNil(4)) }
    }

    public func deleteCareEvent(_ id: String) throws {
        try write { s in
            try db.run("UPDATE care_event SET deleted_at = ?, updated_at = ?, hlc = ? WHERE id = ? AND deleted_at IS NULL", [s.at, s.at, s.hlc, .text(id)])
            try recompute(event: id, s)
        }
    }

    /// Brings back a deleted care event (undo of `deleteCareEvent`); refused when its plant is deleted.
    public func restoreCareEvent(_ id: String) throws {
        try write { s in
            let live = try count("SELECT count(*) FROM care_event e JOIN plant p ON p.id = e.plant_id WHERE e.id = ? AND p.deleted_at IS NULL", [.text(id)])
            try require(live == 1, "no care event \(id) on a live plant")
            try db.run("UPDATE care_event SET deleted_at = NULL, updated_at = ?, hlc = ? WHERE id = ? AND deleted_at IS NOT NULL", [s.at, s.hlc, .text(id)])
            try recompute(event: id, s)
        }
    }

    // MARK: Reminders (next_due_at rule: shared/user-db/README.md)

    /// The last matching event's local date + interval, else today; for water also after "still wet".
    private func dueDate(_ plantId: String, _ kind: ReminderKind, _ intervalDays: Int) throws -> LocalDate {
        func last(_ type: String) throws -> String? {
            try db.rows("SELECT max(occurred_at) FROM care_event WHERE plant_id = ? AND type = ? AND deleted_at IS NULL", [.text(plantId), .text(type)]) { $0.textOrNil(0) }.first ?? nil
        }
        return Watering.due(lastWateredAt: try last(kind.eventType), lastWetAt: kind == .water ? try last("soil_wet") : nil, intervalDays: intervalDays) ?? today
    }

    /// With `keepToday`, a reminder without an event keeps its date: "due today" would be another date on every device and every day.
    func recompute(_ plantId: String, _ type: String, _ s: Stamp, keepToday: Bool = false) throws {
        guard let kind = ReminderKind(event: type) else { return }
        if keepToday, try count("SELECT count(*) FROM care_event WHERE plant_id = ? AND type = ? AND deleted_at IS NULL", [.text(plantId), .text(kind.eventType)]) == 0 { return }
        let found = try db.rows(
            "SELECT id, interval_days, next_due_at FROM reminder WHERE plant_id = ? AND kind = ? AND deleted_at IS NULL", [.text(plantId), .text(kind.rawValue)],
        ) { (id: $0.text(0), days: $0.int(1), due: $0.text(2)) }
        guard let row = found.first else { return }
        let due = try dueDate(plantId, kind, row.days).description
        if due == row.due { return }
        try db.run("UPDATE reminder SET next_due_at = ?, updated_at = ?, hlc = ? WHERE id = ?", [.text(due), s.at, s.hlc, .text(row.id)])
    }

    private func recompute(event id: String, _ s: Stamp) throws {
        for e in try db.rows("SELECT plant_id, type FROM care_event WHERE id = ?", [.text(id)], { (plant: $0.text(0), type: $0.text(1)) }) { try recompute(e.plant, e.type, s) }
    }

    /// Sets (or changes) the plant's reminder of this kind; returns its id.
    @discardableResult
    public func setReminder(_ plantId: String, _ kind: ReminderKind, intervalDays: Int) throws -> String {
        try require((1...Self.maxIntervalDays).contains(intervalDays), "invalid interval \(intervalDays)")
        return try write { s in
            try requirePlant(plantId)
            let due = Bind.text(try dueDate(plantId, kind, intervalDays).description)
            let found = try db.rows("SELECT id, interval_days FROM reminder WHERE plant_id = ? AND kind = ? AND deleted_at IS NULL", [.text(plantId), .text(kind.rawValue)]) {
                (id: $0.text(0), days: $0.int(1))
            }
            if let row = found.first {
                if kind == .water, row.days != intervalDays { try rhythmSince(plantId, s) }
                try db.run("UPDATE reminder SET interval_days = ?, next_due_at = ?, updated_at = ?, hlc = ? WHERE id = ?", [.int(intervalDays), due, s.at, s.hlc, .text(row.id)])
                return row.id
            }
            let id = newId()
            try db.run(
                "INSERT INTO reminder (id, plant_id, kind, interval_days, next_due_at, created_at, updated_at, hlc) VALUES (?, ?, ?, ?, ?, ?, ?, ?)",
                [.text(id), .text(plantId), .text(kind.rawValue), .int(intervalDays), due, s.at, s.at, s.hlc],
            )
            return id
        }
    }

    public func deleteReminder(_ plantId: String, _ kind: ReminderKind) throws {
        try write { s in
            try db.run(
                "UPDATE reminder SET deleted_at = ?, updated_at = ?, hlc = ? WHERE plant_id = ? AND kind = ? AND deleted_at IS NULL",
                [s.at, s.at, s.hlc, .text(plantId), .text(kind.rawValue)],
            )
        }
    }

    /// Live reminders of live plants (one plant, or all), soonest first.
    public func listReminders(_ plantId: String? = nil) throws -> [ReminderRow] {
        try db.rows(
            """
            SELECT r.id, r.plant_id, r.kind, r.interval_days, r.next_due_at FROM reminder r
              JOIN plant p ON p.id = r.plant_id AND p.deleted_at IS NULL
             WHERE r.deleted_at IS NULL AND (?1 IS NULL OR r.plant_id = ?1) ORDER BY r.next_due_at, r.kind
            """, [Bind(plantId)],
        ) { r in
            guard let kind = ReminderKind(rawValue: r.text(2)), let due = LocalDate(r.text(4)) else { throw CoreError("reminder \(r.text(0)) is not valid") }
            return ReminderRow(id: r.text(0), plantId: r.text(1), kind: kind, intervalDays: r.int(3), nextDueAt: due)
        }
    }

    // MARK: Backup (shared/user-db/EXPORT.md)

    private func migrations() throws -> [String] { try db.rows("SELECT name FROM rjp_migrations ORDER BY name") { $0.text(0) } }

    /// Writes everything the user entered, deleted rows included, as a backup file. Row by row: photos make it large.
    public func exportBackup(_ out: (String) throws -> Void) throws {
        let names = JSON.array(try migrations().map(JSON.string)).text
        try out("{\"format\":\"\(Backup.format)\",\"version\":\(Backup.version),\"exported_at\":\"\(LocalTime.utc(now()))\",\"migrations\":\(names)")
        for (table, columns) in Backup.tables {
            try out(",\n\"\(table)\":[")
            var first = true
            try db.each("SELECT \(columns.map(\.name).joined(separator: ", ")) FROM \(table) ORDER BY id") { r in
                var row = Dictionary(uniqueKeysWithValues: columns.enumerated().map { ($1.name, r.json($0)) })
                if table == "photo" {
                    let picture = try photo(r.text(0))
                    // Its picture is still to come from another device, and a backup cannot have a photo without one.
                    if picture == nil, row["deleted_at"] == .null { return }
                    row["jpeg"] = picture.map { .string($0.jpeg.base64EncodedString()) } ?? .null
                }
                try out((first ? "\n" : ",\n") + JSON.object(row).text)
                first = false
            }
            try out("]")
        }
        try out("}\n")
    }

    /// Merges a backup file: per id, the row with the larger `hlc` wins, so an old backup cannot bring back something deleted
    /// later. All or nothing: a file with one invalid value changes nothing, and throws a `BackupError`.
    public func importBackup(_ json: Data) throws -> RestoreResult {
        let content = try Backup.parse(json, knownMigrations: Set(migrations()))
        return try db.transaction {
            var result = RestoreResult()
            var newest = ""
            for ((table, columns), entries) in zip(Backup.tables, content) {
                for entry in entries {
                    if let plantId = entry.plantId, try count("SELECT count(*) FROM plant WHERE id = ?", [.text(plantId)]) == 0 {
                        result.skipped += 1
                        continue
                    }
                    switch try merge(entry, into: table, columns.map(\.name)) {
                    case .inserted: result.inserted += 1
                    case .updated: result.updated += 1
                    case .skipped:
                        result.skipped += 1
                        continue
                    }
                    newest = max(newest, entry.hlc)
                }
            }
            if result.inserted + result.updated > 0 {
                // The next local change must sort after everything in the file.
                clock.observe(newest)
                let s = Stamp(at: .text(LocalTime.utc(now())), hlc: .text(clock.tick()))
                // Merged care events can move due dates.
                for r in try listReminders() { try recompute(r.plantId, r.kind.eventType, s) }
            }
            return result
        }
    }

    private enum Merged { case inserted, updated, skipped }

    private func merge(_ entry: Backup.Entry, into table: String, _ columns: [String]) throws -> Merged {
        let stored = try db.rows("SELECT hlc FROM \(table) WHERE id = ?", [.text(entry.id)]) { $0.text(0) }.first
        if let stored, entry.hlc <= stored { return .skipped }
        if stored == nil {
            try db.run("INSERT INTO \(table) (\(columns.joined(separator: ", "))) VALUES (\(columns.map { _ in "?" }.joined(separator: ", ")))", entry.values)
        } else {
            let changes = columns.dropFirst().map { "\($0) = ?" }.joined(separator: ", ")
            try db.run("UPDATE \(table) SET \(changes) WHERE id = ?", Array(entry.values.dropFirst()) + [.text(entry.id)])
        }
        if table == "photo" {
            try db.run("DELETE FROM photo_file WHERE photo_id = ?", [.text(entry.id)])
            if let picture = entry.picture { try db.run("INSERT INTO photo_file (photo_id, jpeg) VALUES (?, ?)", [.text(entry.id), .blob(picture)]) }
        }
        return stored == nil ? .inserted : .updated
    }
}
