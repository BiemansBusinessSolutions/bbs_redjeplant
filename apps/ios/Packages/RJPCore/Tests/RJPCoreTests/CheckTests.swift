import Foundation
import Testing
@testable import RJPCore

/// Earlier plant checks mean the same as on the site (shared/conformance/checks/history.json).
struct CheckHistoryTests {
    private func each(_ group: String, _ check: (JSON, LocalDate) throws -> Void) throws {
        let cases = try Shared.json("conformance/checks/history.json").list(group)
        #expect(!cases.isEmpty)
        for v in cases { try check(v, #require(LocalDate(v.need("today", \.string)))) }
    }

    private func advised(_ v: JSON) throws -> Advised { Advised(try v.need("result", \.string), try v.need("causes", \.strings)) }
    private func past(_ v: JSON) throws -> [PastCheck] {
        try v.list("past").map {
            PastCheck(
                id: try $0.need("id", \.string), symptom: try $0.need("symptom", \.string), answers: [], advised: try advised($0),
                occurredAt: try $0.need("occurred_at", \.string), outcome: $0.text("outcome").flatMap(Outcome.init), plantId: "",
            )
        }
    }

    @Test func whatDidNotHelpIsNotAdvisedAgain() throws {
        try each("review") { v, today in
            let answers = v.list("answers").compactMap(\.strings).map { Answer($0[0], $0[1]) }
            let found = CheckHistory.review(try advised(v), symptom: try v.need("symptom", \.string), answers: answers, past: try past(v), today: today)
            #expect(try found == advised(v.need("expect") { $0 }), "\(v.text("name") ?? "")")
        }
    }

    @Test func knowsWhatThePlantPageKnows() throws {
        try each("known") { v, today in
            let events = v.list("events").compactMap(\.strings).map { CareEventInput(type: $0[0], occurredAt: $0[1]) }
            #expect(CheckHistory.known(light: v.text("light"), events: events, today: today) == v["expect"]?.object?.compactMapValues(\.string), "\(v.text("name") ?? "")")
        }
    }

    @Test func asksHowItWentAfterTwoWeeks() throws {
        try each("follow_up") { v, today in
            let asked = try CheckHistory.followUp(past(v), today: today)
            #expect(asked?.id == v.text("expect"), "\(v.text("name") ?? "")")
        }
    }
}

/// Walks a small check in a database made from the shared schema.
struct PlantCheckTests {
    private let maple = "00000000-0000-5000-8000-000000000001"

    private func check() throws -> (db: PlantDb, plant: CheckPlant) {
        let db = try Database(path: ":memory:")
        try db.run(script: Shared.plantSchema())
        try db.run(script: """
            INSERT INTO species (id, scientific_name) VALUES ('\(maple)', 'Acer palmatum');
            INSERT INTO species_check VALUES ('\(maple)', 'shrub', 'loses_leaves', 'outdoor', 'Japanse esdoorn', 'Japanese maple', 'ton érable du Japon', 'dein Japanischer Ahorn', 7);
            INSERT INTO check_question VALUES ('soil', '["wet","moist","dry","unknown"]');
            INSERT INTO check_node VALUES (1, '["soil",2,null,3,4]'), (2, '["one","too_wet"]'), (3, '["two","too_dry","too_hot"]'),
               (4, '["feel_soil_first"]'), (5, '["normal",1]');
            INSERT INTO check_route VALUES (7, 'growing', 'other', 1), (7, 'growing', 'yellow_leaves', 1), (7, 'winter', 'leaf_drop', 5);
            """)
        let plants = try PlantDb(db)
        return (plants, try #require(try plants.checkPlant(maple, .nl)))
    }

    @Test func followsTheAnswers() throws {
        let (db, plant) = try check()
        #expect(try db.symptoms(of: plant, in: .growing) == [Choice(id: "yellow_leaves", node: 1), Choice(id: "other", node: 1)])
        // An answer without a step is not offered.
        #expect(try db.checkStep(1) == .question(id: "soil", answers: [Choice(id: "wet", node: 2), Choice(id: "dry", node: 3), Choice(id: "unknown", node: 4)]))
        #expect(try db.checkStep(2) == .result(.one, causes: ["too_wet"]))
        #expect(try db.checkStep(3) == .result(.two, causes: ["too_dry", "too_hot"]))
        #expect(try db.checkStep(4) == .result(.feelSoilFirst, causes: []))
        let normal = try #require(try db.symptoms(of: plant, in: .winter).first)
        #expect(try db.checkStep(normal.node) == .result(.normal, causes: [], next: 1))
        // What the plant page knows is not asked.
        let taken = try db.take(Taken.symptom, Choice(id: "other", node: 1), known: ["soil": "dry"])
        #expect(taken.map(\.answer) == ["other", "dry"] && taken.map(\.known) == [false, true])
    }

    @Test func takesTheTextThatFitsThePlant() throws {
        let (db, plant) = try check()
        let texts = CheckTexts(["a": "x {plant}", "a@outdoor": "y {plant}", "a@Acer": "z {plant}", "b": "b", "b@indoor": "c"])
        #expect(texts.of("a", plant) == "z Japanse esdoorn")
        #expect(try texts.of("a", db.checkPlant(maple, .en)) == "z Japanese maple")
        #expect(try texts.of("a", db.checkPlant(maple, .fr)) == "z ton érable du Japon")
        #expect(texts.of("b", plant) == "b")
        #expect(texts.of("c", plant) == nil)
    }

    @Test func everyResultHasItsWords() throws {
        let (_, plant) = try check()
        for lang in Lang.allCases {
            let texts = try CheckTexts(json: Shared.data("i18n/checks.\(lang.rawValue).json"))
            for kind in ResultKind.allCases where kind != .one { #expect(texts.of("result.\(kind.rawValue).title", plant)?.isEmpty == false, "\(kind)") }
            #expect(texts.of("cause.too_wet.likely", plant)?.contains(plant.name) == true)
        }
    }

    @Test func usesTheScientificNameInADatabaseFromBeforeALanguage() throws {
        let db = try Database(path: ":memory:")
        try db.run(script: Shared.plantSchema().replacing(/name_(fr|de)\s+TEXT NOT NULL,/, with: "") + """
            ;INSERT INTO species (id, scientific_name) VALUES ('\(maple)', 'Acer palmatum');
            INSERT INTO species_check VALUES ('\(maple)', 'shrub', 'loses_leaves', 'outdoor', 'Japanse esdoorn', 'Japanese maple', 7);
            """)
        let plants = try PlantDb(db)
        #expect(try plants.checkPlant(maple, .de)?.name == "Acer palmatum")
        #expect(try plants.checkPlant(maple, .en)?.name == "Japanese maple")
    }

    @Test func hasNoCheckForAnUnknownPlantOrInAnOlderDatabase() throws {
        #expect(try check().db.checkPlant("nothing", .nl) == nil)
        #expect(try PlantDb(Database(path: ":memory:")).checkPlant(maple, .nl) == nil)
    }

    @Test func knowsTheSeasons() {
        let days = ["2026-03-31", "2026-04-01", "2026-09-30", "2026-10-01", "2026-11-30", "2026-12-01"]
        #expect(days.map { CheckSeason(LocalDate($0)!) } == [.winter, .growing, .growing, .autumn, .autumn, .winter])
    }
}
