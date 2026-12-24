import Foundation

/// One file from shared/user-db/migrations/.
public struct Migration: Sendable {
    public let name: String
    public let sql: String
    public init(name: String, sql: String) { (self.name, self.sql) = (name, sql) }
}

/// Runs the shared user-DB migrations (shared/user-db/README.md): files in lexical order, each exactly once, each in its own
/// transaction. Every file must match its SHA-256 in migrations.lock.json, so a changed file is never run. Bookkeeping lives
/// in this platform's own table, rjp_migrations.
public enum Migrator {
    @discardableResult
    public static func migrate(_ db: Database, _ migrations: [Migration], lock: [String: String]) throws -> [String] {
        try db.run("PRAGMA foreign_keys = ON")
        try db.run("CREATE TABLE IF NOT EXISTS rjp_migrations (name TEXT PRIMARY KEY, sha256 TEXT NOT NULL, applied_at TEXT NOT NULL) STRICT")
        let applied = Dictionary(uniqueKeysWithValues: try db.rows("SELECT name, sha256 FROM rjp_migrations") { ($0.text(0), $0.text(1)) })
        var ran: [String] = []
        for m in migrations.sorted(by: { $0.name < $1.name }) {
            let sha256 = sha256Hex(Data(m.sql.utf8))
            try require(m.name.wholeMatch(of: /[0-9]{4}_[a-z0-9_]+\.sql/) != nil, "bad migration file name: \(m.name)")
            try require(lock[m.name] == sha256, "\(m.name) does not match migrations.lock.json")
            if let done = applied[m.name] {
                try require(done == sha256, "\(m.name) changed after it was applied")
                continue
            }
            try db.transaction {
                try db.run(script: m.sql)
                try db.run("INSERT INTO rjp_migrations (name, sha256, applied_at) VALUES (?, ?, strftime('%Y-%m-%dT%H:%M:%fZ', 'now'))", [.text(m.name), .text(sha256)])
            }
            ran.append(m.name)
        }
        return ran
    }
}
