import Foundation

/// The user's own data, made by the shared migrations (shared/user-db/). It stays on this device, unless the user makes a
/// backup or turns on sync.
public actor UserStore {
    /// Who changed something: the user, or another device through sync.
    public enum Change: Sendable { case here, synced }

    private let make: @Sendable () throws -> UserRepo
    private let changed: @Sendable (Change) -> Void
    private var repo: UserRepo?

    init(changed: @escaping @Sendable (Change) -> Void = { _ in }, _ make: @escaping @Sendable () throws -> UserRepo) { (self.make, self.changed) = (make, changed) }

    /// `folder` holds the migrations and their lock; `changed` is called after every write.
    public init(migrations folder: URL, file: URL, changed: @escaping @Sendable (Change) -> Void = { _ in }) {
        self.init(changed: changed) {
            let lock = try JSONDecoder().decode([String: String].self, from: Data(contentsOf: folder.appendingPathComponent("migrations.lock.json")))
            let migrations = try FileManager.default.contentsOfDirectory(atPath: folder.path).filter { $0.hasSuffix(".sql") }.map {
                Migration(name: $0, sql: try String(contentsOf: folder.appendingPathComponent($0), encoding: .utf8))
            }
            let db = try Database(path: file.path)
            try db.run("PRAGMA journal_mode = WAL")
            try Migrator.migrate(db, migrations, lock: lock)
            return try UserRepo(db)
        }
    }

    public func read<T: Sendable>(_ block: @Sendable (UserRepo) throws -> T) throws -> T { try block(open()) }

    public func write<T: Sendable>(_ block: @Sendable (UserRepo) throws -> T) throws -> T {
        let result = try block(open())
        changed(.here)
        return result
    }

    /// A write of sync. It tells about it only when `told` says that the user's data changed.
    @discardableResult
    func merge<T: Sendable>(told: @Sendable (T) -> Bool = { _ in false }, _ block: @Sendable (UserRepo) throws -> T) throws -> T {
        let result = try block(open())
        if told(result) { changed(.synced) }
        return result
    }

    private func open() throws -> UserRepo {
        if let repo { return repo }
        let made = try make()
        repo = made
        return made
    }
}
