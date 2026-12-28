import RJPCore
import SwiftUI

@Observable
final class PlantModel {
    struct Loaded {
        let plant: PlantRow
        let species: Species?
        let events: [CareEventRow]
        let reminders: [ReminderRow]
        /// Nil when the species is unknown or has no care profile.
        let advice: PlantAdvice?
        let thirst: Thirst
        let today: LocalDate
        /// The days between waterings that count for this plant, or nil when there is nothing to go by.
        let interval: Int?
        /// What we suggest for this plant; nil when the species is unknown.
        let suggested: Rhythm?
        /// Another rhythm that fits the care log better.
        let offer: RhythmOffer?
        /// Nil when the plant DB has no plant check for it.
        let check: CheckPlant?
        let texts: CheckTexts
        let checks: [PastCheck]

        var name: String { plant.nickname ?? species?.primaryName ?? t("plants_unknown_species") }
        /// Two weeks after a check: how did it go?
        var askAbout: PastCheck? { check == nil ? nil : CheckHistory.followUp(checks, today: today) }
        var tooDark: Bool { species?.care.map { Watering.tooDark(needs: $0.light, stands: plant.look.light) } ?? false }
        func text(_ key: String) -> String { texts.of(key, check) ?? "" }
    }

    enum State { case loading, notFound, failed, loaded(Loaded) }

    private(set) var state = State.loading
    var toast: Toast?
    /// What the drawing shows: the plant gets water, food, a new pot.
    private(set) var done: Done?

    @ObservationIgnored let id: String
    @ObservationIgnored private let app: AppModel

    init(_ id: String, _ app: AppModel) { (self.id, self.app) = (id, app) }

    func load() async {
        do {
            let (id, lang, today) = (id, app.lang, app.today)
            let row = try await app.users.read {
                (plant: try $0.plant(id: id), events: try $0.listCareEvents(id), reminders: try $0.listReminders(id), checks: try $0.listChecks(id))
            }
            guard let plant = row.plant else {
                state = .notFound
                return
            }
            let found = try? await app.plants.use { db in try plant.speciesId.map { (try db.species($0, lang), try db.checkPlant($0, lang)) } }
            let (species, check) = (found?.0, found?.1)
            let texts = try await app.plants.checkTexts(lang)
            guard !Task.isCancelled else { return }
            let care = species?.care
            let water = row.reminders.first { $0.kind == .water }
            let thirst = Thirst(plant, care, water, today: today)
            let interval = Thirst.interval(plant, care, water)
            let events = row.events.map { CareEventInput(type: $0.type, occurredAt: $0.occurredAt) }
            state = .loaded(Loaded(
                plant: plant, species: species, events: row.events, reminders: row.reminders,
                advice: try care.map { try PlantAdvice($0, events: events, today: today, rules: app.rules, notThirsty: thirst.days != nil && !thirst.now) },
                thirst: thirst, today: today, interval: interval, suggested: care.map { Watering.suggest(waterNeed: $0.waterNeed, look: plant.look) },
                offer: interval.flatMap { Watering.offer(row.events, intervalDays: $0, since: plant.rhythmSince) }, check: check, texts: texts, checks: row.checks,
            ))
        } catch {
            if !Task.isCancelled { state = .failed }
        }
    }

    /// Changes something in the user DB. The page loads again by itself.
    private func change(_ block: @escaping @Sendable (UserRepo) throws -> Void, then: (() -> Void)? = nil) {
        Task {
            do {
                try await app.users.write(block)
                then?()
            } catch {
                toast = Toast(text: t("plants_action_failed"))
            }
        }
    }

    /// Logs a care event now, or at an earlier `moment`, in the phone's local time with that moment's offset.
    func log(_ type: String, at moment: Date? = nil) {
        // The drawing shows what happens now.
        done = moment == nil ? Done(type) : nil
        Task { [id] in
            do {
                let event = try await app.users.write { try $0.logCare(id, type, at: moment.map { LocalTime.local($0, .current) } ?? $0.localNow) }
                toast = Toast(text: t("plants_logged", label("care_event", type))) { [self] in
                    done = nil
                    change { try $0.deleteCareEvent(event) }
                }
            } catch {
                done = nil
                toast = Toast(text: t("plants_action_failed"))
            }
        }
    }

    func delete(_ event: CareEventRow) {
        change({ try $0.deleteCareEvent(event.id) }) { [self] in
            toast = Toast(text: t("plants_event_deleted", label("care_event", event.type))) { [self] in change { try $0.restoreCareEvent(event.id) } }
        }
    }

    func delete(_ check: PastCheck) {
        change({ try $0.deleteCheck(check.id) }) { [self] in
            toast = Toast(text: t("plants_event_deleted", t("check_open"))) { [self] in change { try $0.restoreCheck(check.id) } }
        }
    }

    func setOutcome(_ check: PastCheck, _ outcome: Outcome) {
        change({ try $0.setOutcome(check.id, outcome) }) { [self] in
            // After "still the same" the next check opens, so there is nothing to say here.
            if outcome != .same { toast = Toast(text: t("check_noted")) { [self] in change { try $0.setOutcome(check.id, nil) } } }
        }
    }

    func setReminder(_ kind: ReminderKind, _ days: Int) { change { [id] in _ = try $0.setReminder(id, kind, intervalDays: days) } }
    func deleteReminder(_ kind: ReminderKind) { change { [id] in try $0.deleteReminder(id, kind) } }
    /// `own` is the rhythm the user chose (nil: what we suggest); a water reminder follows with `days`.
    func setRhythm(own: Int?, days: Int) { change { [id] in try $0.setRhythm(id, own: own, days: days) } }
    func keepRhythm() { change { [id] in try $0.keepRhythm(id) } }

    func remove() { change({ [id] in try $0.deletePlant(id) }) { [app] in app.back() } }
}

/// One of the user's own plants.
struct PlantScreen: View {
    let id: String
    let asked: Bool
    @Environment(AppModel.self) private var app
    @State private var model: PlantModel?

    var body: some View {
        Group {
            if let model { PlantPage(model: model, asked: asked) } else { Color.clear.pageGround("") }
        }
        .task(id: app.revision) {
            let model = model ?? PlantModel(id, app)
            self.model = model
            await model.load()
        }
    }
}

private struct PlantPage: View {
    @Bindable var model: PlantModel
    let asked: Bool
    @Environment(AppModel.self) private var app
    @State private var confirming = false
    @State private var addingPast = false

    var body: some View {
        Group {
            switch model.state {
            case .loading: Color.clear.pageGround("")
            case .notFound: Notice(t("plants_not_found"))
            case .failed: Notice(t("userdb_error"))
            case .loaded(let state): content(state)
            }
        }
        .toast($model.toast)
    }

    private func content(_ state: PlantModel.Loaded) -> some View {
        ScrollViewReader { scroll in
            Page(title: state.name) {
                Top(state: state, done: model.done)
                Doing(state: state, model: model) {
                    // Into view, as the undo of the last watering can be on top of it.
                    withAnimation { scroll.scrollTo("doing", anchor: .center) }
                }
                .id("doing")
                VStack(alignment: .leading, spacing: 0) {
                    if let check = state.askAbout { HowNow(state: state, check: check, model: model).id("how") }
                    if let offer = state.offer { Offer(offer: offer, model: model) }
                    PageSection(t("advice_title")) { AdviceView(state: state) }
                    WhyRhythm(state: state, model: model)
                    PageSection(t("reminders_title")) { RemindersView(state: state, model: model) }
                    PageSection(t("plants_history")) { history(state) } action: {
                        IconButton("more", t("past_title"), look: .quiet) { addingPast = true }.accessibilityIdentifier("past")
                    }
                    Button { confirming = true } label: { ActionLabel(t("plants_remove"), "remove") }.buttonStyle(.line).padding(.top, 36)
                }
                .column().padding(.bottom, 40)
            }
            // The buttons are below the drawing, which can be out of sight by then.
            .onChange(of: model.done?.id) { if model.done != nil { withAnimation { scroll.scrollTo("drawing") } } }
            .toolbar {
                if let species = state.species {
                    ToolbarItem(placement: .topBarTrailing) {
                        Button { app.open(.species(species.id)) } label: { ActionIcon("info", size: 22) }
                            .accessibilityLabel(t("plants_species_link")).accessibilityIdentifier("species")
                    }
                }
            }
            .task { if asked, state.askAbout != nil { scroll.scrollTo("how", anchor: .center) } }
        }
        .sheet(isPresented: $addingPast) { PastCare { model.log($0, at: $1) } }
        .confirmationDialog(t("plants_remove_confirm"), isPresented: $confirming, titleVisibility: .visible) {
            Button(t("plants_remove_yes"), role: .destructive) { model.remove() }
            Button(t("plants_cancel"), role: .cancel) {}
        }
    }

    private struct Entry: Identifiable {
        let id: String, name: String, at: String, more: String?
        let delete: () -> Void
    }

    /// The care log and the checks together, newest first.
    @ViewBuilder private func history(_ state: PlantModel.Loaded) -> some View {
        let events = state.events.map { e in Entry(id: e.id, name: label("care_event", e.type), at: e.occurredAt, more: e.note) { model.delete(e) } }
        let checks = state.checks.map { c in
            Entry(id: c.id, name: state.text("symptom.\(c.symptom)"), at: c.occurredAt, more: foundText(c, state.texts, state.check)) { model.delete(c) }
        }
        let entries = (events + checks).map { ($0, LocalTime.moment($0.at)) }.sorted { a, b in
            guard let x = a.1, let y = b.1 else { return a.1 != nil }
            return x > y
        }.map(\.0)
        if entries.isEmpty { Text(t("plants_history_empty")).foregroundStyle(Rjp.muted) }
        ForEach(entries) { entry in
            HStack {
                VStack(alignment: .leading, spacing: 0) {
                    Text(entry.name).type(.titleSmall)
                    Text(momentText(entry.at)).type(.bodyMedium).foregroundStyle(Rjp.muted)
                    if let more = entry.more { Text(more).type(.bodySmall) }
                }
                .frame(maxWidth: .infinity, alignment: .leading)
                .accessibilityElement(children: .combine)
                Button(action: entry.delete) { ActionIcon("remove", size: 22).foregroundStyle(Rjp.muted).frame(width: 48, height: 48) }
                    .buttonStyle(.press).accessibilityLabel(t("plants_delete_event", entry.name, momentText(entry.at)))
            }
            Line()
        }
    }
}

/// The plant itself: its name, when it wants water, and its drawing.
private struct Top: View {
    let state: PlantModel.Loaded
    /// What was just done for it.
    let done: Done?

    var body: some View {
        let plant = state.plant
        Stage(floorHeight: 76) {
            Text(state.name.hyphenated).heading(.name(state.name)).accessibilityLabel(state.name)
            if let species = state.species {
                Text("\(Text(species.scientificName).italic())\(plant.location.map { ", \($0)" } ?? "")").padding(.top, 14)
            } else if let location = plant.location {
                Text(location).padding(.top, 14)
            }
            if let thirst = thirstText(state.thirst) { Text(thirst).type(.headline).padding(.top, 12) }
            Text(wateredText(plant.lastWateredAt, today: state.today)).padding(.top, 2).padding(.bottom, 16)
            if let amount = Watering.amount(state.species, potDiameterCm: plant.look.potDiameterCm) { Text(t("water_amount", "\(amount)")).padding(.bottom, 16) }
            Inset(share: 0.66) {
                MyPlant(id: plant.id, species: state.species?.scientificName ?? "", look: plant.look, photoId: plant.photoId, droop: state.thirst.droop, done: done).frame(maxWidth: 270)
            }
            .padding(.top, 8).padding(.bottom, 18).id("drawing")
        }
    }
}

/// One row of buttons right below the plant. The plus opens the other care.
private struct Doing: View {
    let state: PlantModel.Loaded
    let model: PlantModel
    let opened: () -> Void
    @Environment(AppModel.self) private var app
    @State private var others = false

    var body: some View {
        VStack(spacing: 16) {
            // The lifebuoy has its word where there is room for it.
            ViewThatFits(in: .horizontal) {
                row(word: true)
                row(word: false)
            }
            if others { OtherCare { model.log($0) } }
        }
        .padding(.bottom, 20).column()
        .background { Rjp.stageFloor.padding(.horizontal, -200) }
        .animation(.snappy, value: others)
        .onChange(of: others) { if others { opened() } }
    }

    private func row(word: Bool) -> some View {
        HStack(spacing: 8) {
            IconButton("water", t("plants_water_now"), look: state.thirst.now ? .due : .main, wide: true, height: 60, size: 32) { model.log("watered") }
                .accessibilityIdentifier("water")
            if state.thirst.now { IconButton("wet", t("water_still_wet"), height: 60) { model.log("soil_wet") } }
            if let species = state.species, state.check != nil {
                IconButton("rescue", t("check_open"), word: word, height: 60) { app.open(.check(species: species.id, plant: state.plant.id)) }.accessibilityIdentifier("check")
            }
            IconButton("edit", t("look_open"), height: 60) { app.open(.look(state.plant.id, sizeFirst: false)) }.accessibilityIdentifier("look")
            IconButton(others ? "close" : "more", t("plants_log_other"), height: 60) { others.toggle() }.accessibilityIdentifier("others")
        }
    }
}

private struct OtherCare: View {
    let log: (String) -> Void
    static let kinds = [("fertilised", "feed"), ("repotted", "repot"), ("pruned", "prune"), ("pest_treated", "pests"), ("moved", "move")]
    @ScaledMetric(relativeTo: .body) private var least: CGFloat = 62

    var body: some View {
        LazyVGrid(columns: [GridItem(.adaptive(minimum: least), spacing: 6, alignment: .top)], spacing: 12) {
            ForEach(Self.kinds, id: \.0) { type, icon in
                Button { log(type) } label: {
                    VStack(spacing: 6) {
                        ActionIcon(icon).frame(maxWidth: .infinity, minHeight: 52).background(Rjp.stage, in: .rect(cornerRadius: Corner.medium))
                        // The bug on the icon says against what; the log, without icons, has it in words.
                        Text((type == "pest_treated" ? t("plants_treated") : label("care_event", type))).type(.labelSmall).lineLimit(1).minimumScaleFactor(0.75)
                    }
                }
                .buttonStyle(.press).accessibilityLabel(label("care_event", type)).accessibilityIdentifier("care")
            }
        }
    }
}

/// Care that was not logged when it was given. Stands with the care log, because it is not for every day.
private struct PastCare: View {
    let log: (String, Date) -> Void
    @Environment(\.dismiss) private var dismiss
    @State private var type = "watered"
    // Yesterday: for today there are the buttons below the plant.
    @State private var moment = Calendar.current.date(byAdding: .day, value: -1, to: .now) ?? .now

    var body: some View {
        ScrollView {
            VStack(alignment: .leading, spacing: 16) {
                Text(t("past_title")).heading(.headline)
                Text(t("past_what")).heading(.titleLarge)
                Flow {
                    ForEach(["watered"] + OtherCare.kinds.map(\.0), id: \.self) { kind in Chip(text: label("care_event", kind), on: type == kind) { type = kind } }
                }
                DatePicker(selection: $moment, in: ...Date.now) { Text(t("past_when")).heading(.titleLarge) }
                    .environment(\.locale, Lang.current.locale).padding(.vertical, 8)
                Button(t("plants_save")) {
                    log(type, moment)
                    dismiss()
                }
                .buttonStyle(.mainWide).accessibilityIdentifier("save-past")
                Button(t("sync_cancel")) { dismiss() }.buttonStyle(.lineWide)
            }
            .padding(.vertical, 28).column()
        }
        .foregroundStyle(Rjp.text).tint(Rjp.primary)
        .presentationDetents([.medium, .large])
        .presentationBackground(Rjp.ground)
    }
}

/// Two weeks after a check: did it help? "Still the same" goes on with a new check.
private struct HowNow: View {
    let state: PlantModel.Loaded
    let check: PastCheck
    let model: PlantModel
    @Environment(AppModel.self) private var app

    var body: some View {
        VStack(alignment: .leading, spacing: 10) {
            Text(state.text("again.\(check.symptom)")).heading(.titleLarge)
            Text(t("check_last_time", dayText(check.occurredAt), foundText(check, state.texts, state.check)))
            Button(state.text("again.no")) { model.setOutcome(check, .better) }.buttonStyle(.mainWide)
            Button(state.text("again.yes")) {
                model.setOutcome(check, .same)
                if let species = state.species { app.open(.check(species: species.id, plant: state.plant.id, symptom: check.symptom)) }
            }
            .buttonStyle(.mainWide)
            Button(state.text("answer.unknown")) { model.setOutcome(check, .unknown) }.buttonStyle(.lineWide)
        }
        .card().padding(.top, 24)
    }
}

/// The care log says that another rhythm fits this plant better.
private struct Offer: View {
    let offer: RhythmOffer
    let model: PlantModel

    var body: some View {
        VStack(alignment: .leading, spacing: 10) {
            Text(t("rhythm_title")).heading(.titleLarge)
            Text(offer.longer ? t("rhythm_longer", "\(offer.days)") : t("rhythm_shorter", "\(offer.days)"))
            Button(t("rhythm_every", "\(offer.days)")) { model.setRhythm(own: offer.days, days: offer.days) }.buttonStyle(.mainWide)
            Button(t("rhythm_keep")) { model.keepRhythm() }.buttonStyle(.lineWide)
        }
        .card().padding(.top, 24)
    }
}

/// Where the days between waterings come from.
private struct WhyRhythm: View {
    let state: PlantModel.Loaded
    let model: PlantModel
    @Environment(AppModel.self) private var app

    var body: some View {
        if let suggested = state.suggested, let interval = state.interval, interval > 1 {
            let look = state.plant.look
            let own = interval != suggested.days
            let why = [
                t("rhythm_species", "\(suggested.base)"), look.light.flatMap { $0 == "bright_indirect" ? nil : label("rhythm.light", $0) },
                suggested.large.map { t($0 ? "rhythm_size_large" : "rhythm_size_small") }, own ? t("rhythm_own", "\(interval)") : nil,
            ]
            PageSection(t("rhythm_why", "\(interval)")) {
                Text(why.compactMap(\.self).joined(separator: " "))
                if own {
                    Button(t("rhythm_back", "\(suggested.days)")) { model.setRhythm(own: nil, days: suggested.days) }.buttonStyle(.line)
                } else if look.light == nil || look.potDiameterCm == nil {
                    HStack(spacing: 16) {
                        Text(t("rhythm_fill_in")).frame(maxWidth: .infinity, alignment: .leading)
                        IconButton("size", t("look_tab_size")) { app.open(.look(state.plant.id, sizeFirst: true)) }
                    }
                }
            }
        }
    }
}

/// What needs doing now, then how to care for this species in general.
private struct AdviceView: View {
    let state: PlantModel.Loaded

    var body: some View {
        if let care = state.species?.care, let advice = state.advice {
            let due = Set(Reminders.due(state.reminders, state.today).map(\.kind))
            let tasks = ReminderKind.allCases.filter { due.contains($0) || ($0 == .water && state.thirst.now) }
            // What a reminder asks for today belongs here too, or the page would say there is nothing to do.
            ForEach(tasks, id: \.self) { Todo(what: label("reminders.task", $0.rawValue)) }
            if state.tooDark { Todo(what: t("advice_too_dark")) }
            if tasks.isEmpty && !state.tooDark && advice.urgent.isEmpty { Text(t("advice_nothing_urgent")) }
            ForEach(advice.urgent, id: \.ruleId) { Todo(what: label($0.cause), how: $0.actions.map { label($0) }) }
            Text(t("advice_how_to_care")).heading(.titleLarge).padding(.top, 12)
            ForEach(advice.tips, id: \.key) { tip in Text(tip.number.map { String(format: label(tip.key), "\($0)") } ?? label(tip.key)) }
            Text("\(t("advice_general_note")) \(label("confidence", care.confidence)).").type(.bodySmall).foregroundStyle(Rjp.muted)
        } else {
            Text(t("advice_no_profile"))
        }
    }
}

/// Something that needs doing now, and how.
private struct Todo: View {
    let what: String
    var how: [String] = []

    var body: some View {
        VStack(alignment: .leading, spacing: 4) {
            Label(what, systemImage: "exclamationmark.triangle.fill").type(.title).foregroundStyle(Rjp.warning)
            ForEach(how, id: \.self) { Text($0) }
        }
        .padding(.horizontal, 16).padding(.vertical, 14)
        .frame(maxWidth: .infinity, alignment: .leading)
        .background(Rjp.surface, in: .rect(cornerRadius: Corner.small))
        .accessibilityElement(children: .combine)
    }
}

private struct RemindersView: View {
    let state: PlantModel.Loaded
    let model: PlantModel
    @Environment(AppModel.self) private var app
    @Environment(\.openURL) private var openURL
    @State private var allowed = true

    var body: some View {
        ForEach(ReminderKind.allCases, id: \.self) { kind in
            let reminder = state.reminders.first { $0.kind == kind }
            Toggle(label("reminders.kind", kind.rawValue), isOn: Binding { reminder != nil } set: { set(kind, $0) })
                .tint(Rjp.muted).frame(minHeight: 48)
            if let reminder { Interval(reminder: reminder, today: state.today) { model.setReminder(kind, $0) }.id("\(reminder.id) \(reminder.intervalDays)") }
        }
        // The user can change this in the settings and come back.
        .task(id: app.visit) { allowed = await ReminderPlanner.allowed() }
        if !state.reminders.isEmpty && !allowed {
            Text(t("notify_off")).foregroundStyle(Rjp.muted)
            Button {
                Task {
                    // Asks when that was not done yet; after that only the settings help.
                    allowed = await ReminderPlanner.ask()
                    if !allowed, let url = URL(string: UIApplication.openNotificationSettingsURLString) { openURL(url) }
                }
            } label: { ActionLabel(t("notify_turn_on"), "reminders") }
            .buttonStyle(.line)
        }
    }

    private func set(_ kind: ReminderKind, _ on: Bool) {
        guard on else { return model.deleteReminder(kind) }
        let days = kind == .water ? state.interval : Reminders.suggestInterval(kind, state.species?.care)
        model.setReminder(kind, days ?? 7)
        Task { allowed = await ReminderPlanner.ask() }
    }
}

private struct Interval: View {
    let reminder: ReminderRow
    let today: LocalDate
    let change: (Int) -> Void
    @State private var text: String
    @FocusState private var typing: Bool

    init(reminder: ReminderRow, today: LocalDate, change: @escaping (Int) -> Void) {
        (self.reminder, self.today, self.change) = (reminder, today, change)
        _text = State(initialValue: "\(reminder.intervalDays)")
    }

    private var days: Int? { Int(text).flatMap { (1...UserRepo.maxIntervalDays).contains($0) ? $0 : nil } }

    var body: some View {
        VStack(alignment: .leading, spacing: 4) {
            HStack(spacing: 8) {
                Text(t("reminders_every"))
                TextField("", text: $text).keyboardType(.numberPad).multilineTextAlignment(.center).focused($typing)
                    .fieldLook(wrong: days == nil).frame(width: 88)
                    .accessibilityLabel("\(label("reminders.kind", reminder.kind.rawValue)): \(t("reminders_every"))")
                    .onChange(of: text) { text = String(text.filter(\.isASCIIDigit).prefix(4)) }
                    // Saved when it is done, so that the page does not change under the keyboard.
                    .onChange(of: typing) { if !typing { save() } }
                Text(t("reminders_days"))
                if typing { IconButton("check", t("plants_save"), look: .main) { typing = false } }
            }
            Text(reminder.nextDueAt <= today ? t("reminders_due_now") : t("reminders_next", dayText(reminder.nextDueAt))).foregroundStyle(Rjp.muted)
        }
    }

    private func save() {
        if let days { if days != reminder.intervalDays { change(days) } } else { text = "\(reminder.intervalDays)" }
    }
}

extension Character {
    var isASCIIDigit: Bool { isASCII && isNumber }
}
