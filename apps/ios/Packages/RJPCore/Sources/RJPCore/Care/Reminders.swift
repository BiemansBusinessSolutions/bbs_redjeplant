import Foundation

/// What is due and the suggested interval (shared/user-db/README.md, Reminders).
public enum Reminders {
    /// The suggested interval in days for this species, or nil when the profile gives none.
    public static func suggestInterval(_ kind: ReminderKind, _ profile: CareProfile?) -> Int? {
        guard let profile else { return nil }
        return switch kind {
        case .water: Watering.baseDays(profile.waterNeed)
        case .fertilise: profile.fertilizeWeeks.map { $0 * 7 }
        case .repot: profile.repotIntervalMonths * 30
        }
    }

    private static func suggestion(_ kind: ReminderKind, _ profile: CareProfile?, _ look: PlantLook) -> Int? {
        if kind == .water, let profile { return Watering.suggest(waterNeed: profile.waterNeed, look: look).days }
        return suggestInterval(kind, profile)
    }

    /// The days of each of the `reminders` once `plant`, until now of the species of `was`, is of the species of `now`: a suggestion
    /// follows the species, a choice of the user stays (shared/user-db/README.md, Another species). `look` is how the plant looks now.
    public static func afterSpecies(_ plant: PlantRow, was: CareProfile?, _ reminders: [ReminderRow], now: CareProfile?, look: PlantLook) -> [ReminderKind: Int] {
        var days: [ReminderKind: Int] = [:]
        for r in reminders {
            let chosen = r.intervalDays != suggestion(r.kind, was, plant.look) || (r.kind == .water && plant.waterIntervalDays != nil)
            days[r.kind] = chosen ? r.intervalDays : suggestion(r.kind, now, look) ?? r.intervalDays
        }
        return days
    }

    /// Reminders due on or before `today`.
    public static func due(_ reminders: [ReminderRow], _ today: LocalDate) -> [ReminderRow] { reminders.filter { $0.nextDueAt <= today } }

    /// The coming `count` days from `first` on which something is due, each with everything that is due by then. An iPhone app
    /// can't look at the reminders in the background at a set time, so its notifications are planned ahead.
    public static func plan(_ reminders: [ReminderRow], from first: LocalDate, count: Int) -> [(day: LocalDate, due: [ReminderRow])] {
        (0..<count).map { first.adding(days: $0) }.map { ($0, due(reminders, $0)) }.filter { !$0.1.isEmpty }
    }
}

/// When a plant wants water again. The rhythm is the owner's water reminder, or the rhythm they chose, or else what we suggest
/// for this plant. It is an estimate: the soil decides. A port of apps/web/src/lib/plants/thirst.ts; keep the two in step.
public struct Thirst: Hashable, Sendable {
    /// Days until it wants water: 0 is today, negative is late, nil is unknown.
    public let days: Int?
    /// For the drawing: 0 is upright, 1 hangs over the edge of the pot.
    public let droop: Double
    /// The soil was still wet; in `days` the user feels it again.
    public let wet: Bool

    /// Whether it wants water today, or already did.
    public var now: Bool { days.map { $0 <= 0 } ?? false }

    init(days: Int?, droop: Double, wet: Bool = false) { (self.days, self.droop, self.wet) = (days, droop, wet) }

    public init(_ plant: PlantRow, _ profile: CareProfile?, _ reminder: ReminderRow?, today: LocalDate) {
        let interval = Self.interval(plant, profile, reminder)
        let own = interval.flatMap { Watering.due(lastWateredAt: plant.lastWateredAt, lastWetAt: plant.lastWetAt, intervalDays: $0) }
        guard let due = reminder?.nextDueAt ?? own else {
            self.init(days: nil, droop: 0)
            return
        }
        let days = today.days(until: due)
        if days > 0 {
            self.init(days: days, droop: 0, wet: Watering.wetSince(lastWateredAt: plant.lastWateredAt, lastWetAt: plant.lastWetAt))
        } else {
            // Due today: it starts to hang. One interval late: as far as it goes.
            self.init(days: days, droop: min(0.85, 0.4 + 0.45 * Double(-days) / Double(interval ?? 7)))
        }
    }

    /// The days between waterings that count for this plant, or nil when there is nothing to go by.
    public static func interval(_ plant: PlantRow, _ profile: CareProfile?, _ reminder: ReminderRow?) -> Int? {
        reminder?.intervalDays ?? plant.waterIntervalDays ?? profile.map { Watering.suggest(waterNeed: $0.waterNeed, look: plant.look).days }
    }
}
