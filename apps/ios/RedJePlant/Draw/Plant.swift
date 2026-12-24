import RJPCore
import SwiftUI
import Synchronization

// The size of a drawing in its own units, and the room around it: wide leaves reach over the edge.
private nonisolated let wide: CGFloat = 300
private nonisolated let high: CGFloat = 400
private nonisolated let around: CGFloat = 60

/// The drawings of all plants, made in code.
@Observable
final class PlantDrawings: Sendable {
    /// What decides how a drawing looks.
    nonisolated struct Kind: Hashable, Sendable {
        var species: String
        var seed: String
        var look = PlantLook()
        var symptom: DrawnSymptom?
    }

    private nonisolated final class Key: NSObject, Sendable {
        let kind: Kind, droop: Int, width: Int, dark: Bool
        init(_ kind: Kind, _ droop: Double, _ width: Int, _ dark: Bool) {
            (self.kind, self.droop, self.width, self.dark) = (kind, Int((droop * 100).rounded()), width, dark)
        }
        override var hash: Int {
            var hasher = Hasher()
            hasher.combine(kind)
            hasher.combine(droop)
            hasher.combine(width)
            hasher.combine(dark)
            return hasher.finalize()
        }
        override func isEqual(_ other: Any?) -> Bool {
            guard let other = other as? Key else { return false }
            return other.kind == kind && other.droop == droop && other.width == width && other.dark == dark
        }
    }

    private nonisolated let loaded = Mutex<Recipes?>(nil)
    /// The last drawings, so that scrolling back or returning to a screen shows them at once. NSCache is thread-safe.
    private nonisolated(unsafe) let images = NSCache<Key, CGImage>()

    init() { images.totalCostLimit = 48 * 1024 * 1024 }

    /// The recipes of the drawings, read once.
    nonisolated var recipes: Recipes {
        loaded.withLock { known in
            if let known { return known }
            guard let read = try? Recipes(json: Bundled.data("design/recipes.json")) else { fatalError("recipes.json is broken") }
            known = read
            return read
        }
    }

    @concurrent nonisolated func readRecipes() async -> Recipes { recipes }

    nonisolated func ready(_ kind: Kind, droop: Double, width: Int, dark: Bool) -> CGImage? { images.object(forKey: Key(kind, droop, width, dark)) }

    @concurrent nonisolated func draw(_ kind: Kind, droop: Double, width: Int, dark: Bool, ink: CGColor) async -> CGImage? {
        let key = Key(kind, droop, width, dark)
        if let image = images.object(forKey: key) { return image }
        let scale = CGFloat(width) / wide
        guard let context = SvgRenderer.canvas(width: Int(((wide + 2 * around) * scale).rounded()), height: Int(((high + 2 * around) * scale).rounded())) else { return nil }
        context.scaleBy(x: scale, y: scale)
        context.translateBy(x: around, y: around)
        var recipe = recipes.of(kind.look.drawing ?? kind.species)
        var pot = recipes.pot(kind.seed, kind.look)
        if let symptom = kind.symptom {
            // With a symptom the pot has its usual size, as on the site: what is wrong must be easy to see.
            recipe = recipe.with(symptom)
            pot = Pot(pot.colour, pot.shape, growth: symptom.growth)
        }
        guard let shapes = try? Svg.shapes(recipe.draw(droop: Double(key.droop) / 100, pot: pot)) else { return nil }
        SvgRenderer.draw(shapes, in: context, ink: ink)
        guard let image = context.makeImage() else { return nil }
        images.setObject(image, forKey: key, cost: image.bytesPerRow * image.height)
        return image
    }
}

/// A drawn plant, 3 wide by 4 high. Decoration next to its name, so VoiceOver passes it by.
struct Plant: View {
    /// The scientific name; decides what is drawn. Empty draws a plain leafy plant.
    let species: String
    /// Decides the pot: the species in the guide, the plant's own id in My plants.
    var seed: String?
    /// What the owner chose for this plant: its pot, its size, another drawing.
    var look = PlantLook()
    /// Show this wrong with it, for the plant check.
    var symptom: DrawnSymptom?
    /// 0 is well watered, 1 is very thirsty. A change is animated: a watered plant perks up.
    var droop: Double?
    /// Let it grow out of the ground when it appears.
    var grow = false

    @Environment(PlantDrawings.self) private var drawings
    @Environment(\.colorScheme) private var scheme
    @Environment(\.displayScale) private var pixels
    @Environment(\.accessibilityReduceMotion) private var still
    @State private var width: CGFloat = 0
    @State private var image: CGImage?
    @State private var shown: PlantDrawings.Kind?
    @State private var hang = 0.0
    @State private var grown = false

    private struct Wanted: Equatable {
        let kind: PlantDrawings.Kind
        let droop: Double
        let width: Int
        let dark: Bool
    }

    private var wanted: Wanted {
        Wanted(
            kind: .init(species: species, seed: seed ?? species, look: look, symptom: symptom), droop: droop ?? symptom?.droop ?? 0,
            width: Int((width * pixels).rounded()), dark: scheme == .dark,
        )
    }

    var body: some View {
        let scale = width / wide
        let up = grown || !grow || still
        Color.clear
            .aspectRatio(wide / high, contentMode: .fit)
            .onGeometryChange(for: CGFloat.self) { $0.size.width } action: { width = $0 }
            .overlay(alignment: .topLeading) {
                if let image = image ?? drawings.ready(wanted.kind, droop: wanted.droop, width: wanted.width, dark: wanted.dark) {
                    Image(decorative: image, scale: pixels).resizable()
                        .frame(width: (wide + 2 * around) * scale, height: (high + 2 * around) * scale)
                        .offset(x: -around * scale, y: -around * scale)
                }
            }
            .scaleEffect(x: up ? 1 : 0.72, y: up ? 1 : 0.3, anchor: .bottom)
            .opacity(up ? 1 : 0)
            .task(id: wanted) { await draw(wanted) }
            .allowsHitTesting(false)
            .accessibilityHidden(true)
    }

    private func draw(_ wanted: Wanted) async {
        guard wanted.width > 0 else { return }
        let ink = UIColor(Rjp.text).resolvedColor(with: UITraitCollection(userInterfaceStyle: wanted.dark ? .dark : .light)).cgColor
        func frame(_ value: Double) async {
            let drawn = await drawings.draw(wanted.kind, droop: value, width: wanted.width, dark: wanted.dark, ink: ink)
            if !Task.isCancelled, let drawn { image = drawn }
        }
        if shown == wanted.kind, hang != wanted.droop, !still {
            let (from, start) = (hang, ContinuousClock.now)
            while !Task.isCancelled {
                let time = min(1, (ContinuousClock.now - start) / .milliseconds(900))
                // Slow, fast, slow.
                hang = from + (wanted.droop - from) * (time * time * (3 - 2 * time))
                await frame(hang)
                if time >= 1 { break }
                try? await Task.sleep(for: .milliseconds(16))
            }
        } else {
            await frame(wanted.droop)
            hang = wanted.droop
        }
        shown = wanted.kind
        if !grown { withAnimation(.timingCurve(0.2, 1.1, 0.4, 1, duration: 0.52)) { grown = true } }
    }
}

/// A pot without a plant, 4 wide by 3 high. Decoration, like `Plant`.
struct EmptyPot: View {
    let pot: Pot

    var body: some View {
        let shapes = (try? Svg.shapes(Recipe.nothing.draw(pot: pot))) ?? []
        Canvas { context, size in
            // The part of the drawing where the pot stands.
            context.scaleBy(x: size.width / 140, y: size.width / 140)
            context.translateBy(x: -80, y: -298)
            context.withCGContext { SvgRenderer.draw(shapes, in: $0, ink: CGColor(gray: 0, alpha: 1)) }
        }
        .aspectRatio(4 / 3, contentMode: .fit)
        .accessibilityHidden(true)
    }
}
