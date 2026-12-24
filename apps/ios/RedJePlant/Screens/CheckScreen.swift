import RJPCore
import SwiftUI

/// The plant check: one symptom, a few questions made for this plant, and careful advice.
@Observable
final class CheckModel {
    nonisolated struct Loaded: Sendable {
        let species: Species
        /// The user's own plant that the check is about; nil from the guide.
        let plant: PlantRow?
        let check: CheckPlant
        let texts: CheckTexts
        let symptoms: [Choice]
        let today: LocalDate
        /// The checks of this plant so far.
        let past: [PastCheck]
        /// Answers that the app has already, per question.
        let known: [String: String]
        var taken: [Taken] = []
        /// The check could not be kept with the plant.
        var keepFailed = false
        /// The plant could not be added to My plants.
        var addFailed = false

        var name: String { plant?.nickname ?? species.primaryName }
        var symptom: String { taken.first?.answer ?? "" }
        var answered: [Taken] { taken.filter { $0.question != Taken.more && !$0.known } }
        var answers: [Answer] { taken.filter { $0.question != Taken.more && $0.question != Taken.symptom }.map { Answer($0.question, $0.answer) } }
        /// Nil as long as no symptom was chosen.
        var step: Step? { taken.last?.step }
        /// What the check found, now that earlier advice did or did not help. Nil while asking, and when all is normal.
        var advised: Advised? {
            guard case .result(let kind, let causes, _) = step, kind != .normal else { return nil }
            return CheckHistory.review(Advised(kind.rawValue, causes), symptom: symptom, answers: answers, past: past, today: today)
        }
        var earlier: [PastCheck] { past.filter { $0.occurredAt.prefix(10) != today.description } }

        func text(_ key: String) -> String? { texts.of(key, check) }
        func answer(_ question: String, _ answer: String) -> String {
            text(question == Taken.symptom ? "symptom.\(answer)" : answer == "unknown" ? "answer.unknown" : "answer.\(question).\(answer)") ?? ""
        }

        var title: String {
            switch step {
            case nil: t("check_what")
            case .question(let id, _): text("question.\(id)") ?? ""
            case .result(let kind, _, _):
                if let advised, advised.result == ResultKind.one.rawValue, let cause = advised.causes.first { text("cause.\(cause).likely") ?? "" } else {
                    text("result.\(advised?.result ?? kind.rawValue).title") ?? ""
                }
            }
        }
    }

    enum State { case loading, notFound, failed, loaded(Loaded) }

    private(set) var state = State.loading
    @ObservationIgnored private let app: AppModel
    @ObservationIgnored private var busy = false

    init(_ app: AppModel) { self.app = app }

    func load(_ speciesId: String, _ plantId: String?, _ symptom: String?) async {
        do {
            let (today, lang) = (app.today, app.lang)
            let own = try await app.users.read { repo in
                try plantId.flatMap { id in try repo.plant(id: id).map { (plant: $0, past: try repo.listChecks(id), events: try repo.listCareEvents(id)) } }
            }
            let known = CheckHistory.known(
                light: own?.plant.look.light, events: (own?.events ?? []).map { CareEventInput(type: $0.type, occurredAt: $0.occurredAt) }, today: today,
            )
            let texts = try await app.plants.checkTexts(lang)
            let loaded: Loaded? = try await app.plants.use { db in
                guard let species = try db.species(speciesId, lang), let check = try db.checkPlant(speciesId, lang) else { return nil }
                let symptoms = try db.symptoms(of: check, in: CheckSeason(today))
                let chosen = try symptoms.first { $0.id == symptom }.map { try db.take(Taken.symptom, $0, known: known) }
                return Loaded(
                    species: species, plant: own?.plant, check: check, texts: texts, symptoms: symptoms, today: today, past: own?.past ?? [], known: known,
                    taken: chosen ?? [],
                )
            }
            state = loaded.map(State.loaded) ?? .notFound
        } catch {
            state = .failed
        }
    }

    func take(_ question: String, _ choice: Choice) { go { now in { [known = now.known] db in try db.take(question, choice, known: known) } } }
    func more(_ next: Int) { go { now in { [known = now.known] db in try db.takeMore(next, known: known) } } }

    private func go(_ step: (Loaded) -> @Sendable (PlantDb) throws -> [Taken]) {
        // A second press on the same screen changes nothing.
        guard case .loaded(var now) = state, !busy else { return }
        busy = true
        let step = step(now)
        Task {
            defer { busy = false }
            do {
                now.taken += try await app.plants.use(step)
                state = .loaded(now)
                await keep(now)
            } catch {
                state = .failed
            }
        }
    }

    /// Keeps the result with the user's own plant.
    private func keep(_ result: Loaded) async {
        guard let plant = result.plant, let advised = result.advised else { return }
        do {
            _ = try await app.users.write { try $0.saveCheck(plant.id, symptom: result.symptom, answers: result.answers, advised: advised, at: $0.localNow) }
        } catch {
            change { $0.keepFailed = true }
        }
    }

    /// What the app answered itself goes together with the answer before it.
    func back() {
        guard !busy else { return }
        change { now in
            while now.taken.last?.known == true { now.taken.removeLast() }
            _ = now.taken.popLast()
            now.keepFailed = false
        }
    }

    func again() { change { ($0.taken, $0.keepFailed) = ([], false) } }

    /// Adds this species to My plants, with this check, and opens it.
    func add() {
        guard case .loaded(let result) = state, !busy else { return }
        busy = true
        Task {
            defer { busy = false }
            do {
                let id = try await app.users.write { repo in
                    let id = try repo.addPlant(speciesId: result.species.id)
                    if let advised = result.advised { _ = try repo.saveCheck(id, symptom: result.symptom, answers: result.answers, advised: advised, at: repo.localNow) }
                    return id
                }
                app.openNew(id)
            } catch {
                change { $0.addFailed = true }
            }
        }
    }

    private func change(_ new: (inout Loaded) -> Void) {
        guard case .loaded(var now) = state else { return }
        new(&now)
        state = .loaded(now)
    }
}

/// The most questions anyone gets, the symptom included.
private let maxSteps = 5

struct CheckScreen: View {
    let speciesId: String
    let plantId: String?
    /// Chosen already when the check goes on from an earlier one.
    let symptom: String?
    @Environment(AppModel.self) private var app
    @State private var model: CheckModel?

    var body: some View {
        Group {
            switch model?.state {
            case nil, .loading: Color.clear.pageGround("")
            case .notFound: Notice(t("species_not_found"))
            case .failed: Notice(t("plantdb_error"))
            case .loaded(let state): if let model { CheckPage(state: state, model: model) }
            }
        }
        .task {
            guard model == nil else { return }
            let model = CheckModel(app)
            self.model = model
            await model.load(speciesId, plantId, symptom)
        }
    }
}

private struct CheckPage: View {
    let state: CheckModel.Loaded
    let model: CheckModel
    @Environment(AppModel.self) private var app
    @AccessibilityFocusState private var onTitle: Bool

    var body: some View {
        Page(title: t("check_open")) {
            VStack(alignment: .leading, spacing: 0) {
                if case .result = state.step {} else { Progress(step: state.answered.count + 1) }
                if state.step != nil { thisPlant }
                Text(state.title).heading(.headlineLarge).padding(.top, 16).accessibilityFocused($onTitle).accessibilityIdentifier("check-title")
                switch state.step {
                case nil: Symptoms(state: state, model: model)
                case .question(let id, let answers): self.answers(id, answers)
                case .result(let kind, _, let next): AdviceStep(state: state, kind: kind, next: next, model: model)
                }
            }
            .column().padding(.bottom, 40)
        }
        // Every step starts at the top, and VoiceOver reads its title.
        .id(state.taken.count)
        .onAppear { if !state.taken.isEmpty { onTitle = true } }
        // Back goes to the previous question first.
        .navigationBarBackButtonHidden(!state.taken.isEmpty)
        .toolbar {
            if !state.taken.isEmpty {
                ToolbarItem(placement: .topBarLeading) { Button(t("check_previous"), systemImage: "chevron.backward") { model.back() }.accessibilityIdentifier("previous") }
            }
        }
    }

    /// The plant with the symptom that is asked about.
    private var thisPlant: some View {
        VStack(spacing: 6) {
            Sick(state: state, symptom: DrawnSymptom(rawValue: state.symptom)).frame(width: 132)
            Text(state.name).foregroundStyle(Rjp.muted).multilineTextAlignment(.center)
        }
        .frame(maxWidth: .infinity).padding(.top, 14)
    }

    @ViewBuilder private func answers(_ question: String, _ answers: [Choice]) -> some View {
        if let hint = state.text("question.\(question).hint") { Text(hint).padding(.top, 10) }
        VStack(spacing: 10) {
            ForEach(answers) { choice in
                let unknown = choice.id == "unknown"
                Button { model.take(question, choice) } label: {
                    Text(state.answer(question, choice.id)).type(TypeStyle(size: 18, line: 22, weight: unknown ? .regular : .bold))
                        .multilineTextAlignment(.leading)
                        .padding(.horizontal, 18).padding(.vertical, 12).frame(maxWidth: .infinity, minHeight: 58, alignment: .leading)
                        .background(unknown ? .clear : Rjp.surface, in: .rect(cornerRadius: Corner.medium))
                        .overlay { if unknown { RoundedRectangle(cornerRadius: Corner.medium).strokeBorder(Rjp.muted, lineWidth: 2) } }
                }
                .buttonStyle(.press).accessibilityIdentifier("answer")
            }
        }
        .padding(.top, 20)
    }
}

private struct Progress: View {
    let step: Int

    var body: some View {
        HStack(spacing: 6) { ForEach(0..<maxSteps, id: \.self) { Capsule().fill($0 < step ? Rjp.text : Rjp.floor).frame(height: 6) } }
            .padding(.top, 8)
            .accessibilityElement().accessibilityLabel(t("check_progress", "\(step)", "\(maxSteps)"))
    }
}

private struct Sick: View {
    let state: CheckModel.Loaded
    let symptom: DrawnSymptom?

    var body: some View {
        Plant(species: state.species.scientificName, seed: state.plant?.id, look: state.plant?.look ?? PlantLook(), symptom: symptom)
    }
}

private struct Symptoms: View {
    let state: CheckModel.Loaded
    let model: CheckModel
    @State private var width: CGFloat = 350

    var body: some View {
        let drawn = state.symptoms.filter { DrawnSymptom(rawValue: $0.id) != nil }
        let columns = min(3, columnsFor(width))
        Grid(horizontalSpacing: 12, verticalSpacing: 12) {
            ForEach(Array(stride(from: 0, to: drawn.count, by: columns)), id: \.self) { start in
                GridRow {
                    ForEach(drawn[start..<min(start + columns, drawn.count)]) { tile($0) }
                    ForEach(0..<max(0, start + columns - drawn.count), id: \.self) { _ in Color.clear.gridCellUnsizedAxes(.vertical) }
                }
            }
        }
        .fixedSize(horizontal: false, vertical: true)
        .padding(.top, 18)
        .frame(maxWidth: .infinity)
        .onGeometryChange(for: CGFloat.self) { $0.size.width } action: { width = $0 }
        Flow(spacing: 10) {
            ForEach(state.symptoms.filter { DrawnSymptom(rawValue: $0.id) == nil }) { choice in
                Button(state.answer(Taken.symptom, choice.id)) { model.take(Taken.symptom, choice) }.buttonStyle(.line)
            }
        }
        .padding(.top, 14)
    }

    private func tile(_ choice: Choice) -> some View {
        Button { model.take(Taken.symptom, choice) } label: {
            VStack(spacing: 8) {
                Sick(state: state, symptom: DrawnSymptom(rawValue: choice.id)).frame(width: 108)
                Text(state.answer(Taken.symptom, choice.id).hyphenated).type(.titleSmall).multilineTextAlignment(.center)
            }
            .padding(.horizontal, 10).padding(.vertical, 14)
            .frame(maxWidth: .infinity, maxHeight: .infinity, alignment: .top)
            // Tiles next to each other are as high as the highest.
            .background(Rjp.surface, in: .rect(cornerRadius: Corner.medium))
        }
        .buttonStyle(.press)
        .accessibilityLabel(state.answer(Taken.symptom, choice.id)).accessibilityIdentifier("symptom")
    }
}

private struct AdviceStep: View {
    let state: CheckModel.Loaded
    let kind: ResultKind
    let next: Int?
    let model: CheckModel
    @Environment(AppModel.self) private var app

    var body: some View {
        let advised = state.advised
        let causes = advised?.causes ?? []
        let soilFirst = advised?.result == ResultKind.feelSoilFirst.rawValue
        if advised?.result == ResultKind.one.rawValue, let cause = causes.first {
            CauseSteps(title: t("check_do"), steps: state.text("cause.\(cause).steps"))
        } else {
            Text(state.text("result.\(advised?.result ?? kind.rawValue).text") ?? "").padding(.top, 10)
            if soilFirst && !causes.isEmpty { Text(t("check_also")).type(.titleSmall).padding(.top, 10) }
            ForEach(causes, id: \.self) { CauseSteps(title: state.text("cause.\($0).name") ?? "", steps: state.text("cause.\($0).steps")) }
        }
        if state.keepFailed {
            Text(t("plants_action_failed")).padding(.top, 24)
        } else if state.plant != nil && !causes.isEmpty && !soilFirst {
            Text(t("check_kept")).padding(.top, 24)
        }
        if let next { Button(state.text("result.normal.more") ?? "") { model.more(next) }.buttonStyle(.mainWide).padding(.top, 28) }
        if state.plant != nil {
            if next == nil { Button(t("check_done")) { app.back() }.buttonStyle(.mainWide).padding(.top, 28) } else {
                Button(t("check_done")) { app.back() }.buttonStyle(.lineWide).padding(.top, 8)
            }
        } else {
            VStack(alignment: .leading, spacing: 0) {
                Text(t("check_own")).heading(.titleLarge)
                Text(advised != nil ? t("check_own_check") : t("check_own_text")).padding(.top, 6).padding(.bottom, 14)
                Button(t("plants_add")) { model.add() }.buttonStyle(.mainWide)
                if state.addFailed { Text(t("plants_action_failed")).padding(.top, 10) }
            }
            .card().padding(.top, 28)
        }
        earlier
        let known = state.taken.filter(\.known)
        if !known.isEmpty {
            Text(t("check_known")).heading(.titleLarge).padding(.top, 28)
            ForEach(known, id: \.question) { FactRow(state.text("question.\($0.question)") ?? "", state.answer($0.question, $0.answer)) }
        }
        Given(state: state, model: model)
    }

    @ViewBuilder private var earlier: some View {
        if !state.earlier.isEmpty {
            Text(t("check_earlier")).heading(.titleLarge).padding(.top, 28).padding(.bottom, 4)
            ForEach(state.earlier) { past in
                VStack(alignment: .leading, spacing: 0) {
                    Text(dayText(past.occurredAt)).foregroundStyle(Rjp.muted)
                    Text(state.answer(Taken.symptom, past.symptom)).type(.titleSmall)
                    Text(foundText(past, state.texts, state.check))
                }
                .frame(maxWidth: .infinity, alignment: .leading).padding(.vertical, 10).accessibilityElement(children: .combine)
                Line()
            }
        }
    }
}

/// What to do, one numbered step per line.
private struct CauseSteps: View {
    let title: String
    let steps: String?

    var body: some View {
        VStack(alignment: .leading, spacing: 8) {
            Text(title).heading(.titleLarge)
            ForEach(Array((steps ?? "").split(separator: "\n").enumerated()), id: \.offset) { i, line in
                HStack(alignment: .top, spacing: 6) {
                    Text("\(i + 1).").type(TypeStyle(size: 17, line: 25, weight: .extrabold)).frame(minWidth: 20, alignment: .leading)
                    Text(line)
                }
                .accessibilityElement(children: .combine)
            }
        }
        .padding(.top, 24)
    }
}

/// The answers that led to this advice, and the way to start again.
private struct Given: View {
    let state: CheckModel.Loaded
    let model: CheckModel
    @State private var open = false

    var body: some View {
        Button(t("check_answers")) { open.toggle() }.buttonStyle(.link).padding(.top, 20)
        if open {
            ForEach(state.answered, id: \.question) { given in
                FactRow(given.question == Taken.symptom ? t("check_what") : state.text("question.\(given.question)") ?? "", state.answer(given.question, given.answer))
            }
        }
        Button(t("check_again")) { model.again() }.buttonStyle(.link)
    }
}
