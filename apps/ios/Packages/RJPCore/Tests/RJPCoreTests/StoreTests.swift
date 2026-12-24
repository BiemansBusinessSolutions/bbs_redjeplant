import Foundation
import Testing
@testable import RJPCore

struct SvgTests {
    /// Everything that is ever drawn can be read, and nothing of it is lost.
    @Test func readsEveryDrawing() throws {
        let recipes = try Recipes(json: Shared.data("drawings/recipes.json"))
        #expect(recipes.drawn.count > 300)
        for name in recipes.drawn {
            let shapes = try Svg.shapes(recipes.of(name).draw(droop: 0.5, pot: recipes.pot(name)))
            #expect(shapes.count > 3 && shapes.allSatisfy { $0.fill != nil || $0.stroke != nil }, "\(name)")
        }
        for symptom in DrawnSymptom.allCases {
            let shapes = try Svg.shapes(recipes.of("Monstera deliciosa").with(symptom).draw(pot: recipes.pot("x")))
            #expect(!shapes.isEmpty)
        }
        for decoration in recipes.potDecorations {
            #expect(try !Svg.shapes(Recipe.nothing.draw(pot: Pot("#FF5A36", 0, decoration: decoration))).isEmpty)
        }
    }

    @Test func readsTheIcons() throws {
        let icons = try #require(try Shared.json("icons/facts.json").object?["icons"]?.object)
        #expect(icons.count == 15)
        for (name, paths) in icons { for path in paths.array ?? [] { #expect(try !Svg.path(#require(path["d"]?.string)).isEmpty, "\(name)") } }
    }

    @Test func readsPaths() throws {
        #expect(try Svg.path("M1-2.5.3 4h2v-1z") == [.move(1, -2.5), .line(0.3, 4), .line(2.3, 4), .line(2.3, 3), .close])
        #expect(try Svg.path("M0 0C1 1 2 2 3 3S5 5 6 6") == [.move(0, 0), .curve(1, 1, 2, 2, 3, 3), .curve(4, 4, 5, 5, 6, 6)])
        #expect(throws: CoreError.self) { try Svg.path("M0 0 X") }
        // Half a circle, in two quarters.
        let arc = try Svg.path("M0 0A1 1 0 0 1 2 0")
        guard arc.count == 3, case .curve(_, _, _, _, let x, let y) = arc[1] else { Issue.record("\(arc)"); return }
        #expect(abs(x - 1) < 1e-9 && abs(y + 1) < 1e-9)
    }
}

@Suite(.enabled(if: Shared.mustHaveReleases || Shared.plantDb != nil)) struct PlantStoreTests {
    /// The folder that the app has in its bundle.
    private func store() throws -> (PlantStore, URL) {
        let folder = try Shared.temporaryFolder()
        let bundled = folder.appendingPathComponent("plant-db")
        try FileManager.default.copyItem(at: #require(Shared.plantDb), to: bundled)
        try Shared.data("plant-db/keys/plant-db-mldsa65.pub.pem").write(to: bundled.appendingPathComponent("plant-db-mldsa65.pub.pem"))
        return (PlantStore(bundled: bundled, texts: Shared.folder.appendingPathComponent("i18n"), storage: folder.appendingPathComponent("storage")), folder)
    }

    @Test func opensTheBundledRelease() async throws {
        let (store, folder) = try store()
        defer { try? FileManager.default.removeItem(at: folder) }
        #expect(try await !store.use { try $0.browse(.nl) }.isEmpty)
        #expect(try await store.dataVersion.hasPrefix("20"))
        #expect(try await store.checkTexts(.nl).of("again.yes", nil) != nil)
    }

    @Test func refusesADamagedDatabase() async throws {
        let (store, folder) = try store()
        defer { try? FileManager.default.removeItem(at: folder) }
        let file = folder.appendingPathComponent("plant-db/plant.db")
        var bytes = try Data(contentsOf: file)
        bytes[bytes.count / 2] ^= 1
        try bytes.write(to: file)
        await #expect(throws: PlantDbVerificationError.self) { try await store.use { try $0.browse(.nl) } }
    }

    @Test func looksForNewerDataOnceADay() async throws {
        let (store, folder) = try store()
        defer { try? FileManager.default.removeItem(at: folder) }
        // Without a connection it tries again the next time.
        #expect(await store.checkDaily({ _, _ in throw Site.Unreachable() }, recognised: { [] }) == nil)
        let bundled = try #require(Shared.plantDb)
        let site: Site.Send = { request, maxBytes in
            let body = try Data(contentsOf: bundled.appendingPathComponent(request.url!.lastPathComponent))
            #expect(body.count <= maxBytes && request.url!.absoluteString.hasPrefix("https://redjeplant.nl/data/plant-db/signed/"))
            return Site.Answer(status: 200, body: body)
        }
        #expect(await store.checkDaily(site, recognised: { [] }) == .upToDate)
        #expect(await store.checkDaily(site, recognised: { [] }) == nil)
    }
}

struct UserStoreTests {
    private final class Count: @unchecked Sendable { var value = 0 }

    @Test func keepsPlantsAndTellsAboutChanges() async throws {
        let folder = try Shared.temporaryFolder()
        defer { try? FileManager.default.removeItem(at: folder) }
        // The lock stands next to the migrations in the app.
        let migrations = folder.appendingPathComponent("user-db")
        try FileManager.default.copyItem(at: Shared.folder.appendingPathComponent("user-db/migrations"), to: migrations)
        try Shared.data("user-db/migrations.lock.json").write(to: migrations.appendingPathComponent("migrations.lock.json"))
        let file = folder.appendingPathComponent("user.db")
        let count = Count()
        let store = UserStore(migrations: migrations, file: file) { _ in count.value += 1 }
        let id = try await store.write { try $0.addPlant(speciesId: nil, nickname: "Els") }
        #expect(count.value == 1)
        #expect(try await store.read { try $0.listPlants() }.map(\.id) == [id])
        #expect(try await UserStore(migrations: migrations, file: file).read { try $0.listPlants() }.map(\.nickname) == ["Els"])
    }

    @Test func showsTheKeptLegalDetailsFirst() async throws {
        let folder = try Shared.temporaryFolder()
        defer { try? FileManager.default.removeItem(at: folder) }
        let file = folder.appendingPathComponent("legal.json")
        var shown: [String?] = []
        await LegalStore(file: file) { _, _ in Site.Answer(status: 200, body: Data(#"{"available":true,"name":"Test"}"#.utf8)) }.details { shown.append($0?.name) }
        #expect(shown == [nil, "Test"])
        shown = []
        await LegalStore(file: file) { _, _ in throw Site.Unreachable() }.details { shown.append($0?.name) }
        #expect(shown == ["Test"])
        await LegalStore(file: file) { _, _ in Site.Answer(status: 503, body: Data()) }.details { _ in }
        #expect(!FileManager.default.fileExists(atPath: file.path))
    }
}
