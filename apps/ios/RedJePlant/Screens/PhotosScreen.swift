import RJPCore
import RJPVision
import SwiftUI

/// The photos of one plant, best liked first. The order is made when the screen opens and stays while people vote.
struct PhotosScreen: View {
    let id: String
    @Environment(AppModel.self) private var app
    @State private var species: Species?
    @State private var photos: [SpeciesImage] = []
    @State private var missing = false
    @State private var votes: [String: Int] = [:]
    @State private var large: SpeciesImage?
    @State private var toast: Toast?
    @State private var width: CGFloat = 350

    var body: some View {
        Group {
            if let species { content(species) } else if missing { Notice(t("species_not_found")) } else { Color.clear.pageGround("") }
        }
        .toast($toast)
        .task {
            guard species == nil else { return }
            let (id, lang, store) = (id, app.lang, app.photoVotes)
            async let scores = store.scores(id)
            votes = await store.votes()
            guard let found = try? await app.plants.use({ db in try db.species(id, lang) }) else {
                missing = true
                return
            }
            photos = PhotoVotes.order(found.images, by: await scores)
            species = found
        }
    }

    private func content(_ species: Species) -> some View {
        Page(title: species.primaryName) {
            VStack(alignment: .leading, spacing: 14) {
                Text(species.primaryName.hyphenated).heading(.name(species.primaryName)).accessibilityLabel(species.primaryName)
                HStack(alignment: .top, spacing: 12) {
                    let columns = PhotoVotes.columns(photos, columnsFor(width))
                    ForEach(columns.indices, id: \.self) { i in
                        LazyVStack(spacing: 10) { ForEach(columns[i], id: \.id) { tile($0, species.primaryName) } }.frame(maxWidth: .infinity)
                    }
                }
                .onGeometryChange(for: CGFloat.self) { $0.size.width } action: { width = $0 }
            }
            .column().padding(.bottom, 32)
        }
        .fullScreenCover(item: $large) { photo in
            VStack(spacing: 8) {
                Button { large = nil } label: { ActionIcon("close", size: 24).frame(width: 48, height: 48) }
                    .buttonStyle(.press).accessibilityLabel(t("photo_close")).accessibilityIdentifier("close")
                    .frame(maxWidth: .infinity, alignment: .trailing)
                GuidePhoto(path: photo.url, name: t("photo_alt", species.primaryName)).scaledToFit().frame(maxWidth: .infinity, maxHeight: .infinity)
                HStack(spacing: 8) {
                    Credit(photo: photo, by: photo.author.map { t("photo_credit", $0) } ?? t("photo_credit_anonymous"))
                    thumbs(photo)
                }
                .padding(.horizontal, gutter)
            }
            .foregroundStyle(.white).tint(.white)
            .background(Color.black.ignoresSafeArea())
        }
    }

    private func tile(_ photo: SpeciesImage, _ name: String) -> some View {
        VStack(spacing: 0) {
            Button { large = photo } label: {
                // The thumbnail of the reference photo is cut square.
                Rjp.stage.aspectRatio(CGFloat(photo.width) / CGFloat(photo.height), contentMode: .fit)
                    .overlay { GuidePhoto(path: photo.thumb.hasPrefix("/data/plant-images/") ? photo.url : photo.thumb, name: nil).scaledToFill() }
                    .clipShape(.rect(cornerRadius: Corner.small))
            }
            .buttonStyle(.press).accessibilityLabel(t("photo_alt", name)).accessibilityHint(t("photo_enlarge")).accessibilityIdentifier("photo")
            HStack(spacing: 2) {
                Credit(photo: photo, by: photo.author ?? "iNaturalist")
                thumbs(photo)
            }
            .foregroundStyle(Rjp.muted).tint(Rjp.muted)
        }
    }

    /// Small and grey: they are there for who wants them.
    @ViewBuilder private func thumbs(_ photo: SpeciesImage) -> some View {
        if photos.count > 1 {
            HStack(spacing: 0) {
                thumb(photo, 1, "like", t("gallery_like"))
                thumb(photo, -1, "dislike", t("gallery_dislike"))
            }
        }
    }

    private func thumb(_ photo: SpeciesImage, _ vote: Int, _ icon: String, _ name: String) -> some View {
        let chosen = votes[photo.id] == vote
        return Button { press(photo.id, vote) } label: {
            ActionIcon(icon, size: 17)
                .foregroundStyle(chosen ? AnyShapeStyle(Rjp.onAccent) : AnyShapeStyle(.foreground))
                .frame(width: 28, height: 28).background(chosen ? Rjp.accent : .clear, in: .rect(cornerRadius: 8))
                .frame(minWidth: 36, minHeight: 44)
        }
        .buttonStyle(.press).accessibilityLabel(name).accessibilityAddTraits(chosen ? .isSelected : []).accessibilityIdentifier(icon)
    }

    /// Pressing the same thumb again takes the vote back.
    private func press(_ photo: String, _ vote: Int) {
        let before = votes[photo] ?? 0
        let now = before == vote ? 0 : vote
        votes[photo] = now
        Task {
            do { try await app.photoVotes.vote(photo, now) } catch {
                votes[photo] = before
                toast = Toast(text: t("plants_action_failed"))
            }
        }
    }
}

/// A photo of the site; nothing until it is there.
private struct GuidePhoto: View {
    let path: String
    let name: String?
    @Environment(AppModel.self) private var app
    @State private var image: CGImage?

    var body: some View {
        Group {
            if let image { Image(decorative: image, scale: 1).resizable() } else { Color.clear }
        }
        .accessibilityElement().accessibilityLabel(name ?? "").accessibilityAddTraits(.isImage).accessibilityHidden(name == nil)
        .task(id: path) {
            guard let data = await app.guidePhotos.load(path) else { return }
            image = await Self.read(data)
        }
    }

    @concurrent private nonisolated static func read(_ data: Data) async -> CGImage? { try? Photo.read(data, longSide: 1024) }
}

/// Who made the photo and its licence, which the licences ask for.
private struct Credit: View {
    let photo: SpeciesImage
    let by: String

    var body: some View {
        Text(text).type(TypeStyle(size: 12, line: 15)).multilineTextAlignment(.leading).frame(maxWidth: .infinity, alignment: .leading)
    }

    private var text: AttributedString {
        func link(_ words: String, _ url: String?) -> AttributedString {
            var part = AttributedString(words)
            if let url = url.flatMap(URL.init(string:)) { (part.link, part.underlineStyle) = (url, .single) }
            return part
        }
        return link(by, photo.sourceUrl) + AttributedString(" · ") + link(photo.licenceName, photo.licenceUrl)
    }
}
