import Foundation
import RJPCore

/// A text of the app, from Localizable.strings as scripts/resources.py makes it. The build stops when a key does not exist.
nonisolated func t(_ key: String, _ values: String...) -> String {
    let text = Bundle.main.localizedString(forKey: key, value: nil, table: nil)
    return values.isEmpty ? text : String(format: text, arguments: values)
}

/// The text for a value of the plant DB or a key as shared/ uses it, such as `light` and `full_sun`, or `cause.thirsty`.
nonisolated func label(_ parts: String...) -> String { t(parts.joined(separator: ".").replacingOccurrences(of: ".", with: "_")) }

extension Lang {
    /// The language that the app is shown in.
    nonisolated static var current: Lang { Bundle.main.preferredLocalizations.first.flatMap { Lang(rawValue: String($0.prefix(2))) } ?? .en }

    nonisolated var locale: Locale { Locale(identifier: rawValue) }
}

extension String {
    /// The first letter small, for a label inside a sentence. German keeps its capitals.
    nonisolated var inSentence: String { Lang.current.rawValue == "de" ? self : prefix(1).lowercased() + dropFirst() }

    /// With places where a long word may break, for plant names in a narrow place.
    nonisolated var hyphenated: String {
        let locale = Lang.current.locale as CFLocale
        guard CFStringIsHyphenationAvailableForLocale(locale) else { return self }
        return split(separator: " ", omittingEmptySubsequences: false).map { word in
            guard word.count > 9 else { return String(word) }
            let text = NSMutableString(string: String(word))
            var end = text.length - 2
            while end > 2 {
                let at = CFStringGetHyphenationLocationBeforeIndex(text, end, CFRange(location: 0, length: text.length), 0, locale, nil)
                guard at != kCFNotFound, at > 2 else { break }
                text.insert("\u{AD}", at: at)
                end = at
            }
            return text as String
        }.joined(separator: " ")
    }
}

/// Moments of the care log are shown as the user experienced them: the date and time as written, not the phone's zone.
nonisolated func dayText(_ occurredAt: String) -> String { asWritten(occurredAt).map { $0.formatted(style(.long, nil)) } ?? "" }
nonisolated func momentText(_ occurredAt: String) -> String { asWritten(occurredAt).map { $0.formatted(style(.abbreviated, .shortened)) } ?? "" }
/// `4 maart`
nonisolated func dayText(_ date: LocalDate) -> String {
    var style = Date.FormatStyle(date: nil, time: nil, locale: Lang.current.locale).day().month(.wide)
    style.timeZone = .gmt
    return Date(timeIntervalSince1970: Double(date.epochDay) * 86_400).formatted(style)
}

private nonisolated func style(_ date: Date.FormatStyle.DateStyle, _ time: Date.FormatStyle.TimeStyle?) -> Date.FormatStyle {
    Date.FormatStyle(date: date, time: time, locale: Lang.current.locale, timeZone: .gmt)
}

private nonisolated func asWritten(_ occurredAt: String) -> Date? {
    try? Date(String(occurredAt.prefix(19)) + "Z", strategy: .iso8601)
}

/// "Water in 3 days", "Water today" or "Is thirsty"; nil when there is no rhythm to go by.
func thirstText(_ thirst: Thirst) -> String? {
    guard let days = thirst.days else { return nil }
    return switch days {
    case 2...: thirst.wet ? t("thirst_feel_in_days", "\(days)") : t("thirst_in_days", "\(days)")
    case 1: thirst.wet ? t("thirst_feel_tomorrow") : t("thirst_tomorrow")
    case 0: t("thirst_today")
    default: t("thirst_late")
    }
}

/// Days are counted on the local date as written, like the care engine.
func wateredText(_ lastWateredAt: String?, today: LocalDate) -> String {
    guard let lastWateredAt, let day = try? LocalTime.date(of: lastWateredAt) else { return t("plants_never_watered") }
    let days = day.days(until: today)
    return days <= 0 ? t("plants_watered_today") : days == 1 ? t("plants_watered_yesterday") : t("plants_watered_days_ago", "\(days)")
}

/// What an earlier check found, and how it went after it.
func foundText(_ past: PastCheck, _ texts: CheckTexts, _ plant: CheckPlant?) -> String {
    texts.found(past, plant) + (past.outcome.map { ", " + label("check.outcome", $0.rawValue) } ?? "")
}

/// A moment of the server (UTC) as a day here.
func dateText(_ utc: String?) -> String {
    guard let utc, let date = try? Date(utc, strategy: .iso8601) else { return "" }
    return date.formatted(Date.FormatStyle(date: .long, time: nil, locale: Lang.current.locale))
}

/// A moment on this phone.
func nowText(_ date: Date) -> String { date.formatted(Date.FormatStyle(locale: Lang.current.locale).day().month(.wide).hour().minute()) }
