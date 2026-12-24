import RJPCore
import RJPVision
import SwiftUI

struct Candidate: Identifiable {
    let hit: SpeciesHit
    let image: SpeciesImage?
    var id: String { hit.id }
}

@Observable
final class IdentifyModel {
    private(set) var photo: CGImage?
    /// The most likely plants, best first; nil while the app is looking.
    private(set) var candidates: [Candidate]?
    /// The first candidate is probably right.
    private(set) var sure = false
    private(set) var failed = false

    var probable: Candidate? { sure ? candidates?.first : nil }
    var title: String { t(failed ? "identify_error" : candidates == nil ? "identify_busy" : probable != nil ? "identify_sure" : "identify_unsure") }

    /// Identifies the photo that was just taken or chosen.
    func look(_ data: Data?, _ app: AppModel) async {
        (photo, candidates, sure, failed) = (nil, nil, false, false)
        do {
            guard let data else { throw CoreError("no photo") }
            let (image, pixels) = try await Self.read(data)
            guard !Task.isCancelled else { return }
            photo = image
            let matches = try await app.identifier.identify(pixels)
            let (names, lang) = (matches.best.map(\.scientificName), app.lang)
            let found = try await app.plants.use { db in try db.named(names, lang).map { Candidate(hit: $0.hit, image: $0.image) } }
            guard !Task.isCancelled else { return }
            sure = matches.sure && found.first?.hit.matchedName == names.first
            candidates = found
        } catch {
            if !Task.isCancelled { failed = true }
        }
    }

    @concurrent private nonisolated static func read(_ data: Data) async throws -> (CGImage, Pixels) {
        let image = try Photo.read(data, shortSide: PlantIdentifier.photoSide)
        return (image, try Photo.pixels(image))
    }
}

/// The user's photo and the plants that look most like it.
struct IdentifyScreen: View {
    @Environment(AppModel.self) private var app
    @State private var model = IdentifyModel()
    @State private var looks = 0
    @State private var naming = false
    @State private var name = ""
    @State private var toast: Toast?

    var body: some View {
        Page(title: t("identify_photo")) {
            Stage {
                Text(model.title).heading(.headlineLarge).padding(.top, 8).announced()
                HStack(spacing: 12) {
                    Square(image: model.photo, name: t("identify_photo"))
                    if let probable = model.probable { Thumbnail(candidate: probable, name: t("photo_alt", probable.hit.primaryName)) } else { Color.clear.frame(height: 1) }
                }
                .padding(.top, 16).padding(.bottom, 20)
                if let probable = model.probable {
                    Text(probable.hit.primaryName.hyphenated).heading(.name(probable.hit.primaryName)).accessibilityLabel(probable.hit.primaryName)
                    Text(probable.hit.scientificName).padding(.top, 14)
                    Button(t("identify_open")) { app.open(.species(probable.hit.id)) }.buttonStyle(.mainWide).padding(.top, 18).padding(.bottom, 24)
                }
            }
            VStack(alignment: .leading, spacing: 0) {
                if let candidates = model.candidates {
                    if model.probable != nil {
                        PageSection(t("identify_others")) { ForEach(candidates.dropFirst()) { option($0) } }
                    } else {
                        VStack(spacing: 8) { ForEach(candidates) { option($0) } }.padding(.top, 20)
                    }
                    PageSection(t("identify_none")) {
                        another
                        Flow {
                            Button { search() } label: { ActionLabel(t("identify_search"), "guide") }.buttonStyle(.line)
                            Button { naming = true } label: { ActionLabel(t("identify_own"), "name") }.buttonStyle(.line)
                        }
                    }
                    Credits(candidates: candidates)
                } else if model.failed {
                    another.padding(.top, 20)
                }
            }
            .column().padding(.bottom, 40)
        }
        .toast($toast)
        .task(id: looks) {
            // Coming back from a plant leaves the answer as it was.
            if model.candidates == nil || model.photo == nil { await model.look(app.photo, app) }
        }
        .alert(t("plants_nickname"), isPresented: $naming) {
            TextField(t("plants_nickname"), text: $name)
            Button(t("plants_cancel"), role: .cancel) {}
            Button(t("plants_save")) { add() }.disabled(name.isBlank)
        }
    }

    private var another: some View {
        PhotoButtons { photo in
            app.photo = photo
            model = IdentifyModel()
            looks += 1
        }
    }

    private func search() {
        app.tab = .guide
        app.guidePath = []
    }

    /// Adds a plant that is not in the guide.
    private func add() {
        Task {
            do { try await app.addPlant(nil, nickname: name) } catch { toast = Toast(text: t("plants_action_failed")) }
        }
    }

    private func option(_ candidate: Candidate) -> some View {
        Button { app.open(.species(candidate.hit.id)) } label: {
            HStack(spacing: 14) {
                // The name next to it says what this is.
                Thumbnail(candidate: candidate, name: nil).frame(width: 96)
                VStack(alignment: .leading, spacing: 0) {
                    Text(candidate.hit.primaryName.hyphenated).type(.title)
                    Text(candidate.hit.scientificName).type(.bodyMedium).foregroundStyle(Rjp.muted)
                }
                .multilineTextAlignment(.leading).frame(maxWidth: .infinity, alignment: .leading)
            }
            .padding(10).background(Rjp.surface, in: .rect(cornerRadius: Corner.large))
        }
        .buttonStyle(.press).accessibilityElement(children: .ignore)
        .accessibilityLabel("\(candidate.hit.primaryName), \(candidate.hit.scientificName)").accessibilityAddTraits(.isButton)
    }
}

/// Who took the photos of the candidates, and under which licence.
private struct Credits: View {
    let candidates: [Candidate]
    @State private var open = false

    var body: some View {
        let shown = candidates.filter { $0.image != nil }
        if !shown.isEmpty {
            Disclosure(t("identify_credits"), open: $open).padding(.top, 20)
            if open {
                ForEach(shown) { candidate in
                    if let image = candidate.image, let url = URL(string: image.sourceUrl), url.scheme == "https" {
                        Link(destination: url) {
                            Text("\(candidate.hit.primaryName): \(image.attribution), \(image.licence)").underline().type(.bodyMedium).multilineTextAlignment(.leading).padding(.vertical, 8)
                        }
                    }
                }
            }
        }
    }
}

/// A square photo, or an empty square until it is there.
private struct Square: View {
    let image: CGImage?
    let name: String?

    var body: some View {
        Rjp.floor.aspectRatio(1, contentMode: .fit)
            .overlay { if let image { Image(decorative: image, scale: 1).resizable().scaledToFill() } }
            .clipShape(.rect(cornerRadius: Corner.medium))
            .accessibilityElement().accessibilityLabel(name ?? "").accessibilityAddTraits(.isImage)
            .accessibilityHidden(image == nil || name == nil)
    }
}

/// The small photo of a plant that comes with the app.
private struct Thumbnail: View {
    let candidate: Candidate
    let name: String?
    @State private var image: CGImage?

    var body: some View {
        Square(image: image, name: name).task(id: candidate.id) {
            guard let file = candidate.image?.thumb.split(separator: "/").last else { return }
            image = await Self.read(Bundled.folder("plant-photos").appending(path: String(file)))
        }
    }

    @concurrent private nonisolated static func read(_ file: URL) async -> CGImage? { (try? Data(contentsOf: file)).flatMap { try? Photo.read($0, longSide: 640) } }
}
