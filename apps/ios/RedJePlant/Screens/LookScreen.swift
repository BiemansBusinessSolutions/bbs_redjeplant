import RJPCore
import RJPVision
import SwiftUI

/// The pot, the size, the photo and the drawing of one plant. Every choice is saved at once.
@Observable
final class LookModel {
    enum State { case loading, notFound, failed, loaded }

    private(set) var state = State.loading
    private(set) var plant: PlantRow?
    private(set) var species: Species?
    private(set) var look = PlantLook()
    private(set) var recipes: Recipes?
    private(set) var photoId: String?
    /// Its photo, with which part of it is the plant.
    private(set) var picture: Picture?
    /// The app is looking for the plant in the photo, or for the part that was tapped.
    private(set) var cutting = false
    /// No plant was found in the photo.
    private(set) var noPlant = false
    /// The cut-outs before the last taps.
    private(set) var before: [Data] = []
    /// The photo that was just deleted, until another one comes in its place.
    private(set) var removed: Picture?
    /// The new photo could not be read.
    private(set) var badPhoto = false
    /// The last change could not be saved.
    private(set) var unsaved = false
    /// The name and the place were saved.
    private(set) var renamed = false
    /// To find another drawing by the name of its plant.
    var query = ""
    private(set) var hits: [SpeciesHit] = []
    /// To find the species that this plant is after all.
    var speciesQuery = ""
    private(set) var speciesHits: [SpeciesHit] = []
    /// The plant when this screen opened, to go back to its species.
    private(set) var was: (plant: PlantRow, species: Species?, reminders: [ReminderRow])?

    @ObservationIgnored private let id: String
    @ObservationIgnored private let app: AppModel
    /// What the model remembers of the photo on this screen.
    @ObservationIgnored private var seen: PlantCutter.Seen?
    /// Changes to the look and to the photo come one after the other.
    @ObservationIgnored private var last: Task<Void, Never>?

    init(_ id: String, _ app: AppModel) { (self.id, self.app) = (id, app) }

    var name: String { plant?.nickname ?? species?.primaryName ?? t("plants_unknown_species") }

    func load() async {
        do {
            let (id, lang) = (id, app.lang)
            let (plant, picture, reminders) = try await app.users.read { repo in
                let plant = try repo.plant(id: id)
                return (plant, try plant?.photoId.flatMap(repo.photo), try repo.listReminders(id))
            }
            guard let plant else {
                state = .notFound
                return
            }
            species = try? await app.plants.use { db in try plant.speciesId.flatMap { try db.species($0, lang) } }
            was = (plant, species, reminders)
            recipes = await app.drawings.readRecipes()
            (self.plant, look, photoId, self.picture) = (plant, plant.look, plant.photoId, picture)
            state = .loaded
        } catch {
            state = .failed
        }
    }

    func search() async {
        let (query, lang) = (query.trimmed, app.lang)
        if !query.isEmpty { try? await Task.sleep(for: .milliseconds(120)) }
        guard !Task.isCancelled else { return }
        let front = await app.drawings.readRecipes().frontRow
        let found = try? await app.plants.use { db in
            if !query.isEmpty { return Array(try db.search(query, lang).prefix(30)) }
            return Array(try db.browse(lang).enumerated().sorted { a, b in
                (front.firstIndex(of: a.element.scientificName) ?? front.count, a.offset) < (front.firstIndex(of: b.element.scientificName) ?? front.count, b.offset)
            }.map(\.element).prefix(30))
        }
        if !Task.isCancelled { hits = found ?? [] }
    }

    /// Another species is a rare correction, so its list waits for a name.
    func searchSpecies() async {
        let (query, lang) = (speciesQuery.trimmed, app.lang)
        guard !query.isEmpty else {
            speciesHits = []
            return
        }
        try? await Task.sleep(for: .milliseconds(120))
        guard !Task.isCancelled else { return }
        let found = try? await app.plants.use { db in Array(try db.search(query, lang).prefix(30)) }
        if !Task.isCancelled { speciesHits = found ?? [] }
    }

    /// Another species for this plant, or the one it had when this screen opened. Everything that was logged stays.
    func setSpecies(_ speciesId: String?) {
        run { [self] in
            guard let was, speciesId != plant?.speciesId else { return }
            let lang = app.lang
            let new = try await app.plants.use { db in try speciesId.flatMap { try db.species($0, lang) } }
            let back = speciesId == was.plant.speciesId
            let drawing = back ? was.plant.look.drawing : nil
            let intervals = back
                ? Dictionary(uniqueKeysWithValues: was.reminders.map { ($0.kind, $0.intervalDays) })
                : Reminders.afterSpecies(was.plant, was: was.species?.care, was.reminders, now: new?.care, look: look)
            let since: String?? = back ? .some(was.plant.rhythmSince) : .none
            plant?.speciesId = speciesId
            (species, look.drawing) = (new, drawing)
            try await app.users.write { [id] in try $0.setSpecies(id, speciesId, drawing: drawing, intervals: intervals, rhythmSince: since) }
        }
    }

    /// Shows a change at once; `save` is false while a slider is still moving.
    func change(save: Bool = true, _ patch: (inout PlantLook) -> Void) {
        patch(&look)
        guard save else { return }
        run { [id, look, app] in try await app.users.write { try $0.setLook(id, look) } }
    }

    private func run(_ action: @escaping () async throws -> Void) {
        last = Task { [last] in
            await last?.value
            do {
                try await action()
                unsaved = false
            } catch {
                unsaved = true
            }
        }
    }

    func rename(_ nickname: String, _ location: String) {
        run { [self] in
            plant = try await app.users.write { [id] in
                try $0.updatePlant(id, nickname: nickname, location: location)
                return try $0.plant(id: id)
            }
            renamed = true
        }
    }

    private func photoChange(_ action: @escaping () async throws -> Void) {
        badPhoto = false
        run(action)
    }

    /// Keeps the photo that was just taken or chosen.
    func use(_ photo: Data) {
        photoChange { [self] in
            guard let picture = await Self.picture(photo) else {
                badPhoto = true
                return
            }
            try await store(picture)
            try await cut()
        }
    }

    @concurrent private nonisolated static func picture(_ photo: Data) async -> Picture? { try? Photo.picture(photo) }

    /// Deletes the photo; `restorePhoto` brings it back as long as this screen is open.
    func removePhoto() {
        photoChange { [self] in
            guard let picture, photoId != nil else { return }
            try await app.users.write { [id] in try $0.removePhoto(id) }
            (removed, self.picture, photoId, noPlant, before, look.shownAs) = (picture, nil, nil, false, [], nil)
        }
    }

    func restorePhoto() { photoChange { [self] in if let removed { try await store(removed) } } }

    private func store(_ new: Picture) async throws {
        photoId = try await app.users.write { [id] in try $0.setPhoto(id, new) }
        (seen, removed, picture, noPlant, before) = (nil, nil, new, false, [])
        look.shownAs = new.cutout != nil ? PlantLook.cutout : PlantLook.framed
    }

    /// Shows the plant without its background.
    func showCutout() {
        if picture?.cutout != nil { change { $0.shownAs = PlantLook.cutout } } else { photoChange { [self] in try await cut() } }
    }

    /// Adds what was tapped to the cut-out, or takes it away; at fractions of the photo's width and height.
    func tap(_ x: Double, _ y: Double) {
        guard !cutting else { return }
        photoChange { [self] in
            guard let cutout = picture?.cutout, let next = try await looking({ try await $0.tap($1, cutout, x: x, y: y) }) else { return }
            // Taking everything away would leave nothing to show.
            guard next != cutout, next.contains(where: { $0 != 0 }) else { return }
            try await keep(next)
            before.append(cutout)
        }
    }

    func undoTap() {
        photoChange { [self] in
            guard let last = before.last else { return }
            try await keep(last)
            before.removeLast()
        }
    }

    private func cut() async throws {
        // The photo in its frame is there whatever happens here.
        if let cutout = try? await looking({ try await $0.cut($1) }) { try await keep(cutout) } else { noPlant = true }
    }

    private func looking(_ action: (PlantCutter, PlantCutter.Seen) async throws -> Data?) async throws -> Data? {
        guard let picture else { return nil }
        (cutting, noPlant) = (true, false)
        defer { cutting = false }
        if seen == nil { seen = try await app.cutter.look(jpeg: picture.jpeg) }
        guard let seen else { return nil }
        return try await action(app.cutter, seen)
    }

    private func keep(_ cutout: Data) async throws {
        guard let photoId else { return }
        try await app.users.write { [id] in try $0.setCutout(id, photoId: photoId, cutout) }
        picture?.cutout = cutout
        look.shownAs = PlantLook.cutout
        app.ownPhotos.changed()
    }
}

private enum LookTab: String, CaseIterable { case pot, size, photo, drawing, name }

private let colours = ["orange", "blue", "white", "yellow", "pink", "green", "lilac", "sky", "terracotta", "cream"]
private let widths = [nil, 9, 12, 15, 17, 21, 25, 30]
private let lights = [nil, "full_sun", "bright_indirect", "partial_shade", "shade"]

/// The plant stays in view and shows every choice.
struct LookScreen: View {
    let id: String
    let sizeFirst: Bool
    @Environment(AppModel.self) private var app
    @State private var model: LookModel?

    var body: some View {
        Group {
            switch model?.state {
            case nil, .loading: Color.clear.pageGround("")
            case .notFound: Notice(t("plants_not_found"))
            case .failed: Notice(t("userdb_error"))
            case .loaded: if let model, let plant = model.plant, let recipes = model.recipes { LookPage(model: model, plant: plant, recipes: recipes, tab: sizeFirst ? .size : .pot) }
            }
        }
        .task {
            guard model == nil else { return }
            let model = LookModel(id, app)
            self.model = model
            await model.load()
        }
    }
}

private struct LookPage: View {
    @Bindable var model: LookModel
    let plant: PlantRow
    let recipes: Recipes
    @State var tab: LookTab

    var body: some View {
        GeometryReader { screen in
            VStack(spacing: 0) {
                Stage(floorHeight: 56) {
                    // The other tabs are about the drawing, so they show it, also when a photo stands on the shelf.
                    MyPlant(id: plant.id, species: model.species?.scientificName ?? "", look: shown, photoId: model.photoId)
                        .frame(width: min(screen.size.width * 0.5, screen.size.height * 0.28))
                        .frame(maxWidth: .infinity).padding(.bottom, 8)
                        .accessibilityElement().accessibilityLabel(model.name).accessibilityAddTraits(.isImage)
                }
                ScrollView {
                    VStack(alignment: .leading, spacing: 0) {
                        tabs
                        if model.unsaved { Text(t("plants_action_failed")).padding(.top, 16).announced() }
                        switch tab {
                        case .pot: pot
                        case .size: SizeTab(model: model)
                        case .photo: PhotoTab(model: model, plant: plant)
                        case .drawing: DrawingTab(model: model)
                        case .name:
                            NameTab(model: model, plant: plant)
                            SpeciesChoice(model: model, plant: plant)
                        }
                    }
                    .column().padding(.top, 16).padding(.bottom, 40)
                }
                .scrollDismissesKeyboard(.interactively)
                .swinging()
            }
        }
        .pageGround(model.name)
    }

    private var shown: PlantLook {
        var look = model.look
        if tab != .photo { look.shownAs = nil }
        return look
    }

    private var tabs: some View {
        HStack(spacing: 4) {
            ForEach(LookTab.allCases, id: \.self) { each in
                let on = each == tab
                Button { tab = each } label: {
                    ActionIcon(each.rawValue)
                        .frame(maxWidth: .infinity, minHeight: 48)
                        .foregroundStyle(on ? Rjp.ground : Rjp.text)
                        .background(on ? Rjp.text : .clear, in: .rect(cornerRadius: Corner.small))
                }
                .buttonStyle(.press).accessibilityLabel(label("look.tab", each.rawValue)).accessibilityShowsLargeContentViewer { Text(label("look.tab", each.rawValue)) }
                .accessibilityAddTraits(on ? .isSelected : []).accessibilityIdentifier("tab-\(each.rawValue)")
            }
        }
        .fixedSize(horizontal: false, vertical: true)
        .padding(4).background(Rjp.surface, in: .rect(cornerRadius: Corner.medium))
        .accessibilityElement(children: .contain).accessibilityAddTraits(.isTabBar)
    }

    @ViewBuilder private var pot: some View {
        // At its usual size: these pictures are about the colour, the shape and what stands on it.
        let pot = recipes.pot(plant.id, PlantLook(potColour: model.look.potColour, potShape: model.look.potShape, potDecoration: model.look.potDecoration, potDecorationColour: model.look.potDecorationColour))
        Choices(t("look_colour")) {
            ForEach(colours, id: \.self) { name in
                if let colour = recipes.potColours[name] { swatch(name, colour, pot.colour == colour) { $0.potColour = name } }
            }
        }
        Choices(t("look_shape")) {
            ForEach(Array(recipes.potShapes.enumerated()), id: \.element) { i, name in
                potChoice(label("look.shape", name), pot.shape == i, Pot(pot.colour, i)) { $0.potShape = name }
            }
        }
        Choices(t("look_decoration")) {
            ForEach([nil] + recipes.potDecorations, id: \.self) { name in
                potChoice(label("look.decoration", name ?? "none"), pot.decoration == name, Pot(pot.colour, pot.shape, decoration: name, decorationColour: pot.decorationColour)) { $0.potDecoration = name }
            }
        }
        if pot.decoration != nil {
            let now = decorationColour(pot.colour, pot.decorationColour)
            Choices(t("look_decoration_colour")) {
                ForEach(colours, id: \.self) { name in
                    // Not the colour of the pot itself: it would not show.
                    if let colour = recipes.potColours[name], colour != pot.colour { swatch(name, colour, now == colour) { $0.potDecorationColour = name } }
                }
            }
        }
    }

    private func swatch(_ name: String, _ colour: String, _ on: Bool, _ choose: @escaping (inout PlantLook) -> Void) -> some View {
        Button { model.change(choose) } label: {
            Circle().fill(Color(svg: colour))
                .overlay { if !on { Circle().strokeBorder(Rjp.muted, lineWidth: 2) } }
                .padding(on ? 6 : 3)
                .overlay { if on { Circle().strokeBorder(Rjp.text, lineWidth: 3) } }
                .frame(width: 54, height: 54)
        }
        .buttonStyle(.press).choice(label("look.colour", name), on)
    }

    private func potChoice(_ name: String, _ on: Bool, _ pot: Pot, _ choose: @escaping (inout PlantLook) -> Void) -> some View {
        Button { model.change(choose) } label: {
            EmptyPot(pot: pot).frame(width: 60).frame(width: 78, height: 70).background(Rjp.floor, in: .rect(cornerRadius: Corner.medium)).chosen(on)
        }
        .buttonStyle(.press).choice(name, on)
    }
}

private extension Color {
    init(svg text: String) {
        if case .rgb(let r, let g, let b, let a)? = try? Svg.colour(text) { self.init(.sRGB, red: r, green: g, blue: b, opacity: a) } else { self = .clear }
    }
}

private extension View {
    /// The line around what is chosen.
    func chosen(_ on: Bool) -> some View { overlay { RoundedRectangle(cornerRadius: Corner.medium).strokeBorder(on ? Rjp.text : .clear, lineWidth: 3) } }

    /// How VoiceOver reads one of a few pictures to choose from.
    func choice(_ name: String, _ on: Bool) -> some View {
        accessibilityElement(children: .ignore).accessibilityLabel(name).accessibilityAddTraits(on ? [.isButton, .isSelected] : .isButton)
    }
}

/// Choices of which one is on, under their heading.
private struct Choices<Content: View>: View {
    let title: String
    @ViewBuilder let content: Content
    init(_ title: String, @ViewBuilder content: () -> Content) { (self.title, self.content) = (title, content()) }

    var body: some View {
        Text(title).heading(.titleLarge).padding(.top, 28).padding(.bottom, 12)
        Flow(spacing: 10) { content }
    }
}

private struct SizeTab: View {
    let model: LookModel
    @State private var height = 40.0

    var body: some View {
        let look = model.look
        let value = look.heightCm.map { t("look_cm", "\($0)") } ?? t("look_not_set")
        // The slider itself says both to VoiceOver.
        HStack(alignment: .lastTextBaseline, spacing: 12) {
            Text(t("look_height")).type(.titleLarge).frame(maxWidth: .infinity, alignment: .leading)
            Text(value).type(.title)
        }
        .padding(.top, 28).accessibilityHidden(true)
        Slider(value: $height, in: 5...250, step: 5) { moving in if !moving { model.change { _ in } } }
            .tint(Rjp.text).frame(minHeight: 48)
            .accessibilityLabel(t("look_height")).accessibilityValue(value)
            .onAppear { height = Double(look.heightCm ?? 40) }
            // VoiceOver moves the slider without the editing that a finger does, so save then too.
            .onChange(of: height) { _, cm in if Int(cm) != look.heightCm ?? 40 { model.change(save: UIAccessibility.isVoiceOverRunning) { $0.heightCm = Int(cm) } } }
        Text(t("look_height_hint")).foregroundStyle(Rjp.muted)
        if look.heightCm != nil {
            IconButton("reset", t("look_clear_height")) {
                model.change { $0.heightCm = nil }
                height = 40
            }
            .padding(.top, 8)
        }
        Choices(t("look_width")) {
            ForEach(widths, id: \.self) { cm in
                Chip(text: cm.map { t("look_cm", "\($0)") } ?? t("look_width_unknown"), on: look.potDiameterCm == cm) { model.change { $0.potDiameterCm = cm } }
            }
        }
        Choices(t("look_light")) {
            ForEach(lights, id: \.self) { light in
                Chip(text: label("look.light", light ?? "unknown"), on: look.light == light) { model.change { $0.light = light } }
            }
        }
    }
}

private struct PhotoTab: View {
    let model: LookModel
    let plant: PlantRow

    var body: some View {
        if let photoId = model.photoId {
            let shownAs = model.look.shownAs
            let (framed, cutout) = (shownAs == PlantLook.framed, shownAs == PlantLook.cutout)
            Choices(t("look_shown")) {
                shown(t("look_shown_cutout"), cutout) { model.showCutout() } picture: {
                    if model.picture?.cutout != nil { CutoutPlant(photoId: photoId) } else {
                        Color.clear.aspectRatio(3 / 4, contentMode: .fit).overlay { Image(systemName: "scissors").font(.system(size: 34, weight: .semibold)) }
                    }
                }
                shown(t("look_shown_framed"), framed) { model.change { $0.shownAs = PlantLook.framed } } picture: { Framed(photoId: photoId) }
                shown(t("look_shown_drawing"), !framed && !cutout) { model.change { $0.shownAs = nil } } picture: {
                    Plant(species: model.species?.scientificName ?? "", seed: plant.id, look: model.look)
                }
            }
            // Its own line, so that nothing jumps with every tap.
            Text(model.cutting ? t("look_cutting") : model.noPlant ? t("look_cutout_none") : " ").padding(.top, 8).announced()
            if cutout, let picture = model.picture, picture.cutout != nil {
                Text(t("look_cutout_fix")).heading(.titleLarge).padding(.top, 12)
                Text(t("look_cutout_hint")).foregroundStyle(Rjp.muted).padding(.top, 4).padding(.bottom, 12)
                CutoutPhoto(picture: picture) { model.tap($0, $1) }
                if !model.before.isEmpty { IconButton("undo", t("look_cutout_undo")) { model.undoTap() }.padding(.top, 8) }
            }
        }
        Text(t(model.photoId == nil ? "look_photo" : "look_photo_other")).heading(.titleLarge).padding(.top, 28).padding(.bottom, 12)
        HStack(alignment: .top, spacing: 8) {
            PhotoButtons { model.use($0) }
            if model.photoId != nil {
                IconButton("remove", t("look_photo_remove")) { model.removePhoto() }
            } else if model.removed != nil {
                IconButton("undo", t("look_photo_undo")) { model.restorePhoto() }
            }
        }
        if model.badPhoto { Text(t("identify_error")).padding(.top, 12).announced() }
    }

    private func shown(_ name: String, _ on: Bool, choose: @escaping () -> Void, @ViewBuilder picture: () -> some View) -> some View {
        Button(action: choose) {
            VStack(spacing: 6) {
                picture().padding(12).frame(maxWidth: .infinity).background(Rjp.floor, in: .rect(cornerRadius: Corner.medium)).chosen(on)
                Text(name.hyphenated).type(.label).multilineTextAlignment(.center)
            }
            .frame(width: 104)
        }
        .buttonStyle(.press).choice(name, on)
    }
}

/// Typed, so saved with a button.
private struct NameTab: View {
    let model: LookModel
    let plant: PlantRow
    @State private var name: String
    @State private var place: String

    init(model: LookModel, plant: PlantRow) {
        (self.model, self.plant) = (model, plant)
        _name = State(initialValue: plant.nickname ?? "")
        _place = State(initialValue: plant.location ?? "")
    }

    var body: some View {
        VStack(alignment: .leading, spacing: 12) {
            Field(name: t("plants_nickname"), text: $name)
            Field(name: t("plants_location"), text: $place)
            HStack(spacing: 14) {
                IconButton("check", t("plants_save"), look: .main) { model.rename(name, place) }
                if model.renamed && name.trimmed == plant.nickname ?? "" && place.trimmed == plant.location ?? "" { Text(t("plants_saved")).announced() }
            }
        }
        .padding(.top, 28)
    }
}

/// The wrong plant was chosen: another one, for the same care log.
private struct SpeciesChoice: View {
    @Bindable var model: LookModel
    let plant: PlantRow

    var body: some View {
        Text(t("look_species")).heading(.titleLarge).padding(.top, 44)
        Text(t("look_species_now", model.species?.primaryName ?? t("plants_unknown_species"))).padding(.top, 6).announced()
        Text(t("look_species_keep")).foregroundStyle(Rjp.muted).padding(.top, 4).padding(.bottom, 10)
        // In one row, so that the plants below stay where they are when the button comes.
        HStack(spacing: 10) {
            TextField("", text: $model.speciesQuery, prompt: Text(t("look_drawing_search")).foregroundStyle(Rjp.muted))
                .autocorrectionDisabled().textInputAutocapitalization(.never).submitLabel(.search)
                .fieldLook().accessibilityLabel(t("look_species")).accessibilityIdentifier("species-search")
                .task(id: model.speciesQuery) { await model.searchSpecies() }
            if let was = model.was, was.plant.speciesId != plant.speciesId {
                IconButton("undo", t("look_species_undo", was.species?.primaryName ?? t("plants_unknown_species"))) { model.setSpecies(was.plant.speciesId) }
            }
        }
        Results(query: model.speciesQuery, hits: model.speciesHits, chosen: model.species?.scientificName) { model.setSpecies($0.id) }
    }
}

private struct DrawingTab: View {
    @Bindable var model: LookModel

    var body: some View {
        Text(t("look_drawing")).heading(.titleLarge).padding(.top, 28).padding(.bottom, 10)
        TextField("", text: $model.query, prompt: Text(t("look_drawing_search")).foregroundStyle(Rjp.muted))
            .autocorrectionDisabled().textInputAutocapitalization(.never).submitLabel(.search)
            .fieldLook().accessibilityLabel(t("look_drawing"))
            .task(id: model.query) { await model.search() }
        if model.look.drawing != nil { IconButton("reset", t("look_drawing_reset")) { model.change { $0.drawing = nil } }.padding(.top, 10) }
        Results(query: model.query, hits: model.hits, chosen: model.look.drawing ?? model.species?.scientificName) { hit in model.change { $0.drawing = hit.scientificName } }
    }
}

/// Plants to choose from, with the chosen one marked.
private struct Results: View {
    let query: String
    let hits: [SpeciesHit]
    let chosen: String?
    let choose: (SpeciesHit) -> Void

    var body: some View {
        if hits.isEmpty && !query.isBlank { Text(t("search_none", query.trimmed)).foregroundStyle(Rjp.muted).padding(.top, 16) }
        LazyVGrid(columns: Array(repeating: GridItem(.flexible(), spacing: 8, alignment: .top), count: 3), spacing: 8) {
            ForEach(hits) { hit in
                let on = hit.scientificName == chosen
                Button { choose(hit) } label: {
                    VStack(spacing: 8) {
                        Plant(species: hit.scientificName)
                        Text(hit.primaryName.hyphenated).type(.bodyMedium).multilineTextAlignment(.center)
                    }
                    .padding(.horizontal, 8).padding(.vertical, 12).frame(maxWidth: .infinity).chosen(on)
                }
                .buttonStyle(.press).choice(hit.primaryName, on)
            }
        }
        .padding(.top, 12)
    }
}
