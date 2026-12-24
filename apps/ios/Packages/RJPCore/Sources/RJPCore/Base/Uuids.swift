import Foundation

/// Identifiers per shared/ids/SPEC.md: UUIDv7 for user data, UUIDv5 for plant data. Canonical lowercase form.
public enum Uuids {
    /// The project namespace for plant-DB entities (fixed forever).
    public static let plantNamespace = "897fbd33-025e-4924-985e-01cd29f47153"

    public static func isCanonical(_ value: String) -> Bool {
        let c = Array(value.utf8)
        return c.count == 36 && c.enumerated().allSatisfy { i, b in
            [8, 13, 18, 23].contains(i) ? b == UInt8(ascii: "-") : (48...57).contains(b) || (97...102).contains(b)
        }
    }

    public static func isV7(_ value: String) -> Bool {
        let c = Array(value.utf8)
        return isCanonical(value) && c[14] == UInt8(ascii: "7") && "89ab".utf8.contains(c[19])
    }

    /// RFC 9562 §5.5: SHA-1 over namespace bytes + UTF-8 name, version 5, variant 10.
    public static func v5(namespace: String, name: String) throws -> String {
        guard isCanonical(namespace) else { throw CoreError("not a canonical UUID: \(namespace)") }
        let digits = Array(namespace.replacingOccurrences(of: "-", with: ""))
        let bytes = stride(from: 0, to: 32, by: 2).map { UInt8(String(digits[$0...($0 + 1)]), radix: 16)! }
        return format(Array(sha1(Data(bytes + Array(name.utf8))).prefix(16)), version: 5)
    }

    /// RFC 9562 §5.7: 48-bit Unix milliseconds, version 7, then random bits.
    public static func v7(_ unixMillis: Int) -> String {
        var random = SystemRandomNumberGenerator()
        let time = (0..<6).map { UInt8(truncatingIfNeeded: unixMillis >> (8 * (5 - $0))) }
        return format(time + (0..<10).map { _ in UInt8.random(in: 0...255, using: &random) }, version: 7)
    }

    private static func format(_ source: [UInt8], version: UInt8) -> String {
        var bytes = source
        bytes[6] = (bytes[6] & 0x0f) | (version << 4)
        bytes[8] = (bytes[8] & 0x3f) | 0x80
        return [0..<4, 4..<6, 6..<8, 8..<10, 10..<16].map { hex(bytes[$0]) }.joined(separator: "-")
    }
}
