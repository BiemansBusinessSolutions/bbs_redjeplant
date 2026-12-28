import RJPCore
import SwiftUI

/// One plant of the guide.
struct SpeciesScreen: View {
    let id: String
    @Environment(AppModel.self) private var app
    @State private var state: Loaded?
    @State private var toast: Toast?

    private enum Loaded { case found(Species, canCheck: Bool), notFound, failed }

    var body: some View {
        Group {
            switch state {
            case nil: Color.clear.pageGround("")
            case .notFound: Notice(t("species_not_found"))
            case .failed: Notice(t("plantdb_error"))
            case .found(let species, let canCheck): content(species, canCheck)
            }
        }
        .toast($toast)
        .task {
            guard state == nil else { return }
            let (id, lang) = (id, app.lang)
            do {
                let (species, canCheck) = try await app.plants.use { db in (try db.species(id, lang), try db.checkPlant(id, lang) != nil) }
                state = species.map { .found($0, canCheck: canCheck) } ?? .notFound
            } catch {
                state = .failed
            }
        }
    }

    private func buttons(_ species: Species, _ canCheck: Bool, word: Bool) -> some View {
        HStack(spacing: 10) {
            Button {
                Task {
                    do { try await app.addPlant(species.id) } catch { toast = Toast(text: t("plants_action_failed")) }
                }
            } label: { ActionLabel(t("plants_add"), "add") }
                .buttonStyle(.mainWide).accessibilityIdentifier("add")
            if !species.images.isEmpty { IconButton("gallery", t("gallery_open"), height: 60) { app.open(.photos(species.id)) }.accessibilityIdentifier("photos") }
            if canCheck { IconButton("rescue", t("check_open"), word: word, height: 60) { app.open(.check(species: species.id)) }.accessibilityIdentifier("check") }
        }
    }

    private func content(_ species: Species, _ canCheck: Bool) -> some View {
        Page(title: species.primaryName) {
            Stage(floorHeight: 128) {
                Text(species.primaryName.hyphenated).heading(.name(species.primaryName)).accessibilityLabel(species.primaryName)
                Text(species.scientificName + (species.care.map { ", " + label("category", $0.category).inSentence } ?? "")).padding(.top, 14)
                PlantAndFacts(species: species)
                ViewThatFits(in: .horizontal) {
                    buttons(species, canCheck, word: true)
                    buttons(species, canCheck, word: false)
                }
                .padding(.top, 20)
                Color.clear.frame(height: 24)
            }
            VStack(alignment: .leading, spacing: 0) {
                if let care = species.care { Care(care: care) }
                About(species: species)
            }
            .column().padding(.bottom, 40)
        }
    }
}

/// The drawing on the left, with light, toxicity and water next to it.
private struct PlantAndFacts: View {
    let species: Species
    @State private var width: CGFloat = 350
    @ScaledMetric(relativeTo: .body) private var scale: CGFloat = 1

    var body: some View {
        // On a small phone or with large text the facts no longer fit next to the drawing; then they stand below it.
        let room = width / scale
        Group {
            if let care = species.care, room >= 300 {
                Columns(first: 0.515, spacing: 14, centred: true) {
                    Plant(species: species.scientificName, grow: true)
                    Facts(care: care, size: room < 345 ? .small : room < 560 ? .normal : .large)
                }
            } else {
                VStack(alignment: .leading, spacing: 16) {
                    Plant(species: species.scientificName, grow: true).frame(width: 230)
                    if let care = species.care { Facts(care: care, size: .normal) }
                }
                .frame(maxWidth: .infinity, alignment: .leading)
            }
        }
        .padding(.top, 18)
        .onGeometryChange(for: CGFloat.self) { $0.size.width } action: { width = $0 }
    }
}

/// The measures of the facts, the same as on the site.
private struct FactSize {
    let words: CGFloat, icon: CGFloat, gap: CGFloat, between: CGFloat
    static let small = FactSize(words: 17, icon: 28, gap: 8, between: 20)
    static let normal = FactSize(words: 19, icon: 28, gap: 8, between: 20)
    static let large = FactSize(words: 24, icon: 38, gap: 11, between: 30)
}

private struct Facts: View {
    let care: CareProfile
    let size: FactSize
    @ScaledMetric(relativeTo: .body) private var scale: CGFloat = 1

    var body: some View {
        VStack(alignment: .leading, spacing: size.between) {
            line(label("light", care.light), ("light", care.light)).accessibilityElement(children: .combine)
            toxicity
            VStack(alignment: .leading, spacing: 4) {
                line(t("species_water_every", "\(Reminders.suggestInterval(.water, care) ?? 7)"), ("water", care.waterNeed))
                // Below the words, not below the icon.
                Text(label("soil_moisture", care.soilMoisture)).type(.bodySmall).padding(.leading, (size.icon + size.gap) * scale)
            }
            .accessibilityElement(children: .combine)
        }
    }

    /// One word when pets and people have the same rating, otherwise a word for each. VoiceOver gets full sentences.
    private var toxicity: some View {
        let (pets, people) = (care.toxicityPets, care.toxicityChildren)
        return VStack(alignment: .leading, spacing: 6) {
            if pets == people {
                line(pets == "unknown" ? t("toxicity_both_unknown") : label("toxicity", pets), ("pets", pets), ("people", people))
            } else {
                line(label("toxicity", pets), ("pets", pets))
                line(label("toxicity", people), ("people", people))
            }
        }
        .accessibilityElement(children: .ignore)
        .accessibilityLabel("\(label("species.toxic_to_pets", pets)). \(label("species.toxic_to_children", people))")
    }

    /// One or two icons and what they mean. The icons grow with the text.
    private func line(_ text: String, _ icons: (fact: String, value: String)...) -> some View {
        HStack(spacing: size.gap * scale) {
            HStack(spacing: 3) { ForEach(icons, id: \.fact) { FactIcon(fact: $0.fact, value: $0.value).frame(width: size.icon * scale) } }
            Text(text).type(TypeStyle(size: size.words, line: size.words * 1.08, weight: .extrabold, spacing: -0.02)).fixedSize(horizontal: false, vertical: true)
        }
    }
}

private struct Care: View {
    let care: CareProfile

    var body: some View {
        PageSection(t("species_care")) {
            VStack(spacing: 0) {
                if care.tempMinC != nil || care.tempMaxC != nil {
                    FactRow(t("species_temperature"), t("species_temp_range", care.tempMinC.map(String.init) ?? "?", care.tempMaxC.map(String.init) ?? "?"))
                }
                FactRow(t("species_hardiness"), label("hardiness", care.hardiness))
                FactRow(t("species_humidity"), label("humidity", care.humidity))
                FactRow(t("species_feed"), care.fertilizeWeeks.map { t("species_feed_every", "\($0)") } ?? t("species_feed_none"))
                FactRow(t("species_repot"), repot)
            }
        }
    }

    private var repot: String {
        let months = care.repotIntervalMonths
        return months >= 120 ? t("species_repot_rarely") : months == 12 ? t("species_repot_every_year")
            : months % 12 == 0 ? t("species_repot_every_years", "\(months / 12)") : t("species_repot_every", "\(months)")
    }
}

private struct About: View {
    let species: Species
    @State private var open = false

    /// Its other names: first in the user's language, then the rest.
    private var names: [String] {
        let own = Lang.current.rawValue
        var seen: Set = [species.primaryName, species.scientificName]
        return [own, own == "en" ? "nl" : "en", "la"].flatMap { species.names[$0] ?? [] }.filter { seen.insert($0).inserted }
    }

    private var sources: [Source] {
        var seen: Set<String> = []
        return species.sources.filter { seen.insert("\($0.source) \($0.url ?? "")").inserted }
    }

    var body: some View {
        PageSection(t("species_about")) {
            if !names.isEmpty { named(t("species_names"), names.joined(separator: ", ")) }
            if let family = species.family { named(t("species_family_label"), family) }
            ForEach(species.about, id: \.section) { part in
                if let title = title(part.section) { Text(title).heading(.titleLarge).padding(.top, 12) }
                Text(part.text)
            }
            if !sources.isEmpty {
                Disclosure(t("species_sources"), open: $open)
                if open {
                    ForEach(sources, id: \.self) { source in
                        // The licences ask to say that the reference photo was made smaller.
                        let resized = source.field == "image" ? ", " + t("species_source_resized") : ""
                        let text = "\(source.source), \(source.licence), \(source.retrievedOn)\(resized)"
                        if let url = source.url.flatMap(URL.init(string:)), url.scheme == "https" {
                            Link(destination: url) { Text(text).underline().type(.bodyMedium).multilineTextAlignment(.leading).padding(.vertical, 8) }
                        } else {
                            Text(text).type(.bodyMedium).padding(.vertical, 8)
                        }
                    }
                }
            }
            if let report { Link(destination: report) { Text(t("species_report")).underline().multilineTextAlignment(.leading).frame(minHeight: 48) } }
        }
    }

    /// A value with its name above it.
    private func named(_ name: String, _ value: String) -> some View {
        VStack(alignment: .leading, spacing: 0) {
            Text(name).type(.bodyMedium).foregroundStyle(Rjp.muted)
            Text(value)
        }
        .padding(.bottom, 4)
        .accessibilityElement(children: .combine)
    }

    private func title(_ section: AboutText.Section) -> String? {
        switch section {
        case .about: nil
        case .looks: t("species_about_looks")
        case .origin: t("species_about_origin")
        case .wild: t("species_about_wild")
        case .name: t("species_about_name")
        }
    }

    private var report: URL? {
        var url = URLComponents(string: "https://github.com/BiemansBusinessSolutions/bbs_redjeplant/issues/new")
        url?.queryItems = [URLQueryItem(name: "template", value: "plant_data_correction.yml"), URLQueryItem(name: "scientific_name", value: species.scientificName)]
        return url?.url
    }
}
