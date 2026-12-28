#if canImport(SQLite3)
import SQLite3
#else
import CSQLite
#endif
import Foundation

/// An error of SQLite, with its code and its own words.
public struct DatabaseError: Error, CustomStringConvertible {
    public let code: Int32
    public let description: String
}

/// A value that goes into a statement.
public enum Bind: Sendable {
    case null, int(Int), text(String), blob(Data)
    init(_ v: String?) { self = v.map(Bind.text) ?? .null }
    init(_ v: Int?) { self = v.map(Bind.int) ?? .null }
    init(_ v: Data?) { self = v.map(Bind.blob) ?? .null }
}

/// One connection to a SQLite file, over the SQLite of the system. Not thread-safe: use it from one place.
public final class Database {
    private let handle: OpaquePointer

    public init(path: String, readOnly: Bool = false) throws {
        var opened: OpaquePointer?
        let code = sqlite3_open_v2(path, &opened, readOnly ? SQLITE_OPEN_READONLY : SQLITE_OPEN_READWRITE | SQLITE_OPEN_CREATE, nil)
        guard code == SQLITE_OK, let opened else {
            let error = DatabaseError(code: code, description: opened.map { String(cString: sqlite3_errmsg($0)) } ?? "could not open \(path)")
            sqlite3_close_v2(opened)
            throw error
        }
        handle = opened
    }

    deinit { sqlite3_close_v2(handle) }

    private func error(_ code: Int32) -> DatabaseError { DatabaseError(code: code, description: String(cString: sqlite3_errmsg(handle))) }

    /// Runs every statement of an SQL script.
    public func run(script: String) throws {
        let code = sqlite3_exec(handle, script, nil, nil, nil)
        if code != SQLITE_OK { throw error(code) }
    }

    public func run(_ sql: String, _ values: [Bind] = []) throws { try each(sql, values) { _ in } }

    public func rows<T>(_ sql: String, _ values: [Bind] = [], _ read: (Row) throws -> T) throws -> [T] {
        var all: [T] = []
        try each(sql, values) { all.append(try read($0)) }
        return all
    }

    /// Hands over the rows one by one, so that a large table does not have to fit in memory.
    public func each(_ sql: String, _ values: [Bind] = [], _ read: (Row) throws -> Void) throws {
        var prepared: OpaquePointer?
        let code = sqlite3_prepare_v2(handle, sql, -1, &prepared, nil)
        guard code == SQLITE_OK, let statement = prepared else { throw error(code) }
        defer { sqlite3_finalize(statement) }
        // SQLite makes its own copy (SQLITE_TRANSIENT).
        let copy = unsafeBitCast(-1, to: sqlite3_destructor_type.self)
        for (i, value) in values.enumerated() {
            let at = Int32(i + 1)
            let bound = switch value {
            case .null: sqlite3_bind_null(statement, at)
            case .int(let v): sqlite3_bind_int64(statement, at, Int64(v))
            case .text(let v): sqlite3_bind_text(statement, at, v, Int32(v.utf8.count), copy)
            case .blob(let v): v.isEmpty ? sqlite3_bind_zeroblob(statement, at, 0) : v.withUnsafeBytes { sqlite3_bind_blob(statement, at, $0.baseAddress, Int32($0.count), copy) }
            }
            if bound != SQLITE_OK { throw error(bound) }
        }
        while true {
            switch sqlite3_step(statement) {
            case SQLITE_ROW: try read(Row(statement: statement))
            case SQLITE_DONE: return
            case let failed: throw error(failed)
            }
        }
    }

    /// All or nothing.
    public func transaction<T>(_ block: () throws -> T) throws -> T {
        try run("BEGIN IMMEDIATE")
        do {
            let result = try block()
            try run("COMMIT")
            return result
        } catch {
            try? run("ROLLBACK")
            throw error
        }
    }

    public func hasColumn(_ column: String, in table: String) throws -> Bool {
        try !rows("SELECT 1 FROM pragma_table_info(?) WHERE name = ?", [.text(table), .text(column)]) { _ in true }.isEmpty
    }
}

/// The row a statement stands on. Only valid until the next one.
public struct Row {
    fileprivate let statement: OpaquePointer

    public func isNull(_ i: Int) -> Bool { sqlite3_column_type(statement, Int32(i)) == SQLITE_NULL }
    public func text(_ i: Int) -> String {
        guard let start = sqlite3_column_text(statement, Int32(i)) else { return "" }
        return String(decoding: UnsafeBufferPointer(start: start, count: Int(sqlite3_column_bytes(statement, Int32(i)))), as: UTF8.self)
    }
    public func int(_ i: Int) -> Int { Int(sqlite3_column_int64(statement, Int32(i))) }
    public func blob(_ i: Int) -> Data {
        guard let start = sqlite3_column_blob(statement, Int32(i)) else { return Data() }
        return Data(bytes: start, count: Int(sqlite3_column_bytes(statement, Int32(i))))
    }
    public func textOrNil(_ i: Int) -> String? { isNull(i) ? nil : text(i) }
    public func intOrNil(_ i: Int) -> Int? { isNull(i) ? nil : int(i) }

    /// The value as it goes to other devices; pictures and cut-outs as base64.
    func json(_ i: Int) -> JSON {
        switch sqlite3_column_type(statement, Int32(i)) {
        case SQLITE_NULL: .null
        case SQLITE_INTEGER: .number(Double(int(i)))
        case SQLITE_BLOB: .string(blob(i).base64EncodedString())
        default: .string(text(i))
        }
    }
}
