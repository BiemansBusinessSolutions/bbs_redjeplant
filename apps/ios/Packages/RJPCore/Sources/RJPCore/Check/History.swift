import Foundation

// What earlier plant checks and the care log mean for the next check. The rules are in shared/user-db/README.md (Plant
// checks); the vectors in shared/conformance/checks/ hold for every app. A port of apps/web/src/lib/check/history.ts.

/// What was advised: a `ResultKind` by name, or `changed` or `nothingLeft`; `causes` has the likeliest first.
public struct Advised: Hashable, Sendable {
    public static let changed = "changed"
    public static let nothingLeft = "nothing_left"

    public let result: String
    public let causes: [String]
    public init(_ result: String, _ causes: [String]) { (self.result, self.causes) = (result, causes) }
}

/// How it went after the advice.
public enum Outcome: String, CaseIterable, Sendable { case better, same, unknown }

/// An answer to a question; both are names from the plant DB.
public struct Answer: Hashable, Sendable {
    public let question: String
    public let answer: String
    public init(_ question: String, _ answer: String) { (self.question, self.answer) = (question, answer) }
}

public struct PastCheck: Identifiable, Hashable, Sendable {
    public let id: String
    public let symptom: String
    public let answers: [Answer]
    public let advised: Advised
    /// With the local offset; the first ten characters are the user's date.
    public let occurredAt: String
    /// Nil as long as nobody asked.
    public let outcome: Outcome?
    public let plantId: String
}

public enum CheckHistory {
    private static let askAfter = 14, askUntil = 60, countsFor = 120, movedFor = 21

    /// Answers that show a cause itself: with one of these it is still there, also when the advice did not help.
    private static let seen: [String: Set<Answer>] = [
        "too_wet": [Answer("soil", "wet"), Answer("touch", "mushy"), Answer("roots", "mushy")],
        "too_dry": [Answer("soil", "dry"), Answer("touch", "wrinkled"), Answer("roots", "silver")],
        "too_dark": [Answer("light", "dark")],
        "too_sunny": [Answer("light", "sun")],
        "spider_mites": [Answer("pest", "web"), Answer("pest_kind", "web")],
        "sap_pests": [Answer("pest", "sticky")],
        "mealybugs": [Answer("pest_kind", "fluff")],
        "scale": [Answer("pest_kind", "bumps")],
        "aphids": [Answer("pest_kind", "lice")],
        "fungus_gnats": [Answer("pest_kind", "flies")],
        "box_moth": [Answer("pest_kind", "caterpillars"), Answer("caterpillars", "yes")],
        "eaten": [Answer("pest_kind", "holes"), Answer("spot_look", "holes")],
    ]
    private static let lights = ["full_sun": "sun", "bright_indirect": "bright", "partial_shade": "half", "shade": "dark"]

    private static func daysSince(_ at: String, _ today: LocalDate) -> Int { LocalDate(at.prefix(10))?.days(until: today) ?? .max }

    /// The advice for this result, now that some causes were tried and did not help.
    public static func review(_ result: Advised, symptom: String, answers: [Answer], past: [PastCheck], today: LocalDate) -> Advised {
        let failed = past.filter { $0.symptom == symptom && $0.outcome == .same && daysSince($0.occurredAt, today) <= countsFor }
        // Of two causes, the advice was to start with the first.
        let tried = Set(failed.flatMap { $0.advised.causes.prefix($0.advised.result == ResultKind.two.rawValue ? 1 : .max) })
            .filter { (seen[$0] ?? []).isDisjoint(with: answers) }
        let left = result.causes.filter { !tried.contains($0) }
        if result.result == ResultKind.feelSoilFirst.rawValue { return Advised(result.result, left) }
        let named = result.causes.prefix(result.result == ResultKind.one.rawValue ? 1 : .max)
        if tried.isDisjoint(with: named) { return Advised(result.result, Array(named)) }
        return left.isEmpty ? Advised(Advised.nothingLeft, []) : Advised(Advised.changed, Array(left.prefix(named.count)))
    }

    /// Answers that the app has already, per question.
    public static func known(light: String?, events: [CareEventInput], today: LocalDate) -> [String: String] {
        func within(_ days: Int, _ types: String...) -> Bool { events.contains { types.contains($0.type) && daysSince($0.occurredAt, today) <= days } }
        var known: [String: String] = [:]
        if let light = light.flatMap({ lights[$0] }) { known["light"] = light }
        if within(movedFor, "moved", "repotted") { known["change"] = "moved" }
        // Fresh soil counts as food.
        let season = LocalDate(year: today.month < 4 ? today.year - 1 : today.year, month: 4, day: 1)!
        if within(season.days(until: today), "fertilised", "repotted") { known["fed"] = "season" }
        if within(0, "soil_wet") { known["soil"] = "wet" }
        return known
    }

    /// The last check, when it is time to ask how it went.
    public static func followUp(_ past: [PastCheck], today: LocalDate) -> PastCheck? {
        let last = past.compactMap { c in LocalTime.moment(c.occurredAt).map { ($0, c) } }.max { $0.0 < $1.0 }?.1
        guard let last, last.outcome == nil, !last.advised.causes.isEmpty, last.advised.result != ResultKind.feelSoilFirst.rawValue,
              (askAfter...askUntil).contains(daysSince(last.occurredAt, today)) else { return nil }
        return last
    }
}
