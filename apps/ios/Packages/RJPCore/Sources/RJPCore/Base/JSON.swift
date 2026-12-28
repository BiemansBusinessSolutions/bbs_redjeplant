import Foundation

/// Any JSON value, for files whose shape is checked by hand (rules, recipes, rows of sync).
public enum JSON: Codable, Equatable, Sendable {
    case null
    case bool(Bool)
    case number(Double)
    case string(String)
    case array([JSON])
    case object([String: JSON])

    public init(from decoder: Decoder) throws {
        let value = try decoder.singleValueContainer()
        if let v = try? value.decode(String.self) { self = .string(v) }
        else if value.decodeNil() { self = .null }
        else if let v = try? value.decode(Bool.self) { self = .bool(v) }
        else if let v = try? value.decode(Double.self) { self = .number(v) }
        else if let v = try? value.decode([JSON].self) { self = .array(v) }
        else { self = .object(try value.decode([String: JSON].self)) }
    }

    public func encode(to encoder: Encoder) throws {
        var out = encoder.singleValueContainer()
        switch self {
        case .null: try out.encodeNil()
        case .bool(let v): try out.encode(v)
        case .number(let v): if let whole = Int64(exactly: v) { try out.encode(whole) } else { try out.encode(v) }
        case .string(let v): try out.encode(v)
        case .array(let v): try out.encode(v)
        case .object(let v): try out.encode(v)
        }
    }

    public static func parse(_ data: Data) throws -> JSON { try JSONDecoder().decode(JSON.self, from: data) }
    public static func parse(_ text: String) throws -> JSON { try parse(Data(text.utf8)) }

    /// Compact JSON text, with the keys of objects in order.
    public var text: String {
        let encoder = JSONEncoder()
        encoder.outputFormatting = [.sortedKeys, .withoutEscapingSlashes]
        // Every case above can be encoded, apart from a number that JSON does not have (NaN).
        return (try? encoder.encode(self)).map { String(decoding: $0, as: UTF8.self) } ?? "null"
    }

    public var string: String? { if case .string(let v) = self { v } else { nil } }
    public var double: Double? { if case .number(let v) = self { v } else { nil } }
    public var int: Int? { double.flatMap { Int(exactly: $0) } }
    public var bool: Bool? { if case .bool(let v) = self { v } else { nil } }
    public var array: [JSON]? { if case .array(let v) = self { v } else { nil } }
    public var object: [String: JSON]? { if case .object(let v) = self { v } else { nil } }
    public var strings: [String]? {
        guard let array else { return nil }
        let all = array.compactMap(\.string)
        return all.count == array.count ? all : nil
    }

    public subscript(key: String) -> JSON? { object?[key] }

    /// The value in a file that comes with the app or that was checked before; without it the file is broken.
    func need<T>(_ key: String, _ read: (JSON) -> T?) throws -> T {
        guard let value = self[key].flatMap(read) else { throw CoreError("\(key) is missing or not valid") }
        return value
    }
}

/// Something that should not happen: broken data in the app, or a call that makes no sense.
public struct CoreError: Error, CustomStringConvertible {
    public let description: String
    public init(_ description: String) { self.description = description }
}

func require(_ condition: Bool, _ message: @autoclosure () -> String) throws {
    if !condition { throw CoreError(message()) }
}
