import RJPCore
import SwiftUI

@Observable
final class SearchModel {
    var query = ""
    var filters: Set<SpeciesFilter> = []
    /// What matches the query and the filters; every plant without a query.
    private(set) var hits: [SpeciesHit] = []
    /// The query that `hits` belong to; nil until the first results are there.
    private(set) var answered: String?
    /// Three plants to press before anything is typed; another trio every day.
    private(set) var trio: [SpeciesHit] = []
    private(set) var failed = false

    /// The first names that match what is typed. Until the first answer is there, `hits` still holds every plant.
    var names: [SpeciesHit] { query.isBlank || answered?.isBlank != false ? [] : Array(hits.prefix(4)) }
    var best: SpeciesHit? { names.first }

    struct Question: Hashable { let query: String, filters: Set<SpeciesFilter> }
    var question: Question { Question(query: query, filters: filters) }

    func answer(_ app: AppModel) async {
        let (asked, lang) = (question, app.lang)
        if !asked.query.isBlank {
            try? await Task.sleep(for: .milliseconds(120))
            guard !Task.isCancelled else { return }
        }
        do {
            if asked.query.isBlank {
                let recipes = await app.drawings.readRecipes()
                let all = try await app.plants.use { try $0.browse(lang, asked.filters) }
                guard !Task.isCancelled else { return }
                let front = Dictionary(uniqueKeysWithValues: recipes.frontRow.enumerated().map { ($1, $0) })
                hits = all.enumerated().sorted { (front[$0.element.scientificName] ?? .max, $0.offset) < (front[$1.element.scientificName] ?? .max, $1.offset) }.map(\.element)
                if asked.filters.isEmpty { trio = recipes.trios[app.today.day % recipes.trios.count].compactMap { name in all.first { $0.scientificName == name } } }
            } else {
                let found = try await app.plants.use { try $0.search(asked.query, lang, asked.filters) }
                guard !Task.isCancelled else { return }
                hits = found
            }
            (answered, failed) = (asked.query, false)
        } catch {
            if !Task.isCancelled { failed = true }
        }
    }
}

extension String {
    var isBlank: Bool { allSatisfy(\.isWhitespace) }
    var trimmed: String { trimmingCharacters(in: .whitespacesAndNewlines) }
}

/// The plant guide. Type a name and the plant is drawn below it; under that stand all plants, on shelves. It is also what
/// My plants shows to someone without plants.
struct SearchScreen: View {
    @Environment(AppModel.self) private var app
    @State private var model = SearchModel()
    @State private var width: CGFloat = 390
    /// How high the names under the three plants are: the floor starts above them.
    @State private var names: [String: CGFloat] = [:]
    @FocusState private var typing: Bool

    var body: some View {
        ScrollView {
            VStack(spacing: 0) {
                ask
                filters
                Shelves(items: model.hits, columns: columnsFor(width)) { hit in
                    Button { app.open(.species(hit.id)) } label: { OnGuideShelf(hit: hit) }.buttonStyle(.press)
                } empty: {
                    Color.clear.frame(height: 1)
                }
            }
            .padding(.bottom, 32)
            .onGeometryChange(for: CGFloat.self) { $0.size.width } action: { width = $0 }
        }
        .scrollDismissesKeyboard(.immediately)
        .swinging()
        .toolbar(.hidden, for: .navigationBar)
        .pageGround(t("nav_search"))
        .task(id: model.question) { await model.answer(app) }
    }

    private var ask: some View {
        Stage(ground: Rjp.ground, floor: Rjp.floor, floorHeight: 78 + (names.values.max() ?? 18)) {
            Text(t("finder_title")).heading(.displayLarge).padding(.top, 16).padding(.bottom, 20)
            HStack(spacing: 8) {
                TextField("", text: $model.query, prompt: Text(t("finder_placeholder")).foregroundStyle(Rjp.muted))
                    .type(TypeStyle(size: 26, line: 36, weight: .semibold))
                    .textInputAutocapitalization(.never).autocorrectionDisabled().submitLabel(.search)
                    .focused($typing)
                    .onSubmit { if let best = model.best { app.open(.species(best.id)) } }
                    .accessibilityLabel(t("finder_title"))
                    .accessibilityIdentifier("search")
                if !model.query.isEmpty {
                    Button { model.query = "" } label: { Image(systemName: "xmark").font(.title3.weight(.semibold)).frame(width: 44, height: 44) }
                        .buttonStyle(.press).accessibilityLabel(t("search_clear"))
                }
            }
            .padding(.leading, 18).padding(.trailing, 8).frame(minHeight: 72)
            .background(Rjp.surface, in: .rect(cornerRadius: Corner.large))
            .contentShape(.rect).onTapGesture { typing = true }
            if model.query.isEmpty { PhotoButtons { app.identify($0) }.padding(.top, 12) }
            if !model.names.isEmpty {
                VStack(spacing: 0) { ForEach(model.names) { hit in Button { app.open(.species(hit.id)) } label: { Name(hit: hit) }.buttonStyle(.press) } }.padding(.top, 8)
            }
            if let best = model.best {
                Button { app.open(.species(best.id)) } label: { Plant(species: best.scientificName, grow: true).frame(width: 200) }
                    .buttonStyle(.press).accessibilityLabel(best.primaryName)
                    .frame(maxWidth: .infinity).padding(.top, 12).padding(.bottom, 14)
                    .id(best.id)
            } else if model.query.isBlank {
                HStack(alignment: .top, spacing: 0) {
                    ForEach(model.trio) { hit in
                        Button { app.open(.species(hit.id)) } label: {
                            VStack(spacing: 8) {
                                // A little wider than its column, so that the leaves of the three touch.
                                Inset(share: 1.24) { Plant(species: hit.scientificName, grow: true) }
                                Text(hit.primaryName.hyphenated).type(.labelSmall).multilineTextAlignment(.center)
                                    .onGeometryChange(for: CGFloat.self) { $0.size.height } action: { names[hit.id] = $0 }
                            }
                        }
                        .buttonStyle(.press).accessibilityElement(children: .ignore).accessibilityLabel(hit.primaryName).accessibilityAddTraits(.isButton)
                        .frame(maxWidth: .infinity)
                    }
                }
                .frame(minHeight: 200, alignment: .top).padding(.top, 20).padding(.bottom, 14)
            }
        }
    }

    private var found: String {
        if model.failed { return t("plantdb_error") }
        guard let answered = model.answered else { return t("search_loading") }
        return switch (model.hits.count, answered.isBlank, model.filters.isEmpty) {
        case (0, _, false): t("search_none_filtered")
        case (0, _, true): t("search_none", answered.trimmed)
        case (_, true, true): t("finder_browse")
        case (1, _, _): t("search_count_one")
        case (let count, _, _): t("search_count", "\(count)")
        }
    }

    @ViewBuilder private func icons(word: Bool) -> some View {
        ForEach(SpeciesFilter.allCases, id: \.self) { filter in
            let (name, on) = (label("filter", filter.rawValue), model.filters.contains(filter))
            Button { model.filters.formSymmetricDifference([filter]) } label: {
                HStack(spacing: 8) {
                    ActionIcon(filter.rawValue)
                    if word && filter == .easy { Text(name).type(.label).fixedSize() }
                }
                .padding(.leading, 10).padding(.trailing, word && filter == .easy ? 14 : 10).frame(minWidth: 48, minHeight: 48)
                .foregroundStyle(on ? Rjp.ground : Rjp.text)
                .background(on ? Rjp.text : .clear, in: .rect(cornerRadius: Corner.medium))
                .overlay { RoundedRectangle(cornerRadius: Corner.medium).strokeBorder(Rjp.text, lineWidth: 2) }
            }
            .buttonStyle(.press).accessibilityLabel(name).accessibilityAddTraits(on ? .isSelected : [])
            .accessibilityShowsLargeContentViewer { Text(name) }.accessibilityIdentifier("filter-\(filter.rawValue)")
        }
        if model.hits.isEmpty && !model.filters.isEmpty { IconButton("close", t("filter_clear"), look: .quiet, height: 48) { model.filters = [] } }
    }

    private var filters: some View {
        VStack(alignment: .leading, spacing: 14) {
            VStack(alignment: .leading, spacing: 4) {
                Text(found).heading(.headline).accessibilityAddTraits(.updatesFrequently)
                // What the pressed icons mean.
                if !model.filters.isEmpty {
                    Text(SpeciesFilter.allCases.filter(model.filters.contains).map { label("filter", $0.rawValue) }.joined(separator: ", ")).foregroundStyle(Rjp.muted).announced()
                }
            }
            ViewThatFits(in: .horizontal) {
                HStack(spacing: 6) { icons(word: true) }
                Flow(spacing: 6) { icons(word: false) }
            }
        }
        .frame(maxWidth: .infinity, alignment: .leading)
        .padding(.horizontal, gutter).padding(.top, 28).padding(.bottom, 8)
    }
}

private struct Name: View {
    let hit: SpeciesHit

    var body: some View {
        VStack(alignment: .leading, spacing: 0) {
            Text(hit.primaryName).type(TypeStyle(size: 18, line: 22, weight: .semibold))
            if hit.matchedName != hit.primaryName {
                Text(hit.matchedName == hit.scientificName ? hit.scientificName : t("search_also_known", hit.matchedName)).type(.bodyMedium).foregroundStyle(Rjp.muted)
            }
        }
        .padding(.horizontal, 16).padding(.vertical, 7)
        .frame(maxWidth: .infinity, minHeight: 48, alignment: .leading)
    }
}

private struct OnGuideShelf: View {
    let hit: SpeciesHit

    var body: some View {
        VStack(spacing: 0) {
            Inset(share: 0.8) { Plant(species: hit.scientificName) }
            Rjp.text.frame(height: 6)
            VStack(spacing: 2) {
                Text(hit.primaryName.hyphenated).type(.title)
                Text(hit.scientificName).type(.bodySmall).foregroundStyle(Rjp.muted)
            }
            .multilineTextAlignment(.center)
            .padding(.horizontal, 8).padding(.top, 9).padding(.bottom, 14)
        }
        .padding(.top, 22)
        .accessibilityElement(children: .ignore)
        .accessibilityLabel("\(hit.primaryName), \(hit.scientificName)")
    }
}
