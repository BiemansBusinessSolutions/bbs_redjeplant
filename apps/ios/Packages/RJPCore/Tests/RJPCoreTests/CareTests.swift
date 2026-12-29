import Foundation
import Testing
@testable import RJPCore

/// Every vector in shared/conformance/care-engine/ against the rules in shared/care-rules/rules/.
struct CareEngineConformanceTests {
    @Test func allVectorsPass() throws {
        let rules = try Shared.rules()
        let vectors = try Shared.files("conformance/care-engine", ending: ".json")
        #expect(vectors.count >= 8)
        for path in vectors {
            let v = try Shared.json(path)
            let input = try v.need("input") { $0 }
            let p = try input.need("profile") { $0 }
            let facts = try Facts(
                waterNeed: p.need("water_need", \.string), soilMoisture: p.need("soil_moisture", \.string), light: p.need("light", \.string),
                repotIntervalMonths: p.need("repot_interval_months", \.int),
                events: input.list("events").map { CareEventInput(type: try $0.need("type", \.string), occurredAt: try $0.need("occurred_at", \.string)) },
                symptoms: input.list("symptoms").compactMap(\.string), today: #require(LocalDate(input.need("today", \.string))),
            )
            #expect(facts.logicData == v["expected_facts"]?.object, "\(path)")
            #expect(try CareEngine.evaluate(facts, rules).map(\.ruleId) == v.list("expected_advice").compactMap(\.string), "\(path)")
        }
    }
}

/// The operator semantics of shared/care-rules/README.md, which follow json-logic-js.
struct JsonLogicTests {
    private func eval(_ logic: String, _ data: [String: JSON] = [:]) throws -> JSON { try JsonLogic.apply(JSON.parse(logic), data) }

    @Test func truthiness() {
        for falsy: JSON in [.null, .bool(false), .number(0), .string(""), .array([]), .number(.nan)] { #expect(!JsonLogic.truthy(falsy)) }
        for truthy: JSON in [.bool(true), .number(1), .number(-1), .string("0"), .array([.number(0)])] { #expect(JsonLogic.truthy(truthy)) }
    }

    @Test func strictEquality() throws {
        #expect(try eval(#"{"===": [1, 1.0]}"#) == .bool(true))
        #expect(try eval(#"{"===": [1, "1"]}"#) == .bool(false))
        #expect(try eval(#"{"===": [null, null]}"#) == .bool(true))
        #expect(try eval(#"{"!==": [{"var": "x"}, null]}"#, ["x": .number(0)]) == .bool(true))
        #expect(try eval(#"{"!==": [{"var": "x"}, null]}"#, ["x": .null]) == .bool(false))
    }

    @Test func andOrReturnOperands() throws {
        #expect(try eval(#"{"and": [true, 0, true]}"#) == .number(0))
        #expect(try eval(#"{"and": ["a", "b"]}"#) == .string("b"))
        #expect(try eval(#"{"or": [0, "a", "b"]}"#) == .string("a"))
        #expect(try eval(#"{"or": [false, 0]}"#) == .number(0))
        #expect(try eval(#"{"!": [[]]}"#) == .bool(true))
        #expect(try eval(#"{"!": ["0"]}"#) == .bool(false))
    }

    @Test func comparisonsAndProduct() throws {
        #expect(try eval(#"{">=": [{"var": "d"}, {"*": [{"var": "m"}, 30]}]}"#, ["d": .number(360), "m": .number(12)]) == .bool(true))
        #expect(try eval(#"{"<": [2, 1]}"#) == .bool(false))
        // JavaScript coerces null to 0; rules must guard nullable facts (validateRuleSafety).
        #expect(try eval(#"{">=": [null, 0]}"#) == .bool(true))
        #expect(try eval(#"{"*": [null, 30]}"#) == .number(0))
    }

    @Test func membership() throws {
        #expect(try eval(#"{"in": ["summer", ["spring", "summer"]]}"#) == .bool(true))
        #expect(try eval(#"{"in": ["winter", ["spring", "summer"]]}"#) == .bool(false))
        #expect(try eval(#"{"in": ["symptom.drooping", {"var": "s"}]}"#, ["s": .array([.string("symptom.drooping")])]) == .bool(true))
        #expect(try eval(#"{"in": [1, ["1"]]}"#) == .bool(false))
    }

    @Test func unknownOperatorsAreRejected() {
        #expect(throws: CoreError.self) { try eval(#"{"==": [1, "1"]}"#) }
        #expect(throws: CoreError.self) { try eval(#"{"if": [true, 1, 2]}"#) }
    }
}

/// shared/conformance/watering: the same rhythm, amount, due date and offer as on the web.
struct WateringConformanceTests {
    private func cases(_ name: String) throws -> [JSON] {
        let cases = try Shared.json("conformance/watering/watering.json").list(name)
        #expect(!cases.isEmpty)
        return cases
    }

    @Test func rhythm() throws {
        for v in try cases("rhythm") {
            let look = PlantLook(potDiameterCm: v.number("pot_diameter_cm"), heightCm: v.number("height_cm"), light: v.text("light"))
            let rhythm = Watering.suggest(waterNeed: try v.need("water_need", \.string), look: look)
            #expect(rhythm.days == v.number("days") && rhythm.large == v.text("size").map { $0 == "large" }, "\(v.text)")
        }
    }

    @Test func tooDark() throws {
        for v in try cases("too_dark") { #expect(try Watering.tooDark(needs: v.need("needs", \.string), stands: v.text("stands")) == v["too_dark"]?.bool, "\(v.text)") }
    }

    @Test func amount() throws {
        for v in try cases("amount") {
            let ml = Watering.amount(
                name: try v.need("name", \.string), family: v.text("family"), soilMoisture: try v.need("soil_moisture", \.string),
                category: try v.need("category", \.string), potDiameterCm: v.number("pot_diameter_cm"),
            )
            #expect(ml == v.number("ml"), "\(v.text)")
        }
    }

    @Test func due() throws {
        for v in try cases("due") {
            let due = Watering.due(lastWateredAt: v.text("last_watered_at"), lastWetAt: v.text("last_wet_at"), intervalDays: try v.need("interval_days", \.int))
            #expect(due?.description == v.text("due"), "\(v.text)")
        }
    }

    @Test func anotherSpecies() throws {
        func care(_ v: JSON?) throws -> CareProfile? {
            guard let v, v.object != nil else { return nil }
            return CareProfile(
                waterNeed: try v.need("water_need", \.string), soilMoisture: "moist", light: "shade", humidity: "medium", repotIntervalMonths: try v.need("repot_interval_months", \.int),
                fertilizeWeeks: v.number("fertilize_weeks"), toxicityPets: "none", toxicityChildren: "none", category: "indoor", hardiness: "tender", difficulty: "easy", confidence: "high",
            )
        }
        func days(_ v: JSON?) -> [ReminderKind: Int] {
            var days: [ReminderKind: Int] = [:]
            for kind in ReminderKind.allCases { days[kind] = v?.number(kind.rawValue) }
            return days
        }
        for v in try cases("species_change") {
            let plant = PlantRow(id: "p", createdAt: "", look: PlantLook(light: v.text("light_was")), waterIntervalDays: v.number("water_interval_days"))
            let reminders = days(v["reminders"]).map { ReminderRow(id: "r", plantId: "p", kind: $0, intervalDays: $1, nextDueAt: LocalDate("2026-12-22")!) }
            let after = Reminders.afterSpecies(plant, was: try care(v["was"]), reminders, now: try care(v["now"]), look: PlantLook(light: v.text("light")))
            #expect(after == days(v["after"]), "\(v.text)")
        }
    }

    @Test func offer() throws {
        for v in try cases("offer") {
            let events = try v.list("events").map { CareEventRow(id: "e", plantId: "p", type: try $0.need("type", \.string), occurredAt: try $0.need("occurred_at", \.string), note: nil) }
            let expected = v["offer"]?.object != nil ? RhythmOffer(longer: v["offer"]?.text("kind") == "longer", days: try #require(v["offer"]?.number("days"))) : nil
            #expect(try Watering.offer(events, intervalDays: v.need("interval_days", \.int), since: v.text("since")) == expected, "\(v.text)")
        }
    }
}

/// Mirrors apps/web/test/advice.test.ts, thirst.test.ts and pwa-reminders.test.ts.
struct PlantAdviceTests {
    private let moist = CareProfile(
        waterNeed: "high", soilMoisture: "moist", light: "bright_indirect", tempMinC: 15, tempMaxC: 28, humidity: "high", repotIntervalMonths: 12,
        fertilizeWeeks: 2, toxicityPets: "none", toxicityChildren: "none", category: "indoor", hardiness: "tender", difficulty: "easy", confidence: "high",
    )
    private let today = LocalDate("2026-12-22")!
    private var weekly: CareProfile { with { $0.waterNeed = "medium" } }

    private func with(_ change: (inout CareProfile) -> Void) -> CareProfile {
        var profile = moist
        change(&profile)
        return profile
    }

    private func advice(_ day: String, _ events: [(String, String)] = [], _ profile: CareProfile? = nil, notThirsty: Bool = false) throws -> PlantAdvice {
        try PlantAdvice(
            profile ?? moist, events: events.map { CareEventInput(type: $0.0, occurredAt: $0.1) }, today: #require(LocalDate(day)), rules: Shared.rules(), notThirsty: notThirsty,
        )
    }

    @Test func ranksTheRulesInSummer() throws {
        #expect(try advice("2026-07-09", [("watered", "2026-07-01T09:00:00+02:00")]).urgent.first?.ruleId == "water.thirsty.moist_pref")
    }

    @Test func saysToWaterLessInWinter() throws {
        let a = try advice("2026-12-16", [("watered", "2026-12-01T09:00:00+01:00")])
        #expect(a.urgent.isEmpty && a.tips.contains(Tip("advice.water.winter")))
    }

    @Test func saysWhenRepottingIsDue() throws {
        #expect(try advice("2026-12-16", [("repotted", "2025-11-01T10:00:00+01:00")]).urgent.map(\.ruleId) == ["repot.due"])
    }

    @Test func givesTheFeedingTipOnlyInTheGrowingSeason() throws {
        #expect(try advice("2026-05-01").tips.contains(Tip("advice.feed.every_weeks", 2)))
        #expect(try advice("2026-12-16").tips.contains(Tip("advice.feed.rest")))
        #expect(try !advice("2026-05-01", [], with { $0.fertilizeWeeks = nil }).tips.contains { $0.key.hasPrefix("advice.feed") })
    }

    @Test func saysWholeYearsInYears() throws {
        func repot(_ months: Int) throws -> Tip? { try advice("2026-12-16", [], with { $0.repotIntervalMonths = months }).tips.last }
        #expect(try repot(12) == Tip("advice.repot.every_year"))
        #expect(try repot(36) == Tip("advice.repot.every_years", 3))
        #expect(try repot(18) == Tip("advice.repot.every_months", 18))
    }

    @Test func suggestsIntervals() {
        #expect(Reminders.suggestInterval(.water, weekly) == 7)
        #expect(Reminders.suggestInterval(.water, with { $0.waterNeed = "low" }) == 14)
        #expect(Reminders.suggestInterval(.water, moist) == 4)
        #expect(Reminders.suggestInterval(.fertilise, moist) == 14)
        #expect(Reminders.suggestInterval(.fertilise, with { $0.fertilizeWeeks = nil }) == nil)
        #expect(Reminders.suggestInterval(.repot, moist) == 360)
        #expect(Reminders.suggestInterval(.water, nil) == nil)
    }

    private func reminder(_ due: String) -> ReminderRow { ReminderRow(id: due, plantId: "p", kind: .water, intervalDays: 30, nextDueAt: LocalDate(due)!) }

    private func plant(_ watered: String?, wet: String? = nil, own: Int? = nil, light: String? = nil) -> PlantRow {
        PlantRow(id: "p", createdAt: "2026-12-01T00:00:00.000Z", lastWateredAt: watered, look: PlantLook(light: light), lastWetAt: wet, waterIntervalDays: own)
    }

    private func thirst(_ plant: PlantRow, _ reminder: ReminderRow? = nil) -> Thirst { Thirst(plant, weekly, reminder, today: today) }

    @Test func thirstGoesByThePlaceUnlessTheOwnerChoseARhythm() {
        let last = "2026-12-20T10:00:00+01:00"
        #expect(thirst(plant(last, light: "shade")).days == 9)
        #expect(thirst(plant(last, own: 4, light: "shade")).days == 2)
    }

    @Test func thirstWaitsWhenTheSoilWasStillWet() {
        #expect(thirst(plant("2026-12-10T10:00:00+01:00", wet: "2026-12-22T09:00:00+01:00")) == Thirst(days: 2, droop: 0, wet: true))
    }

    @Test func doesNotCallAPlantThirstyBeforeItsOwnRhythm() throws {
        #expect(try advice("2026-07-09", [("watered", "2026-07-01T09:00:00+02:00")], notThirsty: true).urgent.isEmpty)
    }

    @Test func dueIncludesTodayAndOverdue() {
        let rows = ["2026-12-21", "2026-12-22", "2026-12-23"].map(reminder)
        #expect(Reminders.due(rows, today) == Array(rows.prefix(2)))
    }

    @Test func plansTheDaysOnWhichSomethingIsDue() {
        let plan = Reminders.plan(["2026-12-24", "2026-12-26"].map(reminder), from: today, count: 5)
        #expect(plan.map(\.day.description) == ["2026-12-24", "2026-12-25", "2026-12-26"])
        #expect(plan.map(\.due.count) == [1, 1, 2])
    }

    @Test func thirstCountsDownThenDroops() {
        func at(_ last: String) -> Thirst { thirst(plant("\(last)T10:00:00+01:00")) }
        #expect(at("2026-12-20") == Thirst(days: 5, droop: 0))
        #expect(at("2026-12-15") == Thirst(days: 0, droop: 0.4))
        #expect(at("2026-12-11").droop > 0.4)
        #expect(at("2026-06-01").droop == 0.85)
    }

    @Test func thirstFollowsTheReminder() {
        #expect(thirst(plant("2026-12-01T10:00:00+01:00"), reminder("2026-12-25")) == Thirst(days: 3, droop: 0))
    }

    @Test func thirstIsUnknownWithoutARhythm() {
        #expect(thirst(plant(nil)) == Thirst(days: nil, droop: 0))
        #expect(Thirst(plant("2026-12-01T10:00:00+01:00"), nil, nil, today: today) == Thirst(days: nil, droop: 0))
    }
}
