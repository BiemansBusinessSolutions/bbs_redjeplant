import Foundation

/// A calendar date without a time or a time zone, such as 2026-01-30.
public struct LocalDate: Hashable, Comparable, Sendable, CustomStringConvertible {
    public let year: Int
    public let month: Int
    public let day: Int

    /// Nil for a date that does not exist.
    public init?(year: Int, month: Int, day: Int) {
        guard (0...9999).contains(year), (1...12).contains(month), day >= 1, day <= Self.length(year: year, month: month) else { return nil }
        (self.year, self.month, self.day) = (year, month, day)
    }

    /// Reads `yyyy-MM-dd`, and nothing else.
    public init?(_ text: some StringProtocol) {
        let c = Array(text.utf8)
        guard c.count == 10, c[4] == UInt8(ascii: "-"), c[7] == UInt8(ascii: "-"),
              let y = digits(c[0..<4]), let m = digits(c[5..<7]), let d = digits(c[8..<10]) else { return nil }
        self.init(year: y, month: m, day: d)
    }

    /// The date `epochDay` days after 1970-01-01 (Howard Hinnant's civil_from_days).
    public init(epochDay: Int) {
        let z = epochDay + 719_468
        let era = floorDiv(z, 146_097)
        let doe = z - era * 146_097
        let yoe = (doe - doe / 1460 + doe / 36_524 - doe / 146_096) / 365
        let doy = doe - (365 * yoe + yoe / 4 - yoe / 100)
        let mp = (5 * doy + 2) / 153
        day = doy - (153 * mp + 2) / 5 + 1
        month = mp < 10 ? mp + 3 : mp - 9
        year = yoe + era * 400 + (month <= 2 ? 1 : 0)
    }

    public init(_ moment: Date, in zone: TimeZone) {
        self.init(epochDay: floorDiv(Int(floor(moment.timeIntervalSince1970)) + zone.secondsFromGMT(for: moment), 86_400))
    }

    public var epochDay: Int {
        let y = month <= 2 ? year - 1 : year
        let era = floorDiv(y, 400)
        let yoe = y - era * 400
        let doy = (153 * (month > 2 ? month - 3 : month + 9) + 2) / 5 + day - 1
        return era * 146_097 + yoe * 365 + yoe / 4 - yoe / 100 + doy - 719_468
    }

    public func adding(days: Int) -> LocalDate { LocalDate(epochDay: epochDay + days) }

    /// The days from this date until `other`; negative when that was earlier.
    public func days(until other: LocalDate) -> Int { other.epochDay - epochDay }

    public var description: String { "\(pad(year, 4))-\(pad(month, 2))-\(pad(day, 2))" }

    public static func < (a: LocalDate, b: LocalDate) -> Bool { (a.year, a.month, a.day) < (b.year, b.month, b.day) }

    private static func length(year: Int, month: Int) -> Int {
        switch month {
        case 2: (year % 4 == 0 && year % 100 != 0) || year % 400 == 0 ? 29 : 28
        case 4, 6, 9, 11: 30
        default: 31
        }
    }
}

/// Timestamps per shared/user-db/README.md: record timestamps are UTC with milliseconds; moments the user experienced keep
/// the local offset of that moment and are never converted to UTC.
public enum LocalTime {
    /// `2026-12-15T10:33:00.000Z`
    public static func utc(_ moment: Date) -> String {
        let ms = millis(moment)
        return "\(clock(floorDiv(ms, 1000))).\(pad(ms - floorDiv(ms, 1000) * 1000, 3))Z"
    }

    /// `2026-01-30T00:30:00+01:00`: the wall-clock time in `zone` with that moment's offset.
    public static func local(_ moment: Date, _ zone: TimeZone) -> String {
        let offset = zone.secondsFromGMT(for: moment)
        let minutes = abs(offset) / 60
        return "\(clock(Int(floor(moment.timeIntervalSince1970)) + offset))\(offset < 0 ? "-" : "+")\(pad(minutes / 60, 2)):\(pad(minutes % 60, 2))"
    }

    /// The local date of a stored moment: its first 10 characters, as written.
    public static func date(of occurredAt: String) throws -> LocalDate {
        guard let date = LocalDate(occurredAt.prefix(10)) else { throw CoreError("not a moment: \(occurredAt)") }
        return date
    }

    /// The moment of an RFC 3339 timestamp with an offset, or nil when it is not one.
    public static func moment(_ text: String) -> Moment? {
        let c = Array(text.utf8)
        guard c.count >= 20, let date = LocalDate(String(decoding: c[0..<10], as: UTF8.self)), c[10] == UInt8(ascii: "T"),
              let h = digits(c[11..<13]), c[13] == UInt8(ascii: ":"), let m = digits(c[14..<16]), c[16] == UInt8(ascii: ":"),
              let s = digits(c[17..<19]), h < 24, m < 60, s < 60 else { return nil }
        var at = 19
        var nanos = 0
        if c[at] == UInt8(ascii: ".") {
            let end = c[(at + 1)...].firstIndex { !(48...57).contains($0) } ?? c.count
            let count = end - at - 1
            guard (1...9).contains(count), let fraction = digits(c[(at + 1)..<end]) else { return nil }
            nanos = (count..<9).reduce(fraction) { n, _ in n * 10 }
            at = end
        }
        let zone = c[at...]
        var offset = 0
        if zone.count == 6, let sign = zone.first, sign == UInt8(ascii: "+") || sign == UInt8(ascii: "-"), c[at + 3] == UInt8(ascii: ":"),
           let oh = digits(c[(at + 1)..<(at + 3)]), let om = digits(c[(at + 4)..<(at + 6)]), oh * 60 + om <= 18 * 60, om < 60 {
            offset = (oh * 60 + om) * (sign == UInt8(ascii: "-") ? -60 : 60)
        } else if zone.count != 1 || zone.first != UInt8(ascii: "Z") {
            return nil
        }
        return Moment(seconds: date.epochDay * 86_400 + h * 3600 + m * 60 + s - offset, nanos: nanos)
    }

    /// Whole milliseconds since 1970.
    static func millis(_ moment: Date) -> Int { Int((moment.timeIntervalSince1970 * 1000).rounded()) }

    private static func clock(_ seconds: Int) -> String {
        let day = floorDiv(seconds, 86_400)
        let time = seconds - day * 86_400
        return "\(LocalDate(epochDay: day))T\(pad(time / 3600, 2)):\(pad(time / 60 % 60, 2)):\(pad(time % 60, 2))"
    }
}

/// A point in time, exact to the nanosecond.
public struct Moment: Comparable, Sendable {
    let seconds: Int
    let nanos: Int
    public static func < (a: Moment, b: Moment) -> Bool { (a.seconds, a.nanos) < (b.seconds, b.nanos) }
}

func floorDiv(_ a: Int, _ b: Int) -> Int { a >= 0 ? a / b : (a - b + 1) / b }

func pad(_ value: Int, _ length: Int, radix: Int = 10) -> String {
    let text = String(value, radix: radix)
    return String(repeating: "0", count: max(0, length - text.count)) + text
}

/// Digits only: `Int(_:)` would also take a sign.
func digits(_ bytes: ArraySlice<UInt8>) -> Int? {
    var value = 0
    for b in bytes {
        guard (48...57).contains(b) else { return nil }
        value = value * 10 + Int(b - 48)
    }
    return bytes.isEmpty ? nil : value
}
