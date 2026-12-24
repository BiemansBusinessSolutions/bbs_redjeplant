import Foundation

/// An evaluator for the JsonLogic subset that care rules may use (shared/care-rules/README.md, "Allowed operators and exact
/// semantics"). It mirrors json-logic-js for that subset.
enum JsonLogic {
    static func apply(_ logic: JSON, _ data: [String: JSON]) throws -> JSON {
        switch logic {
        case .array(let items): .array(try items.map { try apply($0, data) })
        case .object(let node): try operation(node, data)
        default: logic
        }
    }

    /// JavaScript truthiness: false, null, 0, NaN, "" and [] are falsy.
    static func truthy(_ value: JSON) -> Bool {
        switch value {
        case .null: false
        case .bool(let v): v
        case .number(let v): v != 0 && !v.isNaN
        case .string(let v): !v.isEmpty
        case .array(let v): !v.isEmpty
        case .object: true
        }
    }

    private static func operation(_ node: [String: JSON], _ data: [String: JSON]) throws -> JSON {
        guard node.count == 1, let (op, raw) = node.first else { throw CoreError("a JsonLogic operation has exactly one key, got \(node.keys.sorted())") }
        if op == "var" {
            guard let name = raw.string else { throw CoreError("\"var\" must name a fact as a plain string") }
            return data[name] ?? .null
        }
        // json-logic-js wraps a single non-array argument in an array.
        let args = raw.array ?? [raw]
        func value(_ i: Int) throws -> JSON {
            guard i < args.count else { throw CoreError("\"\(op)\" needs more arguments") }
            return try apply(args[i], data)
        }
        switch op {
        case "and", "or":
            var last = JSON.null
            for arg in args {
                last = try apply(arg, data)
                if truthy(last) == (op == "or") { return last }
            }
            return last
        case "!": return .bool(!truthy(try value(0)))
        case "===": return .bool(strictEquals(try value(0), try value(1)))
        case "!==": return .bool(!strictEquals(try value(0), try value(1)))
        case "<", "<=", ">", ">=": return .bool(compare(op, try value(0), try value(1)))
        case "*": return .number(try args.reduce(1) { $0 * toNumber(try apply($1, data)) })
        case "in":
            let needle = try value(0)
            switch try value(1) {
            case .array(let all): return .bool(all.contains { strictEquals(needle, $0) })
            case .string(let text):
                guard let part = needle.string else { throw CoreError("\"in\" looks for a text in a text") }
                return .bool(part.isEmpty || text.contains(part))
            default: return .bool(false)
            }
        default: throw CoreError("JsonLogic operator \"\(op)\" is not supported")
        }
    }

    /// JavaScript ===: no coercion; numbers by value (NaN never equal); two lists are never the same one.
    private static func strictEquals(_ a: JSON, _ b: JSON) -> Bool {
        switch a {
        case .array, .object: false
        default: a == b
        }
    }

    /// JavaScript relational comparison: two strings compare by UTF-16 code units, everything else as numbers.
    private static func compare(_ op: String, _ a: JSON, _ b: JSON) -> Bool {
        func holds<T: Comparable>(_ x: T, _ y: T) -> Bool {
            switch op {
            case "<": x < y
            case "<=": x <= y
            case ">": x > y
            default: x >= y
            }
        }
        if let x = a.string, let y = b.string {
            return holds(x == y ? 0 : x.utf16.lexicographicallyPrecedes(y.utf16) ? -1 : 1, 0)
        }
        return holds(toNumber(a), toNumber(b))
    }

    /// JavaScript ToNumber for the value kinds used here.
    private static func toNumber(_ v: JSON) -> Double {
        switch v {
        case .null: return 0
        case .bool(let b): return b ? 1 : 0
        case .number(let n): return n
        case .string(let s):
            let text = s.trimmingCharacters(in: .whitespacesAndNewlines)
            return text.isEmpty ? 0 : Double(text) ?? .nan
        case .array(let a): return a.isEmpty ? 0 : a.count == 1 ? toNumber(a[0]) : .nan
        case .object: return .nan
        }
    }
}
