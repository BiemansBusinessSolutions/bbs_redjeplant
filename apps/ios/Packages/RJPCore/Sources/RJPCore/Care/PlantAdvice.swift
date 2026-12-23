import Foundation

/// A general care tip: an i18n key, and the number its text needs, if any.
public struct Tip: Hashable, Sendable {
    public let key: String
    public let number: Int?
    init(_ key: String, _ number: Int? = nil) { (self.key, self.number) = (key, number) }
}

/// Care advice for one plant: the care engine's ranked rules, plus tips from the species' profile.
/// An empty `urgent` means nothing needs doing now.
public struct PlantAdvice: Sendable {
    public let urgent: [Advice]
    public let tips: [Tip]

    /// `notThirsty`: the plant's own rhythm says it does not want water yet, which beats a rule for all plants.
    /// A port of apps/web/src/lib/advice/advice.ts; keep the two in step.
    public init(_ profile: CareProfile, events: [CareEventInput], today: LocalDate, rules: [Rule], notThirsty: Bool = false) throws {
        let facts = try Facts(
            waterNeed: profile.waterNeed, soilMoisture: profile.soilMoisture, light: profile.light,
            repotIntervalMonths: profile.repotIntervalMonths, events: events, symptoms: [], today: today,
        )
        var tips = [Tip("advice.water.\(profile.soilMoisture)")]
        if facts.season == .winter { tips.append(Tip("advice.water.winter")) }
        tips.append(Tip("advice.light.\(profile.light)"))
        if let weeks = profile.fertilizeWeeks {
            let growing = facts.season == .spring || facts.season == .summer
            tips.append(growing ? Tip("advice.feed.every_weeks", weeks) : Tip("advice.feed.rest"))
        }
        let months = profile.repotIntervalMonths
        if months == 12 {
            tips.append(Tip("advice.repot.every_year"))
        } else {
            tips.append(months % 12 == 0 ? Tip("advice.repot.every_years", months / 12) : Tip("advice.repot.every_months", months))
        }
        self.tips = tips
        urgent = try CareEngine.evaluate(facts, rules).filter { !(notThirsty && $0.cause == "cause.thirsty") }
    }
}
