import Foundation

/// The interval we suggest for one plant.
public struct Rhythm: Hashable, Sendable {
    public let days: Int
    /// The interval of its species.
    public let base: Int
    /// Whether the plant is large (or small) for its pot; nil is neither, or not filled in.
    public let large: Bool?
}

/// Another rhythm to offer: a longer or a shorter one.
public struct RhythmOffer: Hashable, Sendable {
    public let longer: Bool
    public let days: Int
}

/// How often and how much to water a plant of your own (shared/user-db/README.md, Watering). All of it is an estimate that
/// only suggests: the soil and the user decide. A port of apps/web/src/lib/plants/watering.ts; keep the two in step.
public enum Watering {
    /// Soil that is still wet is asked about again after this many days.
    public static let wetDays = 2

    /// Percentages: how much longer (or shorter) the soil stays wet than in a light spot.
    private static let lightShare = ["full_sun": 75, "bright_indirect": 100, "partial_shade": 125, "shade": 150]

    /// From dark to light.
    private static let lightOrder = ["shade", "partial_shade", "bright_indirect", "full_sun"]

    public static func baseDays(_ waterNeed: String) -> Int {
        switch waterNeed {
        case "low": 14
        case "high": 4
        default: 7
        }
    }

    public static func suggest(waterNeed: String, look: PlantLook) -> Rhythm {
        let base = baseDays(waterNeed)
        var large: Bool?
        if let height = look.heightCm, let pot = look.potDiameterCm {
            if height > 3 * pot { large = true } else if 2 * height < 3 * pot { large = false }
        }
        let size = large.map { $0 ? 80 : 120 } ?? 100
        let light = look.light.flatMap { lightShare[$0] } ?? 100
        return Rhythm(days: (base * light * size + 5000) / 10_000, base: base, large: large)
    }

    /// Whether the plant stands at least two steps darker than its species likes.
    public static func tooDark(needs: String, stands: String?) -> Bool {
        guard let stands else { return false }
        return (lightOrder.firstIndex(of: needs) ?? -1) - (lightOrder.firstIndex(of: stands) ?? -1) >= 2
    }

    /// A guess at the millilitres for one watering, or nil when a guess makes no sense.
    public static func amount(_ species: Species?, potDiameterCm: Int?) -> Int? {
        guard let species, let care = species.care else { return nil }
        return amount(name: species.scientificName, family: species.family, soilMoisture: care.soilMoisture, category: care.category, potDiameterCm: potDiameterCm)
    }

    static func amount(name: String, family: String?, soilMoisture: String, category: String, potDiameterCm: Int?) -> Int? {
        guard let potDiameterCm, potDiameterCm <= 21, category != "outdoor" else { return nil }
        // Orchids stand in bark and air plants in nothing at all.
        if family == "Orchidaceae" || name.hasPrefix("Tillandsia") { return nil }
        // The soil in a pot of the usual shape, 90% full; a share of it in water.
        let d = Double(potDiameterCm)
        let ml = 0.527 * 0.9 * d * d * d * (soilMoisture == "dry_between" ? 0.2 : 0.15)
        let step = ml < 100 ? 25 : 50
        return max(25, Int((ml / Double(step)).rounded()) * step)
    }

    /// The latest "still wet" counts as long as the plant got no water after it.
    public static func wetSince(lastWateredAt: String?, lastWetAt: String?) -> Bool {
        guard let wet = lastWetAt.flatMap(LocalTime.moment) else { return false }
        return lastWateredAt.flatMap(LocalTime.moment).map { wet > $0 } ?? true
    }

    /// The local date the plant wants water, or nil when nothing was logged.
    public static func due(lastWateredAt: String?, lastWetAt: String?, intervalDays: Int) -> LocalDate? {
        func date(_ at: String?) -> LocalDate? { at.flatMap { LocalDate($0.prefix(10)) } }
        let next = date(lastWateredAt)?.adding(days: intervalDays)
        let again = wetSince(lastWateredAt: lastWateredAt, lastWetAt: lastWetAt) ? date(lastWetAt)?.adding(days: wetDays) : nil
        return [next, again].compactMap { $0 }.max()
    }

    /// A longer rhythm after "still wet" twice in a row when water was due, a shorter one after watering clearly early twice in
    /// a row. `since` is when the user last chose or kept a rhythm.
    public static func offer(_ events: [CareEventRow], intervalDays: Int, since: String?) -> RhythmOffer? {
        let from = since.flatMap(LocalTime.moment)
        var log: [(at: Moment, type: String, day: LocalDate)] = []
        for e in events where e.type == "watered" || e.type == "soil_wet" {
            guard let at = LocalTime.moment(e.occurredAt), let day = LocalDate(e.occurredAt.prefix(10)) else { continue }
            if let from, at <= from { continue }
            log.append((at, e.type, day))
        }
        // `sort` keeps equal moments in their order.
        log.sort { $0.at < $1.at }

        // Per watering: the days until the next one, and after how many days the soil was still wet.
        var cycles: [(length: Int, wet: [Int])] = []
        var start: LocalDate?
        var wet: [Int] = []
        for e in log {
            let days = start?.days(until: e.day)
            if e.type == "watered" {
                if days == 0 { continue }
                if let days { cycles.append((days, wet)) }
                start = e.day
                wet = []
            } else if let days, days >= intervalDays, !wet.contains(days) {
                wet.append(days)
            }
        }

        let stillWet = wet + cycles.reversed().prefix { !$0.wet.isEmpty }.flatMap(\.wet)
        if stillWet.count >= 2 {
            let longer = max((intervalDays * 12 + 5) / 10, intervalDays + 1, stillWet.max()!)
            return RhythmOffer(longer: true, days: min(longer, intervalDays * 2))
        }

        // From every other day it does not get shorter.
        let early = cycles.suffix(2)
        if intervalDays > 2, early.count == 2, wet.isEmpty, early.allSatisfy({ $0.wet.isEmpty && $0.length * 5 <= intervalDays * 4 }) {
            return RhythmOffer(longer: false, days: max(2, (early.map(\.length).reduce(0, +) + 1) / 2))
        }
        return nil
    }
}
