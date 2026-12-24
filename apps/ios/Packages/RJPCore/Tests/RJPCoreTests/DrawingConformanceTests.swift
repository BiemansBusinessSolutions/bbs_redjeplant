import Foundation
import Testing
@testable import RJPCore

/// The Swift drawings are the web app's drawings, character for character (shared/conformance/drawings/).
struct DrawingConformanceTests {
    private let recipes: Recipes
    private let vectors: JSON

    init() throws {
        recipes = try Recipes(json: Shared.data("drawings/recipes.json"))
        vectors = try Shared.json("conformance/drawings/drawings.json")
    }

    private func checksum(_ svg: String) -> String { String(sha256Hex(Data(svg.utf8)).prefix(16)) }

    @Test func everyDrawingIsTheSame() throws {
        // The pots go round in the order of the names in the file, which a dictionary does not keep: try all three.
        let drawings = try vectors.need("drawings", \.object)
        #expect(drawings.count > 400)
        let droops = vectors.list("droops").compactMap(\.double)
        var different: [String] = []
        for (name, vector) in drawings {
            let expected = vector.list("svg").compactMap(\.string)
            #expect(expected.count == droops.count)
            let recipe = recipes.of(name)
            let same = (0..<3).contains { shape in
                zip(droops, expected).allSatisfy { droop, sum in checksum(recipe.draw(droop: droop, pot: Pot("#FF5A36", shape)).svg) == sum }
            }
            if !same { different.append(name) }
        }
        #expect(different.sorted() == [])
    }

    @Test func spotsAreTheSame() throws {
        for (name, vector) in try vectors.need("drawings", \.object) {
            let s = recipes.of(name).spots
            #expect([s.leafLeft, s.leafRight, s.lowLeft].flatMap { [rounded($0.x), rounded($0.y)] } == vector.list("spots").compactMap(\.int), "\(name)")
        }
    }

    @Test func potsAreTheSame() throws {
        for (seed, pot) in try vectors.need("pots", \.object) {
            #expect(recipes.pot(seed) == Pot(try pot.need("pot", \.string), try pot.need("potShape", \.int)), "\(seed)")
        }
    }

    @Test func chosenLooksAreTheSame() throws {
        let names = vectors.list("looksOn").compactMap(\.string)
        #expect(!names.isEmpty && !vectors.list("looks").isEmpty)
        for vector in vectors.list("looks") {
            let json = try vector.need("look") { $0 }
            let look = PlantLook(
                potColour: json.text("potColour"), potShape: json.text("potShape"), potDecoration: json.text("potDecoration"),
                potDiameterCm: json.number("potDiameterCm"), heightCm: json.number("heightCm"), drawing: json.text("drawing"),
            )
            let sums = names.flatMap { name in [0, 0.4].map { checksum(recipes.of(name).draw(droop: $0, pot: recipes.pot(name, look)).svg) } }
            #expect(sums == vector.list("svg").compactMap(\.string), "\(json.text)")
        }
    }

    @Test func symptomsAreTheSame() throws {
        for (name, sum) in try vectors.need("symptoms", \.object) {
            let svg = DrawnSymptom.allCases.map { recipes.of(name).with($0).draw(droop: $0.droop, pot: Pot("#FF5A36", 0, growth: $0.growth)).svg }.joined()
            #expect(checksum(svg) == sum.string, "\(name)")
        }
    }

    @Test func borrowsTheDrawingOfARelative() throws {
        #expect(!recipes.drawn.contains("Monstera obliqua"))
        let relative = try #require(recipes.drawn.sorted().first { $0.hasPrefix("Monstera ") })
        #expect(recipes.of(relative).draw().svg == recipes.of("Monstera obliqua").draw().svg)
    }
}
