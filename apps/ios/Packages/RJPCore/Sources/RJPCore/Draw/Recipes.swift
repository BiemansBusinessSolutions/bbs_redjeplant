import Foundation
import Synchronization

/// One way of growing, with its settings by name as in apps/web/src/lib/draw/plant.ts (`Layer`). The recipes come with the
/// app and every one of them is drawn in the tests, so a setting that is missing is a mistake in the app.
struct Layer: Sendable {
    let fields: [String: JSON]
    let grow: String
    let leaf: Leaf?
    let flower: Flower?

    init(_ fields: [String: JSON]) {
        self.fields = fields
        grow = fields["grow"]?.string ?? ""
        leaf = fields["leaf"]?.array.flatMap(Leaf.init)
        flower = fields["flower"]?.strings.flatMap(Flower.init)
    }

    private func needed<T>(_ name: String, _ value: T?) -> T {
        guard let value else { preconditionFailure("\(name) is missing in \(fields)") }
        return value
    }

    func textOrNil(_ name: String) -> String? { fields[name]?.string }
    func text(_ name: String) -> String { needed(name, textOrNil(name)) }
    func texts(_ name: String) -> [String] { needed(name, fields[name]?.strings) }
    func flag(_ name: String) -> Bool { fields[name]?.bool ?? false }
    func has(_ name: String) -> Bool { fields[name] != nil }
    func num(_ name: String) -> Double { needed(name, fields[name]?.double) }
    func num(_ name: String, _ otherwise: Double) -> Double { has(name) ? num(name) : otherwise }
    func count(_ name: String) -> Int { Int(num(name)) }
}

/// Shape, colours (alternated between leaves), pattern and the colour of the pattern.
struct Leaf: Sendable {
    let shape: String
    let colours: [String]
    let pattern: String
    let patternColour: String?

    init?(_ json: [JSON]) {
        guard json.count >= 2, let shape = json[0].string, let colours = json[1].strings, !colours.isEmpty else { return nil }
        (self.shape, self.colours) = (shape, colours)
        patternColour = json.count > 3 ? json[3].string : nil
        pattern = (json.count > 2 ? json[2].string : nil) ?? (patternColour != nil ? "veins" : "rib")
    }
}

/// Shape, main colour, second colour, heart.
struct Flower: Sendable {
    let shape: String
    let a: String
    let b: String
    let c: String

    init?(_ parts: [String]) {
        guard parts.count >= 4 else { return nil }
        (shape, a, b, c) = (parts[0], parts[1], parts[2], parts[3])
    }
}

/// How one plant is drawn: layers of growth, from back to front.
public struct Recipe: Sendable {
    let layers: [Layer]
    /// Worked out from the upright plant, so that a plant does not shrink or grow while it perks up.
    let scale: Double

    init(_ layers: [Layer]) {
        self.layers = layers
        scale = PlantDrawer(layers, droop: 0).fit()
    }

    /// Nothing in the pot, for a picture of the pot alone.
    public static let nothing = Recipe([])
}

/// A pot: its colour, one of the shapes in `Recipes.potShapes` and what stands on it, in which colour (see
/// `decorationColour`). `scale` is its size and `growth` that of
/// the plant in it; 1 is the usual size.
public struct Pot: Hashable, Sendable {
    public var colour: String
    public var shape: Int
    public var decoration: String?
    public var decorationColour: String?
    public var scale: Double
    public var growth: Double

    public init(_ colour: String, _ shape: Int, decoration: String? = nil, decorationColour: String? = nil, scale: Double = 1, growth: Double = 1) {
        (self.colour, self.shape, self.decoration, self.decorationColour) = (colour, shape, decoration, decorationColour)
        (self.scale, self.growth) = (scale, growth)
    }
}

/// How each plant is drawn (shared/drawings/recipes.json).
public final class Recipes: Sendable {
    private let recipes: [String: [Layer]]
    private let genera: [String: String]
    private let plain: [Layer]
    private let pots: [String]
    /// Every colour a pot and what stands on it can have, by the name in the user DB.
    public let potColours: [String: String]
    /// Names in the user DB, in the order of `Pot.shape`.
    public let potShapes: [String]
    public let potDecorations: [String]
    /// The species the guide opens with, by scientific name; the rest follows by name.
    public let frontRow: [String]
    /// Three plants for the start screen; another trio every day.
    public let trios: [[String]]
    private let known = Mutex<[String: Recipe]>([:])

    public init(json: Data) throws {
        let root = try JSON.parse(json)
        func layers(_ json: JSON) throws -> [Layer] {
            guard let all = json.array?.compactMap(\.object), !all.isEmpty else { throw CoreError("not a recipe") }
            return all.map(Layer.init)
        }
        func names(_ key: String) throws -> [String: String] { try root.need(key, \.object).compactMapValues(\.string) }
        recipes = try root.need("recipes", \.object).mapValues(layers)
        genera = try names("genera")
        plain = try layers(root.need("plain") { $0 })
        pots = try root.need("pots", \.strings)
        potColours = try names("potColours")
        potShapes = try root.need("potShapes", \.strings)
        potDecorations = try root.need("potDecorations", \.strings)
        frontRow = try root.need("frontRow", \.strings)
        trios = try root.need("trios", \.array).compactMap(\.strings)
    }

    /// Every scientific name with its own drawing.
    public var drawn: Set<String> { Set(recipes.keys) }

    /// The recipe for a species; a relative's when it has none of its own, or else a plain leafy plant.
    public func of(_ scientificName: String) -> Recipe {
        if let recipe = known.withLock({ $0[scientificName] }) { return recipe }
        let relative = scientificName.split(separator: " ").first.flatMap { genera[String($0)] }
        let recipe = Recipe(recipes[scientificName] ?? relative.flatMap { recipes[$0] } ?? plain)
        known.withLock { $0[scientificName] = recipe }
        return recipe
    }

    /// The same plant always stands in the same pot. The seed is the id of the plant, or the species' name in the guide.
    public func pot(_ seed: String) -> Pot {
        // The web hashes the first UTF-16 unit of each code point.
        let h = seed.unicodeScalars.reduce(UInt32(7)) { h, scalar in h &* 31 &+ UInt32(UTF16.encode(scalar)?.first ?? 0) }
        return Pot(pots[Int(h % UInt32(pots.count))], Int((h >> 5) % 3))
    }

    /// How to draw a pot and its plant: what was chosen, and for the rest what `pot(_:)` picks for this seed.
    public func pot(_ seed: String, _ look: PlantLook) -> Pot {
        let own = pot(seed)
        // Centimetres to sizes on the drawing. The steps are smaller than in real life, so that a plant of 20 cm can
        // still be seen next to one of 150 cm. Without a pot width, the pot follows the plant half way.
        let growth = look.heightCm.map { min(1, max(0.25, (Double($0) / 150).squareRoot())) } ?? 1
        return Pot(
            look.potColour.flatMap { potColours[$0] } ?? own.colour,
            look.potShape.flatMap(potShapes.firstIndex) ?? own.shape,
            decoration: look.potDecoration.flatMap { potDecorations.contains($0) ? $0 : nil },
            decorationColour: look.potDecorationColour.flatMap { potColours[$0] },
            scale: look.potDiameterCm.map { min(1.4, max(0.6, (Double($0) / 17).squareRoot())) } ?? ((1 + growth) / 2),
            growth: growth,
        )
    }
}
