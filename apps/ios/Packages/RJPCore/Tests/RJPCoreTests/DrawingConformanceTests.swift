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

    private func look(_ json: JSON) -> PlantLook {
        PlantLook(
            potColour: json.text("potColour"), potShape: json.text("potShape"), potDecoration: json.text("potDecoration"),
            potDecorationColour: json.text("potDecorationColour"), potDiameterCm: json.number("potDiameterCm"), heightCm: json.number("heightCm"),
            drawing: json.text("drawing"),
        )
    }

    @Test func chosenLooksAreTheSame() throws {
        let names = vectors.list("looksOn").compactMap(\.string)
        #expect(!names.isEmpty && !vectors.list("looks").isEmpty)
        for vector in vectors.list("looks") {
            let json = try vector.need("look") { $0 }
            let look = look(json)
            let sums = names.flatMap { name in [0, 0.4].map { checksum(recipes.of(name).draw(droop: $0, pot: recipes.pot(name, look)).svg) } }
            #expect(sums == vector.list("svg").compactMap(\.string), "\(json.text)")
        }
    }

    @Test func symptomsAreTheSame() throws {
        for (name, sum) in try vectors.need("symptoms", \.object) {
            let svg = DrawnSymptom.allCases.map { recipes.of(name).with($0).draw(droop: $0.droop, pot: Pot("#FF5A36", 0, growth: $0.growth), sad: true).svg }.joined()
            #expect(checksum(svg) == sum.string, "\(name)")
        }
    }

    @Test func whatAPlantDoesIsTheSame() throws {
        let names = vectors.list("looksOn").compactMap(\.string)
        let looks = try vectors.list("looks").map { look(try $0.need("look") { $0 }) }
        let acts = try vectors.need("acts", \.object)
        #expect(Set(acts.keys) == Set(Act.allCases.map(\.rawValue)))
        for act in Act.allCases {
            let vector = try #require(acts[act.rawValue])
            let moments = vector.list("ms").compactMap(\.double).map { ActMoment(act, $0) }
            #expect(!moments.isEmpty)
            for (i, name) in names.enumerated() {
                let sums = moments.map { checksum(recipes.of(name).draw(droop: 0.6, pot: recipes.pot(name, looks[i * 3]), moment: $0).svg) }
                #expect(sums == vector.list("svg")[i].strings, "\(name), \(act)")
            }
            let photo = moments.map { moment in
                let on = moment.onPhoto
                return "\(on.scene)|\(n(on.up))|\(n(on.turn))|\(n(on.stretch * 100))"
            }.joined()
            #expect(checksum(photo) == vector.text("photo"), "\(act)")
        }
    }

    @Test func everyMomentCanBePainted() throws {
        for act in Act.allCases {
            for ms in stride(from: 0, to: act.milliseconds, by: 130) {
                let drawing = recipes.of("Epipremnum aureum").draw(droop: 0.6, moment: ActMoment(act, ms))
                let shapes = try Svg.shapes(drawing)
                #expect(!shapes.isEmpty)
                _ = try Svg.shapes(ActMoment(act, ms).onPhoto.scene)
            }
        }
    }

    @Test func legsSwingTheSame() throws {
        var pairs = Swing.pairs
        var seen: [[Int]] = []
        for i in 0..<180 {
            let speed: Double = i < 20 ? 900 : (80..<95).contains(i) ? -3000 : 0
            for p in pairs.indices { pairs[p].step(speed, 1.0 / 60) }
            if i % 6 == 5 { seen.append(pairs.flatMap { [$0.legs.left.thigh, $0.legs.left.shin, $0.legs.right.thigh, $0.legs.right.shin].map(rounded) }) }
        }
        #expect(seen == vectors.list("swing").map { ($0.array ?? []).compactMap(\.int) })
        #expect(pairs.map(\.still) == [false, false, false, false])
        for _ in 0..<600 { for p in pairs.indices { pairs[p].step(0, 1.0 / 60) } }
        #expect(pairs.map(\.still) == [true, true, true, true])
    }

    @Test func borrowsTheDrawingOfARelative() throws {
        #expect(!recipes.drawn.contains("Monstera obliqua"))
        let relative = try #require(recipes.drawn.sorted().first { $0.hasPrefix("Monstera ") })
        #expect(recipes.of(relative).draw().svg == recipes.of("Monstera obliqua").draw().svg)
    }
}
