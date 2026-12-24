import Foundation

public enum Season: String, Sendable { case winter, spring, summer, autumn }

/// A care event; `occurredAt` is RFC 3339 with the user's local offset, e.g. 2026-01-30T20:00:00+01:00.
public struct CareEventInput: Sendable {
    public let type: String
    public let occurredAt: String
    public init(type: String, occurredAt: String) { (self.type, self.occurredAt) = (type, occurredAt) }
}

/// The facts object of shared/care-rules/facts.schema.json, computed per shared/care-rules/README.md §1.
public struct Facts: Sendable {
    let daysSinceWatered: Int?
    let daysSinceFertilised: Int?
    let daysSinceRepotted: Int?
    let season: Season
    let waterNeed: String
    let soilMoisture: String
    let light: String
    let repotIntervalMonths: Int
    let symptoms: [String]

    /// `today` is the local calendar date.
    init(waterNeed: String, soilMoisture: String, light: String, repotIntervalMonths: Int, events: [CareEventInput], symptoms: [String], today: LocalDate) throws {
        func daysSince(_ type: String) throws -> Int? {
            // The date as written in the event's own offset, never converted to UTC.
            try events.filter { $0.type == type }.map { try LocalTime.date(of: $0.occurredAt).days(until: today) }.filter { $0 >= 0 }.min()
        }
        daysSinceWatered = try daysSince("watered")
        daysSinceFertilised = try daysSince("fertilised")
        daysSinceRepotted = try daysSince("repotted")
        season = switch today.month {
        case 12, 1, 2: .winter
        case 3...5: .spring
        case 6...8: .summer
        default: .autumn
        }
        (self.waterNeed, self.soilMoisture, self.light, self.repotIntervalMonths) = (waterNeed, soilMoisture, light, repotIntervalMonths)
        self.symptoms = Set(symptoms).sorted()
    }

    /// The facts as JsonLogic data, with the snake_case keys rules use.
    var logicData: [String: JSON] {
        func number(_ v: Int?) -> JSON { v.map { .number(Double($0)) } ?? .null }
        return [
            "days_since_watered": number(daysSinceWatered),
            "days_since_fertilised": number(daysSinceFertilised),
            "days_since_repotted": number(daysSinceRepotted),
            "season": .string(season.rawValue),
            "water_need": .string(waterNeed),
            "soil_moisture_pref": .string(soilMoisture),
            "light_pref": .string(light),
            "repot_interval_months": number(repotIntervalMonths),
            "symptoms": .array(symptoms.map(JSON.string)),
        ]
    }
}
