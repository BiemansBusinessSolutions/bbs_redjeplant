import Foundation

/// A record from the server, decrypted.
struct PulledRecord: Sendable {
    /// Its name on the server, in hex.
    let name: String
    let version: Int
    /// `{"table": …, "row": {…}}`
    let json: String
}

/// A row that has to be pushed.
struct PendingRecord: Sendable {
    /// For a photo: its picture has to be stored first, or deleted after.
    enum PictureWork { case store, delete }

    let table: String
    let id: String
    let hlc: String
    /// The version it is based on; 0 when the server does not have it.
    let base: Int
    let json: String
    let picture: PictureWork?
}

/// The settings of sync. Like all settings they stay on this device. The code itself is not here but in the
/// keychain.
enum SyncSetting: String, CaseIterable {
    /// There only when sync is on; `1` once the user kept the code.
    case kept = "sync_kept"
    /// The moment of the last round that ended well.
    case last = "sync_last"
    case epoch = "sync_epoch"
    case since = "sync_since"
    /// The id of this device in the garden, in hex.
    case device = "sync_device"
    /// `1` when another device removed this one, until the user read that.
    case removed = "sync_removed"
    /// Rows came in that `syncSettle` did not look at yet.
    case settle = "sync_settle"
}

/// The user DB's side of sync (shared/sync/SPEC.md §5): which rows have to be pushed, and how rows from other devices are
/// merged. Knows nothing of encryption or the network. A port of apps/web/src/lib/userdb/sync-store.ts; keep the two in step.
extension UserRepo {
    func syncSettings() throws -> [SyncSetting: String] {
        try db.rows("SELECT key, value FROM setting WHERE key LIKE 'sync!_%' ESCAPE '!'") { ($0.text(0), $0.text(1)) }
            .reduce(into: [:]) { all, row in if let key = SyncSetting(rawValue: row.0) { all[key] = row.1 } }
    }

    /// Nil removes a setting.
    func setSync(_ settings: [SyncSetting: String?]) throws { try db.transaction { try set(settings) } }

    private func set(_ settings: [SyncSetting: String?]) throws {
        for (key, value) in settings {
            if let value {
                try db.run("INSERT INTO setting (key, value) VALUES (?1, ?2) ON CONFLICT (key) DO UPDATE SET value = ?2", [.text(key.rawValue), .text(value)])
            } else {
                try db.run("DELETE FROM setting WHERE key = ?", [.text(key.rawValue)])
            }
        }
    }

    /// Forgets what the server knows, so that everything is compared and pushed again.
    func syncStartOver(_ settings: [SyncSetting: String?] = [:]) throws {
        try db.transaction {
            try db.run("DELETE FROM sync_meta")
            try db.run("DELETE FROM sync_held")
            try set([.epoch: nil, .since: nil, .settle: nil])
            try set(settings)
        }
    }

    // MARK: Out

    /// Rows that changed here since they were last on the server, plants first.
    func syncPending(_ limit: Int) throws -> [PendingRecord] {
        var out: [PendingRecord] = []
        for (table, columns) in SyncedRows.tables where out.count < limit {
            let n = columns.count
            let hasPicture = table == "photo" ? "EXISTS (SELECT 1 FROM photo_file f WHERE f.photo_id = t.id)" : "0"
            out += try db.rows(
                """
                SELECT \(columns.map { "t.\($0.name)" }.joined(separator: ", ")), m.server_version, m.extra, \(hasPicture)
                  FROM \(table) t LEFT JOIN sync_meta m ON m.record_id = t.id
                 WHERE m.record_id IS NULL OR m.synced_hlc <> t.hlc ORDER BY t.id LIMIT ?
                """, [.int(limit - out.count)],
            ) { r in
                var row = try r.textOrNil(n + 1).flatMap { try JSON.parse($0).object } ?? [:]
                for (i, column) in columns.enumerated() { row[column.name] = r.json(i) }
                let base = r.intOrNil(n) ?? 0
                // A picture never changes: another one is another photo.
                let picture: PendingRecord.PictureWork? = table != "photo" ? nil : row["deleted_at"] != .null ? .delete : base == 0 && r.int(n + 2) == 1 ? .store : nil
                return PendingRecord(
                    table: table, id: row["id"]?.string ?? "", hlc: row["hlc"]?.string ?? "", base: base,
                    json: JSON.object(["table": .string(table), "row": .object(row)]).text, picture: picture,
                )
            }
        }
        return out
    }

    /// The server has these now. A row that changed in the meantime has another `hlc`, and is pushed again.
    func syncPushed(_ records: [(record: PendingRecord, version: Int)]) throws {
        try db.transaction { for (record, version) in records { try meta(record.id, record.table, version, record.hlc) } }
    }

    // MARK: In

    /// Merges one page, and remembers how far this device is.
    func syncApply(_ records: [PulledRecord], epoch: String, since: Int) throws {
        try db.transaction {
            var changed = false
            for record in records where try mergeSynced(record) { changed = true }
            try set([.epoch: epoch, .since: String(since)])
            if changed { try set([.settle: "1"]) }
        }
    }

    /// At the end of a pull: tries what had to wait, and puts right what two devices did at the same time. True when a row changed.
    func syncSettle() throws -> Bool {
        var changed = try syncSettings()[.settle] != nil
        try db.transaction {
            // A row can wait for another row that waits, but never further than the plant.
            for _ in 0..<2 {
                for record in try db.rows("SELECT name, version, record FROM sync_held", [], { PulledRecord(name: $0.text(0), version: $0.int(1), json: $0.text(2)) })
                where try mergeSynced(record) { changed = true }
            }
            if changed { try set([.settle: "1"]) }
        }
        guard changed else { return false }
        try write { s in
            // Two devices can each add a reminder or a photo; the newest stays, on every device the same one.
            for (table, per) in [("reminder", "plant_id, kind"), ("photo", "plant_id")] {
                try db.run(
                    """
                    UPDATE \(table) SET deleted_at = ?1, updated_at = ?1, hlc = ?2 WHERE id IN (
                      SELECT id FROM (SELECT id, row_number() OVER (PARTITION BY \(per) ORDER BY hlc DESC) AS n FROM \(table) WHERE deleted_at IS NULL)
                      WHERE n > 1)
                    """, [s.at, s.hlc],
                )
            }
            // The photo of a plant that another device deleted goes with it.
            try db.run(
                """
                UPDATE photo SET deleted_at = ?1, updated_at = ?1, hlc = ?2
                 WHERE deleted_at IS NULL AND plant_id IN (SELECT id FROM plant WHERE deleted_at IS NOT NULL)
                """, [s.at, s.hlc],
            )
            try db.run("DELETE FROM photo_file WHERE photo_id IN (SELECT id FROM photo WHERE deleted_at IS NOT NULL)")
            for r in try listReminders() { try recompute(r.plantId, r.kind.eventType, s, keepToday: true) }
            try set([.settle: nil])
        }
        return true
    }

    /// True when a row changed.
    private func mergeSynced(_ record: PulledRecord) throws -> Bool {
        func hold() throws -> Bool {
            try db.run(
                "INSERT INTO sync_held (name, version, record) VALUES (?1, ?2, ?3) ON CONFLICT (name) DO UPDATE SET version = ?2, record = ?3 WHERE ?2 >= version",
                [.text(record.name), .int(record.version), .text(record.json)],
            )
            return false
        }
        let json = try JSON.parse(record.json)
        guard let table = json["table"]?.string, let columns = SyncedRows.tables.first(where: { $0.name == table })?.columns else { return try hold() }
        let id = json["row"]?["id"]?.string ?? ""
        let known = try db.rows("SELECT server_version, synced_hlc FROM sync_meta WHERE record_id = ?", [.text(id)]) { (version: $0.int(0), hlc: $0.text(1)) }.first
        if let known, known.version > record.version {
            try db.run("DELETE FROM sync_held WHERE name = ? AND version <= ?", [.text(record.name), .int(record.version)])
            return false
        }
        let stored = try db.rows("SELECT hlc FROM \(table) WHERE id = ?", [.text(id)]) { $0.text(0) }.first
        guard let row = json["row"]?.object, let values = SyncedRows.values(row, columns), let hlc = row["hlc"]?.string else {
            // The row here must not be pushed over the newer one that this app cannot read.
            if let stored { try meta(id, table, record.version, stored) }
            return try hold()
        }
        if table != "plant", try count("SELECT count(*) FROM plant WHERE id = ?", [Bind(row["plant_id"]?.string)]) == 0 { return try hold() }
        try db.run("DELETE FROM sync_held WHERE name = ?", [.text(record.name)])
        clock.observe(hlc)
        let newer = stored.map { hlc > $0 } ?? true
        if newer {
            let names = columns.map(\.name)
            try db.run(
                """
                INSERT INTO \(table) (\(names.joined(separator: ", "))) VALUES (\(names.map { _ in "?" }.joined(separator: ", ")))
                ON CONFLICT (id) DO UPDATE SET \(names.dropFirst().map { "\($0) = excluded.\($0)" }.joined(separator: ", "))
                """, values,
            )
        }
        // Our own change, of which the answer got lost. For a deleted photo the picture still has to go: push it once more.
        let unfinished = table == "photo" && (row["deleted_at"] ?? .null) != .null && hlc == stored && known?.hlc != hlc
        let own = Set(columns.map(\.name))
        try meta(id, table, record.version, unfinished ? "" : hlc, extra: row.filter { !own.contains($0.key) })
        return newer
    }

    /// Without `extra`, what was known of a newer app's columns stays.
    private func meta(_ id: String, _ table: String, _ version: Int, _ hlc: String, extra: [String: JSON]? = nil) throws {
        let kept = extra.flatMap { $0.isEmpty ? nil : JSON.object($0).text }
        try db.run(
            """
            INSERT INTO sync_meta (record_id, table_name, server_version, synced_hlc, extra) VALUES (?1, ?2, ?3, ?4, ?5)
            ON CONFLICT (record_id) DO UPDATE SET server_version = ?3, synced_hlc = ?4\(extra == nil ? "" : ", extra = ?5")
            """, [.text(id), .text(table), .int(version), .text(hlc), Bind(kept)],
        )
    }

    // MARK: Pictures

    /// Photos that came without their picture.
    func syncMissingPictures() throws -> [String] {
        try db.rows(
            """
            SELECT f.id FROM photo f JOIN plant p ON p.id = f.plant_id AND p.deleted_at IS NULL
             WHERE f.deleted_at IS NULL AND NOT EXISTS (SELECT 1 FROM photo_file x WHERE x.photo_id = f.id)
            """,
        ) { $0.text(0) }
    }

    /// The database refuses what is not a JPEG of at most 2 MiB.
    func syncStorePicture(_ photoId: String, _ jpeg: Data) throws -> Bool {
        let before = try count("SELECT count(*) FROM photo_file", [])
        try db.run("INSERT OR IGNORE INTO photo_file (photo_id, jpeg) SELECT id, ?2 FROM photo WHERE id = ?1 AND deleted_at IS NULL", [.text(photoId), .blob(jpeg)])
        return try count("SELECT count(*) FROM photo_file", []) > before
    }
}
