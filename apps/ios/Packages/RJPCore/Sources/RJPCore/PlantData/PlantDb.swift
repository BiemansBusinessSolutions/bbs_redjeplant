import Foundation

/// The languages of the plant data and the texts.
public enum Lang: String, CaseIterable, Sendable { case nl, en, fr, de }

/// What the guide can be narrowed down to; each is a condition on care_profile (c). A species without a profile matches no
/// filter.
public enum SpeciesFilter: String, CaseIterable, Sendable {
    case indoor, outdoor, dry, petsafe, easy

    var sql: String {
        switch self {
        case .indoor: "c.category IN ('indoor', 'both')"
        case .outdoor: "c.category IN ('outdoor', 'both')"
        case .dry: "c.water_need = 'low'"
        // Only plants known to be safe: 'unknown' must never pass as not toxic.
        case .petsafe: "c.toxicity_pets = 'none'"
        case .easy: "c.difficulty = 'easy'"
        }
    }
}

public struct SpeciesHit: Identifiable, Hashable, Sendable {
    public let id: String
    public let scientificName: String
    public let primaryName: String
    public var matchedName: String
    /// URL path of the square thumbnail, if the species has a photo.
    public var thumb: String?
}

/// An open-licensed photo, shown with its attribution.
public struct SpeciesImage: Identifiable, Hashable, Sendable {
    public let id: String
    public let url: String
    public let thumb: String
    public let width: Int
    public let height: Int
    public let licence: String
    public let attribution: String
    public let sourceUrl: String

    /// The photographer's name from an iNaturalist attribution, or nil when it names nobody (CC0). As photoAuthor() in apps/web.
    public var author: String? {
        let text = attribution.trimmingCharacters(in: .whitespacesAndNewlines)
        if let named = text.firstMatch(of: /^(?:\(c\)|©)\s*(.+?),\s*(?:some|all|no) rights reserved\b/.ignoresCase()) {
            return named.1.trimmingCharacters(in: .whitespacesAndNewlines)
        }
        return text.isEmpty || text.lowercased().hasPrefix("no rights reserved") ? nil : text
    }

    /// The way Creative Commons writes it: CC BY-SA 4.0.
    public var licenceName: String { licence.replacing(/^CC-/, with: "CC ").replacing(/-(\d)/) { " \($0.1)" } }

    public var licenceUrl: String? {
        switch licence {
        case "CC0-1.0": "https://creativecommons.org/publicdomain/zero/1.0/"
        case "CC-BY-4.0": "https://creativecommons.org/licenses/by/4.0/"
        case "CC-BY-SA-4.0": "https://creativecommons.org/licenses/by-sa/4.0/"
        default: nil
        }
    }
}

/// A part of the description of a plant.
public struct AboutText: Hashable, Sendable {
    /// In the order of the page.
    public enum Section: String, CaseIterable, Sendable { case about, looks, origin, wild, name }
    public let section: Section
    public let text: String
}

/// A care profile; values as in shared/plant-db/schema.sql.
public struct CareProfile: Hashable, Sendable {
    public var waterNeed: String
    public var soilMoisture: String
    public var light: String
    public var tempMinC: Int?
    public var tempMaxC: Int?
    public var humidity: String
    public var repotIntervalMonths: Int
    public var fertilizeWeeks: Int?
    public var toxicityPets: String
    public var toxicityChildren: String
    public var category: String
    public var hardiness: String
    public var difficulty: String
    public var confidence: String
}

public struct Source: Hashable, Sendable {
    public let field: String?
    public let source: String
    public let licence: String
    public let retrievedOn: String
    public let url: String?
}

public struct Species: Identifiable, Hashable, Sendable {
    public let id: String
    public let scientificName: String
    public let family: String?
    public let primaryName: String
    /// Names per language code (nl, en, la), primary first.
    public let names: [String: [String]]
    public let care: CareProfile?
    /// The reference photo first, then the others in the order of the data.
    public let images: [SpeciesImage]
    /// The description, without the sections that this plant does not have.
    public let about: [AboutText]
    public let sources: [Source]
}

/// Read queries on the plant DB (shared/plant-db/schema.sql). A port of apps/web/src/lib/plantdb/query.ts; keep the two in
/// step. Not thread-safe: use one place.
public final class PlantDb {
    static let maxResults = 50

    /// A primary name in the UI language (parameter ?1), falling back to the scientific name.
    private static let primary =
        "coalesce((SELECT name FROM species_name WHERE species_id = s.id AND lang = ?1 AND is_primary = 1), s.scientific_name)"

    let db: Database
    private let hasPhotos: Bool

    public init(_ db: Database) throws {
        self.db = db
        hasPhotos = try db.hasColumn("thumb_path", in: "species_image")
    }

    public convenience init(file: URL) throws { try self.init(Database(path: file.path, readOnly: true)) }

    func meta() throws -> [String: String] {
        Dictionary(try db.rows("SELECT key, value FROM db_meta") { ($0.text(0), $0.text(1)) }) { $1 }
    }

    /// The texts of the plant check (shared/i18n/checks.<lang>.json); empty in a database from before schema v4.
    public func checkTexts(_ lang: Lang) throws -> [String: String] {
        guard try db.hasColumn("key", in: "check_text") else { return [:] }
        return Dictionary(try db.rows("SELECT key, text FROM check_text WHERE lang = ?1", [.text(lang.rawValue)]) { ($0.text(0), $0.text(1)) }) { $1 }
    }

    private static func condition(_ filters: Set<SpeciesFilter>) -> String {
        filters.isEmpty ? "" : "WHERE " + filters.map(\.sql).sorted().joined(separator: " AND ")
    }

    /// All species that pass every filter, by name in the UI language.
    public func browse(_ lang: Lang, _ filters: Set<SpeciesFilter> = []) throws -> [SpeciesHit] {
        try db.rows(
            "SELECT s.id, s.scientific_name, \(Self.primary) FROM species s LEFT JOIN care_profile c ON c.species_id = s.id \(Self.condition(filters))",
            [.text(lang.rawValue)],
        ) { SpeciesHit(id: $0.text(0), scientificName: $0.text(1), primaryName: $0.text(2), matchedName: $0.text(2)) }
            .sorted { Self.order($0.primaryName, $1.primaryName, lang.rawValue) == .orderedAscending }
    }

    /// Species whose name matches the query and that pass every filter, best match first.
    public func search(_ query: String, _ lang: Lang, _ filters: Set<SpeciesFilter> = []) throws -> [SpeciesHit] {
        let q = query.split(whereSeparator: \.isWhitespace).joined(separator: " ")
        if q.isEmpty { return [] }
        let plain = Self.stripAccents(q)
        func hit(_ r: Row) -> SpeciesHit { SpeciesHit(id: r.text(0), scientificName: r.text(1), primaryName: r.text(3), matchedName: r.text(2)) }
        var rows: [SpeciesHit]
        if plain.unicodeScalars.count >= 3 {
            // Trigram FTS: each variant is one quoted phrase, so FTS syntax in the input is just text.
            let match = (q == plain ? [q] : [q, plain]).map { "\"\($0.replacingOccurrences(of: "\"", with: "\"\""))\"" }.joined(separator: " OR ")
            rows = try db.rows(
                """
                SELECT s.id, s.scientific_name, f.name, \(Self.primary)
                  FROM fts_species f JOIN species s ON s.id = f.species_id WHERE fts_species MATCH ?2
                """, [.text(lang.rawValue), .text(match)], hit,
            )
        } else {
            let like = plain.replacing(/[\\%_]/) { "\\\($0.output)" } + "%"
            rows = try db.rows(
                """
                SELECT s.id, s.scientific_name, n.name, \(Self.primary)
                  FROM species_name n JOIN species s ON s.id = n.species_id WHERE n.name LIKE ?2 ESCAPE '\\'
                """, [.text(lang.rawValue), .text(like)], hit,
            )
        }
        if !filters.isEmpty {
            let allowed = Set(try db.rows("SELECT c.species_id FROM care_profile c \(Self.condition(filters))") { $0.text(0) })
            rows.removeAll { !allowed.contains($0.id) }
        }
        var hits = Self.rank(rows, plain)
        let thumbs = try primaryThumbs(hits.map(\.id))
        for i in hits.indices { hits[i].thumb = thumbs[hits[i].id] }
        return hits
    }

    public func species(_ id: String, _ lang: Lang) throws -> Species? {
        guard let head = try db.rows("SELECT s.scientific_name, s.family, \(Self.primary) FROM species s WHERE s.id = ?2", [.text(lang.rawValue), .text(id)], {
            (name: $0.text(0), family: $0.textOrNil(1), primary: $0.text(2))
        }).first else { return nil }
        var names: [String: [String]] = [:]
        try db.each("SELECT lang, name FROM species_name WHERE species_id = ?1 ORDER BY is_primary DESC, rowid", [.text(id)]) { names[$0.text(0), default: []].append($0.text(1)) }
        let care = try db.rows(
            """
            SELECT water_need, soil_moisture, light, temp_min_c, temp_max_c, humidity, repot_interval_months,
                   fertilize_weeks, toxicity_pets, toxicity_children, category, hardiness, difficulty, confidence
              FROM care_profile WHERE species_id = ?1
            """, [.text(id)],
        ) {
            CareProfile(
                waterNeed: $0.text(0), soilMoisture: $0.text(1), light: $0.text(2), tempMinC: $0.intOrNil(3), tempMaxC: $0.intOrNil(4),
                humidity: $0.text(5), repotIntervalMonths: $0.int(6), fertilizeWeeks: $0.intOrNil(7), toxicityPets: $0.text(8),
                toxicityChildren: $0.text(9), category: $0.text(10), hardiness: $0.text(11), difficulty: $0.text(12), confidence: $0.text(13),
            )
        }.first
        let sources = try db.rows("SELECT field, source, licence, retrieved_on, url FROM provenance WHERE entity_id = ?1 ORDER BY source", [.text(id)]) {
            Source(field: $0.textOrNil(0), source: $0.text(1), licence: $0.text(2), retrievedOn: $0.text(3), url: $0.textOrNil(4))
        }
        return Species(
            id: id, scientificName: head.name, family: head.family, primaryName: head.primary, names: names, care: care,
            images: try images(id), about: try about(id, lang), sources: sources,
        )
    }

    /// The plants with these scientific names, in the same order, each with its photo. A plant that was renamed since is found
    /// by its former name. Names that are not in the database are left out.
    public func named(_ scientificNames: [String], _ lang: Lang) throws -> [(hit: SpeciesHit, image: SpeciesImage?)] {
        try scientificNames.compactMap { name in
            let hit = try db.rows(
                """
                SELECT s.id, s.scientific_name, \(Self.primary) FROM species s
                 WHERE s.scientific_name = ?2 OR s.id IN (SELECT species_id FROM species_name WHERE lang = 'la' AND name = ?2)
                 ORDER BY s.scientific_name = ?2 DESC, s.id LIMIT 1
                """, [.text(lang.rawValue), .text(name)],
            ) { SpeciesHit(id: $0.text(0), scientificName: $0.text(1), primaryName: $0.text(2), matchedName: name) }.first
            return try hit.map { ($0, try images($0.id).first) }
        }
    }

    private func images(_ id: String) throws -> [SpeciesImage] {
        guard hasPhotos else { return [] }
        return try db.rows(
            """
            SELECT id, url_path, thumb_path, width, height, licence, attribution, source_url FROM species_image
             WHERE species_id = ?1 ORDER BY is_primary DESC, rowid
            """, [.text(id)],
        ) {
            SpeciesImage(
                id: $0.text(0), url: $0.text(1), thumb: $0.text(2), width: $0.int(3), height: $0.int(4), licence: $0.text(5),
                attribution: $0.text(6), sourceUrl: $0.text(7),
            )
        }
    }

    /// Empty in a database from before there were descriptions.
    private func about(_ id: String, _ lang: Lang) throws -> [AboutText] {
        guard try db.hasColumn("section", in: "species_text") else { return [] }
        let texts = Dictionary(try db.rows("SELECT section, text FROM species_text WHERE species_id = ?1 AND lang = ?2", [.text(id), .text(lang.rawValue)]) {
            ($0.text(0), $0.text(1))
        }) { $1 }
        return AboutText.Section.allCases.compactMap { section in texts[section.rawValue].map { AboutText(section: section, text: $0) } }
    }

    private func primaryThumbs(_ ids: [String]) throws -> [String: String] {
        if ids.isEmpty || !hasPhotos { return [:] }
        let marks = ids.map { _ in "?" }.joined(separator: ", ")
        let found = try db.rows("SELECT species_id, thumb_path FROM species_image WHERE is_primary = 1 AND species_id IN (\(marks))", ids.map(Bind.text)) { ($0.text(0), $0.text(1)) }
        return Dictionary(found) { $1 }
    }

    static func stripAccents(_ s: String) -> String {
        var kept = String.UnicodeScalarView()
        for scalar in s.decomposedStringWithCompatibilityMapping.unicodeScalars {
            switch scalar.properties.generalCategory {
            case .nonspacingMark, .spacingMark, .enclosingMark: continue
            default: kept.append(scalar)
            }
        }
        return String(kept)
    }

    /// Names as in a dictionary: capitals and accents only matter between names that are the same without them.
    private static func order(_ a: String, _ b: String, _ locale: String) -> ComparisonResult {
        let locale = Locale(identifier: locale)
        let plain = a.compare(b, options: [.caseInsensitive, .diacriticInsensitive], range: nil, locale: locale)
        return plain == .orderedSame ? a.compare(b, options: [], range: nil, locale: locale) : plain
    }

    /// Lower is better: matched the shown name, then a name starting with the query, then shorter names.
    static func rank(_ rows: [SpeciesHit], _ plainQuery: String) -> [SpeciesHit] {
        let needle = plainQuery.lowercased()
        var best: [String: (hit: SpeciesHit, score: Int)] = [:]
        for row in rows {
            let matched = stripAccents(row.matchedName).lowercased()
            let shown = stripAccents(row.primaryName).lowercased().contains(needle)
            let score = (shown ? 0 : 1000) + (matched.hasPrefix(needle) ? 0 : 500) + matched.utf16.count
            if let seen = best[row.id], score >= seen.score { continue }
            var hit = row
            if shown { hit.matchedName = row.primaryName }
            best[row.id] = (hit, score)
        }
        return best.values.sorted { a, b in
            if a.score != b.score { return a.score < b.score }
            let names = order(a.hit.primaryName, b.hit.primaryName, "en")
            return names == .orderedSame ? a.hit.id < b.hit.id : names == .orderedAscending
        }.prefix(maxResults).map(\.hit)
    }
}
