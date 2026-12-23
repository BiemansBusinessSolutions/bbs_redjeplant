import Foundation

/// A care rule from shared/care-rules/rules/<name>.json.
public struct Rule: Sendable {
    public let id: String
    public let weight: Int
    public let cause: String
    public let actions: [String]
    let condition: JSON
}

/// One matched rule, in ranked order. `cause` and `actions` are i18n keys.
public struct Advice: Hashable, Sendable {
    public let ruleId: String
    public let cause: String
    public let actions: [String]
    public let weight: Int
}

public enum CareEngine {
    /// Parses one rule file: {"rules": [...]}.
    public static func parseRules(_ json: Data) throws -> [Rule] {
        try JSON.parse(json).need("rules", \.array).map { r in
            Rule(
                id: try r.need("id", \.string), weight: try r.need("weight", \.int), cause: try r.need("cause", \.string),
                actions: try r.need("actions", \.strings), condition: try r.need("when") { $0 },
            )
        }
    }

    /// Matching rules, sorted by weight descending, then id ascending (byte order; ids are ASCII).
    public static func evaluate(_ facts: Facts, _ rules: [Rule]) throws -> [Advice] {
        let data = facts.logicData
        return try rules.filter { JsonLogic.truthy(try JsonLogic.apply($0.condition, data)) }
            .map { Advice(ruleId: $0.id, cause: $0.cause, actions: $0.actions, weight: $0.weight) }
            .sorted { $0.weight != $1.weight ? $0.weight > $1.weight : $0.ruleId < $1.ruleId }
    }
}
