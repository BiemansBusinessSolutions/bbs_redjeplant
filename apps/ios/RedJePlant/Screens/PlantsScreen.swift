import RJPCore
import SwiftUI

/// A plant with the names to show: its nickname, else the species' name; no name means an unknown species.
struct PlantCard: Identifiable {
    let plant: PlantRow
    let name: String?
    let scientificName: String?
    let thirst: Thirst
    /// The care engine has something urgent to say.
    let attention: Bool

    var id: String { plant.id }
    var shownName: String { name ?? t("plants_unknown_species") }
}

@Observable
final class PlantsModel {
    struct Loaded {
        let plants: [PlantCard]
        /// Due besides water, which the plants show themselves.
        let due: [(reminder: ReminderRow, name: String)]
        /// Plants of which the page asks how it went after a check.
        let toAsk: [PlantCard]
        let today: LocalDate
    }

    private(set) var loaded: Loaded?
    private(set) var failed = false
    var toast: Toast?
    /// What each drawing shows, by the plant's id: it gets water, food, a new pot.
    private(set) var done: [String: Done] = [:]

    /// The plants in the order they stand in. It stays the same while the app is open: a watered plant keeps its place.
    @ObservationIgnored private var order: [String] = []
    @ObservationIgnored private var orderedFor = -1

    func load(_ app: AppModel) async {
        do {
            let today = app.today
            let (plants, reminders, checks) = try await app.users.read { (try $0.listPlants(), try $0.listReminders(), try $0.listChecks()) }
            // Species names come from the plant DB; only open it when there is something to name.
            let ids = Set(plants.compactMap(\.speciesId))
            let lang = app.lang
            let species = ids.isEmpty ? [:] : (try? await app.plants.use { db in
                try Dictionary(uniqueKeysWithValues: ids.compactMap { id in try db.species(id, lang).map { (id, $0) } })
            }) ?? [:]
            guard !Task.isCancelled else { return }
            let cards = try plants.map { p in
                let s = p.speciesId.flatMap { species[$0] }
                // The latest event of each kind is all the care engine looks at.
                let events = [("watered", p.lastWateredAt), ("fertilised", p.lastFertilisedAt), ("repotted", p.lastRepottedAt)]
                    .compactMap { type, at in at.map { CareEventInput(type: type, occurredAt: $0) } }
                let thirst = Thirst(p, s?.care, reminders.first { $0.plantId == p.id && $0.kind == .water }, today: today)
                let urgent = try s?.care.map { try PlantAdvice($0, events: events, today: today, rules: app.rules, notThirsty: thirst.days != nil && !thirst.now).urgent } ?? []
                return PlantCard(plant: p, name: p.nickname ?? s?.primaryName, scientificName: s?.scientificName, thirst: thirst, attention: !urgent.isEmpty)
            }
            if app.visit != orderedFor || Set(order) != Set(cards.map(\.id)) {
                // Whatever wants water first comes first; without a rhythm it goes to the back.
                order = cards.enumerated().sorted { ($0.element.thirst.days ?? .max, $0.offset) < ($1.element.thirst.days ?? .max, $1.offset) }.map(\.element.id)
                orderedFor = app.visit
            }
            let place = Dictionary(uniqueKeysWithValues: order.enumerated().map { ($1, $0) })
            let past = Dictionary(grouping: checks, by: \.plantId)
            loaded = Loaded(
                plants: cards.sorted { place[$0.id, default: 0] < place[$1.id, default: 0] },
                due: Reminders.due(reminders, today).filter { $0.kind != .water }.map { r in (r, cards.first { $0.id == r.plantId }?.shownName ?? t("plants_unknown_species")) },
                toAsk: cards.filter { $0.scientificName != nil && CheckHistory.followUp(past[$0.id] ?? [], today: today) != nil }, today: today,
            )
            failed = false
        } catch {
            if !Task.isCancelled { failed = true }
        }
    }

    /// Logs a care event now, in the phone's local time with that moment's offset.
    func log(_ app: AppModel, _ plantId: String, _ name: String, _ type: String) {
        done[plantId] = Done(type)
        Task {
            do {
                let id = try await app.users.write { try $0.logCare(plantId, type, at: $0.localNow) }
                toast = Toast(text: t("plants_logged_for", name, label("care_event", type).inSentence)) { [self] in
                    done[plantId] = nil
                    Task {
                        do { try await app.users.write { try $0.deleteCareEvent(id) } } catch { toast = Toast(text: t("plants_action_failed")) }
                    }
                }
            } catch {
                done[plantId] = nil
                toast = Toast(text: t("plants_action_failed"))
            }
        }
    }
}

/// Your plants on a dark shelf, thirstiest first. Without plants it asks what yours is called.
struct PlantsScreen: View {
    @Environment(AppModel.self) private var app
    @State private var model = PlantsModel()
    @State private var width: CGFloat = 390

    var body: some View {
        Group {
            if model.failed {
                Notice(t("userdb_error"))
            } else if let loaded = model.loaded {
                if loaded.plants.isEmpty { SearchScreen() } else { shelves(loaded) }
            } else {
                Color.clear.pageGround(t("plants_title"))
            }
        }
        .task(id: app.revision) { await model.load(app) }
        .toast($model.toast)
    }

    private var another: some View { Button(t("plants_add_another")) { app.tab = .guide }.buttonStyle(.line) }

    private func shelves(_ loaded: PlantsModel.Loaded) -> some View {
        ScrollView {
            VStack(spacing: 0) {
                // With large letters the button goes under the title, so that neither has to break in the middle of a word.
                ViewThatFits(in: .horizontal) {
                    HStack(spacing: 12) {
                        Text(t("plants_title")).heading(.displaySmall).fixedSize()
                        Spacer(minLength: 0)
                        another.fixedSize()
                    }
                    VStack(alignment: .leading, spacing: 12) {
                        Text(t("plants_title")).heading(.displaySmall)
                        another
                    }
                    .frame(maxWidth: .infinity, alignment: .leading)
                }
                .padding(.horizontal, gutter).padding(.top, 12).padding(.bottom, 16)
                if let attention = app.sync.attention {
                    VStack(alignment: .leading, spacing: 0) {
                        Text(attentionText(attention))
                        Button(t("sync_notice_link")) {
                            app.settingsPath = [.sync]
                            app.tab = .settings
                        }
                        .buttonStyle(.link)
                    }
                    .card().padding(.horizontal, gutter).padding(.bottom, 12)
                }
                if !loaded.due.isEmpty || !loaded.toAsk.isEmpty { Today(loaded: loaded, model: model) }
                Shelves(items: loaded.plants, columns: columnsFor(width)) { card in
                    OnShelf(card: card, today: loaded.today, done: model.done[card.id]) { app.open(.plant(card.id)) } water: { model.log(app, card.id, card.shownName, "watered") }
                } empty: {
                    VStack(spacing: 0) {
                        Color.clear.aspectRatio(3 / 4, contentMode: .fit).containerRelativeShelf()
                        Rjp.shelf
                    }
                    .accessibilityHidden(true)
                }
            }
            .onGeometryChange(for: CGFloat.self) { $0.size.width } action: { width = $0 }
        }
        .swinging()
        .toolbar(.hidden, for: .navigationBar)
        .pageGround(t("plants_title"))
    }
}

// The space above a drawing, and its share of the width of its place.
private let above: CGFloat = 18
private let share: CGFloat = 0.86

private extension View {
    /// The place of a plant on the shelf: a bit narrower than its column, with room above it.
    func containerRelativeShelf() -> some View { Inset(share: share) { self }.padding(.top, above) }
}

/// One view in the middle, with this share of the width.
struct Inset: Layout {
    let share: CGFloat

    func sizeThatFits(proposal: ProposedViewSize, subviews: Subviews, cache: inout ()) -> CGSize {
        let width = proposal.replacingUnspecifiedDimensions(by: CGSize(width: 160, height: 0)).width
        return CGSize(width: width, height: subviews.first?.sizeThatFits(ProposedViewSize(width: width * share, height: nil)).height ?? 0)
    }

    func placeSubviews(in bounds: CGRect, proposal: ProposedViewSize, subviews: Subviews, cache: inout ()) {
        subviews.first?.place(at: CGPoint(x: bounds.midX, y: bounds.minY), anchor: .top, proposal: ProposedViewSize(width: bounds.width * share, height: nil))
    }
}

/// What is due besides water: the plants show that themselves.
private struct Today: View {
    @Environment(AppModel.self) private var app
    let loaded: PlantsModel.Loaded
    let model: PlantsModel

    var body: some View {
        VStack(alignment: .leading, spacing: 0) {
            Text(t("reminders_today")).heading(.headlineSmall).padding(.bottom, 8)
            ForEach(loaded.due, id: \.reminder.id) { reminder, name in
                let task = label("reminders.task", reminder.kind.rawValue)
                Line()
                HStack(spacing: 12) {
                    Button { app.open(.plant(reminder.plantId)) } label: {
                        VStack(alignment: .leading, spacing: 0) {
                            Text(task).type(.title)
                            Text(reminder.nextDueAt < loaded.today ? "\(name), \(t("reminders_overdue"))" : name)
                        }
                        .frame(maxWidth: .infinity, alignment: .leading).padding(.vertical, 4)
                    }
                    .buttonStyle(.press)
                    Button { model.log(app, reminder.plantId, name, reminder.kind.eventType) } label: { Image(systemName: "checkmark") }
                        .buttonStyle(.main).accessibilityLabel(t("reminders_done_for", task, name))
                }
                .padding(.vertical, 8)
            }
            ForEach(loaded.toAsk) { card in
                Line()
                Button { app.open(.plant(card.id, ask: true)) } label: {
                    VStack(alignment: .leading, spacing: 0) {
                        Text(t("check_follow_up")).type(.title)
                        Text(card.shownName)
                    }
                    .frame(maxWidth: .infinity, minHeight: 48, alignment: .leading).padding(.vertical, 12)
                }
                .buttonStyle(.press)
            }
        }
        .padding(.leading, 20).padding(.trailing, 14).padding(.top, 18).padding(.bottom, 8)
        .background(Rjp.surface, in: .rect(cornerRadius: Corner.large))
        .padding(.horizontal, gutter).padding(.bottom, 12)
    }
}

private struct OnShelf: View {
    let card: PlantCard
    let today: LocalDate
    let done: Done?
    let open: () -> Void
    let water: () -> Void

    var body: some View {
        let thirst = thirstText(card.thirst) ?? wateredText(card.plant.lastWateredAt, today: today)
        // A thirsty plant already says so in its thirst.
        let attention = card.attention && card.thirst.droop == 0 ? t("advice_needs_attention") : nil
        VStack(spacing: 0) {
            // The pot stands in front of the edge of the shelf.
            MyPlant(id: card.id, species: card.scientificName ?? "", look: card.plant.look, photoId: card.plant.photoId, droop: card.thirst.droop, done: done)
                .containerRelativeShelf().offset(y: 14).zIndex(1)
            VStack(spacing: 0) {
                VStack(spacing: 4) {
                    Text(card.shownName.hyphenated).type(.titleLarge).lineLimit(3)
                    Text(thirst).type(.bodyMedium)
                    if let attention { Text(attention).type(.bodyMedium).foregroundStyle(Rjp.accent) }
                }
                // Large letters go on to a next line; without this the text is cut off.
                .fixedSize(horizontal: false, vertical: true)
                .accessibilityElement(children: .ignore)
                .accessibilityLabel([card.shownName, thirst, attention].compactMap(\.self).joined(separator: ", "))
                .accessibilityAddTraits(.isButton)
                .accessibilityAction(.default, open)
                Spacer(minLength: 12)
                WaterButton(card: card, today: today, water: water)
            }
            .multilineTextAlignment(.center)
            .foregroundStyle(Rjp.onShelf)
            .padding(.horizontal, 8).padding(.top, 26).padding(.bottom, 28)
            .frame(maxWidth: .infinity, maxHeight: .infinity)
            .background(Rjp.shelf)
        }
        .contentShape(.rect)
        .onTapGesture(perform: open)
        // The watering can comes in front of the neighbours.
        .zIndex(done == nil ? 0 : 1)
    }
}

private struct WaterButton: View {
    let card: PlantCard
    let today: LocalDate
    let water: () -> Void

    var body: some View {
        // A second watering on the same day can be logged on the plant's own page.
        let done = card.plant.lastWateredAt.flatMap { try? LocalTime.date(of: $0) }.map { $0 >= today } ?? false
        let due = card.thirst.droop > 0
        Button(action: water) {
            Text(t(done ? "plants_watered_today_short" : "plants_water_now")).type(.label)
                .padding(.horizontal, 12).padding(.vertical, 8).frame(minHeight: 48)
                .foregroundStyle(due && !done ? Rjp.onAccent : Rjp.onShelf)
                .background(due && !done ? Rjp.accent : .clear, in: .rect(cornerRadius: Corner.medium))
                .overlay { if !due && !done { RoundedRectangle(cornerRadius: Corner.medium).strokeBorder(Rjp.onShelf.opacity(0.55), lineWidth: 2) } }
        }
        .buttonStyle(.press)
        .disabled(done)
        .accessibilityLabel(done ? t("plants_watered_today_short") : t("plants_water_now_for", card.shownName))
        .sensoryFeedback(.success, trigger: done) { !$0 && $1 }
    }
}
