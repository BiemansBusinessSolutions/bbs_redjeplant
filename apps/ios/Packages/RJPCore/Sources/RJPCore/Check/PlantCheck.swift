import Foundation

// The plant check ("Red mij"): walks the ready-made question routes in the plant DB (shared/plant-db/README.md).
// All knowledge is in the data; this only follows the answers and finds the words that fit the plant.
// A port of apps/web/src/lib/check/check.ts; keep the two in step.

public enum CheckSeason: String, Sendable {
    case growing, autumn, winter

    /// April to September, October and November, December to March.
    public init(_ date: LocalDate) {
        switch date.month {
        case 4...9: self = .growing
        case 10, 11: self = .autumn
        default: self = .winter
        }
    }
}

public struct CheckPlant: Hashable, Sendable {
    /// Versions of a text, the most specific first (`<key>@<scope>`).
    public let scopes: [String]
    /// The plant's name as it stands in the middle of a sentence.
    public let name: String
    let routes: Int
}

/// An answer, or a symptom on the first screen, and the step it leads to.
public struct Choice: Identifiable, Hashable, Sendable {
    public let id: String
    let node: Int
}

public enum Step: Hashable, Sendable {
    case question(id: String, answers: [Choice])
    /// `causes` has the likeliest first. `next` is only there for `normal`: where to go on when there is something else.
    case result(ResultKind, causes: [String], next: Int? = nil)
}

public enum ResultKind: String, CaseIterable, Sendable {
    case one, two, open, normal
    case feelSoilFirst = "feel_soil_first"
}

/// An answer that was given and the step it led to. `known`: the app answered it from what it knows about the plant.
public struct Taken: Hashable, Sendable {
    /// The question on the first screen.
    public static let symptom = "symptom"
    /// Not a question: going on after "this is normal".
    public static let more = "normal"

    public let question: String
    public let answer: String
    public let step: Step
    public let known: Bool
}

extension PlantDb {
    private static let symptoms = ["yellow_leaves", "drooping", "brown_leaves", "dull_leaves", "small_leaves", "leaf_drop", "spots", "pests", "other"]

    /// Nil for an unknown plant and for an older database without the check.
    public func checkPlant(_ speciesId: String, _ lang: Lang) throws -> CheckPlant? {
        guard try db.hasColumn("name_nl", in: "species_check") else { return nil }
        // A database from before this language has no column for it.
        let name = "name_\(lang.rawValue)"
        let named = try db.hasColumn(name, in: "species_check") ? "c.\(name)" : "s.scientific_name"
        return try db.rows(
            """
            SELECT s.scientific_name, c.plant_group, c.leaf_cycle, c.place, \(named), c.routes
              FROM species_check c JOIN species s ON s.id = c.species_id WHERE c.species_id = ?1
            """, [.text(speciesId)],
        ) { CheckPlant(scopes: [genus($0.text(0)), $0.text(1), $0.text(2), $0.text(3)], name: $0.text(4), routes: $0.int(5)) }.first
    }

    /// The symptoms this plant can have, in the order of the tiles, each with the first step of its route.
    public func symptoms(of plant: CheckPlant, in season: CheckSeason) throws -> [Choice] {
        func order(_ choice: Choice) -> Int { Self.symptoms.firstIndex(of: choice.id) ?? -1 }
        return try db.rows("SELECT symptom, node FROM check_route WHERE routes = ?1 AND season = ?2", [.int(plant.routes), .text(season.rawValue)]) {
            Choice(id: $0.text(0), node: $0.int(1))
        }.sorted { order($0) < order($1) }
    }

    func checkStep(_ node: Int) throws -> Step {
        guard let body = try db.rows("SELECT body FROM check_node WHERE id = ?1", [.int(node)], { try JSON.parse($0.text(0)).array }).first ?? nil,
              let first = body.first?.string else { throw CoreError("plant check: no node \(node)") }
        let rest = body.dropFirst()
        if let kind = ResultKind(rawValue: first) {
            return kind == .normal ? .result(kind, causes: [], next: rest.first?.int) : .result(kind, causes: rest.compactMap(\.string))
        }
        guard let answers = try db.rows("SELECT answers FROM check_question WHERE id = ?1", [.text(first)], { try JSON.parse($0.text(0)).strings }).first ?? nil
        else { throw CoreError("plant check: no question \(first)") }
        // An answer without a step is not offered.
        return .question(id: first, answers: zip(answers, rest).compactMap { id, next in next.int.map { Choice(id: id, node: $0) } })
    }

    /// The step after this choice, past every question that the app knows the answer to.
    public func take(_ question: String, _ choice: Choice, known: [String: String]) throws -> [Taken] {
        var steps = [Taken(question: question, answer: choice.id, step: try checkStep(choice.node), known: false)]
        while case .question(let id, let answers) = steps.last!.step, let answer = answers.first(where: { $0.id == known[id] }) {
            steps.append(Taken(question: id, answer: answer.id, step: try checkStep(answer.node), known: true))
        }
        return steps
    }

    /// Going on after "this is normal", from the `next` of that result.
    public func takeMore(_ next: Int, known: [String: String]) throws -> [Taken] {
        try take(Taken.more, Choice(id: Taken.more, node: next), known: known)
    }
}

func genus(_ scientificName: String) -> String { String(scientificName.prefix { $0 != " " }) }

/// The questions and the advice in one language (shared/i18n/checks.<lang>.json).
public struct CheckTexts: Sendable {
    private let messages: [String: String]
    public init(_ messages: [String: String]) { self.messages = messages }
    public init(json: Data) throws { messages = try JSONDecoder().decode([String: String].self, from: json) }

    /// The most specific version of a text for this plant; nil when there is none.
    public func of(_ key: String, _ plant: CheckPlant?) -> String? {
        let text = plant?.scopes.lazy.compactMap { messages["\(key)@\($0)"] }.first ?? messages[key]
        return text?.replacingOccurrences(of: "{plant}", with: plant?.name ?? "")
    }

    /// What a check of a while ago found, in a few words.
    public func found(_ check: PastCheck, _ plant: CheckPlant?) -> String {
        let named = [ResultKind.one.rawValue, ResultKind.two.rawValue, Advised.changed].contains(check.advised.result)
        let key = named ? check.advised.causes.first.map { "cause.\($0).name" } : nil
        return of(key ?? "result.\(check.advised.result).title", plant) ?? ""
    }
}
