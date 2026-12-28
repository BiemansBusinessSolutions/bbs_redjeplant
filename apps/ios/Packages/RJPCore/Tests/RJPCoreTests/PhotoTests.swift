import Foundation
import Synchronization
import Testing
@testable import RJPCore
#if canImport(FoundationNetworking)
import FoundationNetworking
#endif

struct PhotoTests {
    private static func photo(_ id: String, _ height: Int = 100, licence: String = "CC-BY-SA-4.0", by attribution: String = "") -> SpeciesImage {
        SpeciesImage(id: id, url: "", thumb: "", width: 100, height: height, licence: licence, attribution: attribution, sourceUrl: "")
    }

    private func file() -> URL { FileManager.default.temporaryDirectory.appendingPathComponent("votes-\(UUID().uuidString).json") }

    @Test func usesOneNumberForOnePhoto() async throws {
        let sent = Mutex<[(url: String, body: JSON)]>([])
        let send: Site.Send = { request, _ in
            let body = try JSON.parse(request.httpBody ?? Data())
            sent.withLock { $0.append((request.url!.path, body)) }
            return Site.Answer(status: 200, body: Data("{}".utf8))
        }
        let file = file()
        try await PhotoVotes(file: file, send: send).vote("a", 1)
        let votes = PhotoVotes(file: file, send: send)
        try await votes.vote("a", 0)
        try await votes.vote("b", -1)
        #expect(await votes.votes() == ["a": 0, "b": -1])
        let all = sent.withLock { $0 }
        #expect(all.map(\.url) == ["/v1/gallery/votes/a", "/v1/gallery/votes/a", "/v1/gallery/votes/b"])
        let voters = all.compactMap { $0.body["voter"]?.string }
        #expect(voters[0] == voters[1] && voters[1] != voters[2] && voters[0].count == 32)
    }

    @Test func remembersNothingWhenTheServerDoesNotTakeIt() async {
        let votes = PhotoVotes(file: file()) { _, _ in Site.Answer(status: 429, body: Data()) }
        await #expect(throws: Site.Unreachable.self) { try await votes.vote("a", 1) }
        #expect(await votes.votes().isEmpty)
        #expect(await votes.scores("s").isEmpty)
    }

    @Test func readsTheScores() async {
        let votes = PhotoVotes(file: file()) { _, _ in Site.Answer(status: 200, body: Data(#"{"scores":{"a":-1,"c":2}}"#.utf8)) }
        let photos = ["a", "b", "c", "d"].map { Self.photo($0) }
        #expect(PhotoVotes.order(photos, by: await votes.scores("s")).map(\.id) == ["c", "b", "d", "a"])
    }

    @Test func startsAtTheTopOfTheColumns() {
        let columns = PhotoVotes.columns([Self.photo("a", 200), Self.photo("b"), Self.photo("c", 50), Self.photo("d")], 2)
        #expect(columns.map { $0.map(\.id) } == [["a"], ["b", "c", "d"]])
    }

    @Test func creditsNameThePhotographer() {
        #expect(Self.photo("a", by: "(c) A. Gardener, some rights reserved (CC BY-SA)").author == "A. Gardener")
        #expect(Self.photo("a", by: "no rights reserved, uploaded by A. Gardener").author == nil)
        #expect(Self.photo("a").licenceName == "CC BY-SA 4.0")
        #expect(Self.photo("a", licence: "CC0-1.0").licenceName == "CC0 1.0")
    }

    @Test func descriptionsAreOptional() throws {
        let id = "00000000-0000-4000-8000-000000000001"
        let db = try Database(path: ":memory:")
        try db.run(script: Shared.plantSchema() + ";INSERT INTO species VALUES ('\(id)', 'Monstera deliciosa', NULL, NULL, NULL);DROP TABLE IF EXISTS species_text;")
        #expect(try PlantDb(db).species(id, .nl)?.about.isEmpty == true)
        try db.run(script: """
            CREATE TABLE species_text (species_id TEXT, lang TEXT, section TEXT, text TEXT);
            INSERT INTO species_text VALUES ('\(id)', 'nl', 'name', 'Naam'), ('\(id)', 'nl', 'about', 'Over'), ('\(id)', 'en', 'wild', 'Wild');
            """)
        #expect(try PlantDb(db).species(id, .nl)?.about == [AboutText(section: .about, text: "Over"), AboutText(section: .name, text: "Naam")])
    }
}
