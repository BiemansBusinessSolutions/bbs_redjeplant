import Foundation

/// The user's own data, made by the shared migrations (shared/user-db/). It stays on this device, unless the user makes a
/// backup or turns on sync.
public actor UserStore {
    private let folder: URL
    private let file: URL
    private var repo: UserRepo?
    private let changed: @Sendable () -> Void

    /// `folder` holds the migrations and their lock; `changed` is called after every write.
    public init(migrations folder: URL, file: URL, changed: @escaping @Sendable () -> Void = {}) { (self.folder, self.file, self.changed) = (folder, file, changed) }

    public func read<T: Sendable>(_ block: @Sendable (UserRepo) throws -> T) throws -> T { try block(open()) }

    public func write<T: Sendable>(_ block: @Sendable (UserRepo) throws -> T) throws -> T {
        let result = try block(open())
        changed()
        return result
    }

    private func open() throws -> UserRepo {
        if let repo { return repo }
        let lock = try JSONDecoder().decode([String: String].self, from: Data(contentsOf: folder.appendingPathComponent("migrations.lock.json")))
        let migrations = try FileManager.default.contentsOfDirectory(atPath: folder.path).filter { $0.hasSuffix(".sql") }.map {
            Migration(name: $0, sql: try String(contentsOf: folder.appendingPathComponent($0), encoding: .utf8))
        }
        let db = try Database(path: file.path)
        try db.run("PRAGMA journal_mode = WAL")
        try Migrator.migrate(db, migrations, lock: lock)
        let made = try UserRepo(db)
        repo = made
        return made
    }
}
