import Foundation
import Testing
@testable import RJPCore
#if canImport(CryptoKit)
import CryptoKit
#else
import Crypto
#endif

/// Queries on the plant DB that comes with the app: FTS5 with the trigram tokenizer must work in the system's SQLite.
@Suite(.enabled(if: Shared.mustHaveReleases || Shared.plantDb != nil)) struct PlantDbQueryTests {
    private let db: PlantDb
    init() throws { db = try PlantDb(file: #require(Shared.plantDb).appendingPathComponent("plant.db")) }

    @Test func searchFindsDutchAndScientificNames() throws {
        let hits = try db.search("monstera", .nl)
        #expect(hits.first?.scientificName.hasPrefix("Monstera") == true)
        #expect(try db.search("  MONSTÉRA ", .nl).map(\.id) == hits.map(\.id))
        #expect(try !db.search("vrouwentong", .nl).isEmpty)
        #expect(try db.search("\"); DROP", .nl).isEmpty)
        #expect(try !db.search("mo", .nl).isEmpty)
        #expect(try db.search("%", .nl).isEmpty)
        #expect(try db.search("", .nl).isEmpty)
    }

    @Test func speciesHasCareAndNames() throws {
        let id = try #require(try db.search("monstera", .nl).first).id
        let s = try #require(try db.species(id, .nl))
        #expect(s.care != nil && !s.sources.isEmpty && s.images.first?.url.hasPrefix("/data/plant-images/") == true)
        #expect(s.images.allSatisfy { $0.licenceUrl != nil })
        #expect(try db.species("00000000-0000-5000-8000-000000000000", .nl) == nil)
    }

    @Test func browsesAndFilters() throws {
        let all = try db.browse(.nl)
        #expect(all.count > 200)
        let safe = try db.browse(.nl, [.petsafe, .indoor])
        #expect(!safe.isEmpty && safe.count < all.count)
        for hit in safe { #expect(try db.species(hit.id, .nl)?.care?.toxicityPets == "none") }
        #expect(try db.search("monstera", .nl, [.petsafe]).isEmpty)
    }
}

private func manifestVerifier() throws -> PlantDbVerifier {
    try PlantDbVerifier(publicKeyPem: String(decoding: Shared.data("plant-db/keys/plant-db-mldsa65.pub.pem"), as: UTF8.self))
}

/// ML-DSA-65 verification against a real signed release (manifest of plant-db-2026.12.18) and the repo's public key.
struct PlantDbReleaseTests {
    private func resource(_ name: String) throws -> Data {
        try Data(contentsOf: #require(Bundle.module.url(forResource: "Resources/\(name)", withExtension: nil)))
    }

    @Test func verifiesASignedManifest() throws {
        let manifest = try manifestVerifier().verifyManifest(resource("manifest.json"), signature: resource("manifest.sig"))
        #expect(manifest.dataVersion == "2026.12.18" && manifest.speciesCount == 282)
        #expect(throws: PlantDbVerificationError.self) { try manifestVerifier().verifyDatabase(manifest, URL(fileURLWithPath: #filePath)) }
    }

    @Test func rejectsAChangedManifestOrSignature() throws {
        let json = String(decoding: try resource("manifest.json"), as: UTF8.self).replacingOccurrences(of: "\"species_count\": 282", with: "\"species_count\": 283")
        #expect(json.contains("283"))
        #expect(throws: PlantDbVerificationError.self) { try manifestVerifier().verifyManifest(Data(json.utf8), signature: resource("manifest.sig")) }
        var signature = try resource("manifest.sig")
        signature[100] ^= 1
        #expect(throws: PlantDbVerificationError.self) { try manifestVerifier().verifyManifest(resource("manifest.json"), signature: signature) }
        #expect(throws: (any Error).self) { try manifestVerifier().verifyManifest(resource("manifest.json"), signature: Data()) }
    }

    @Test func refusesAnotherKind() { #expect(throws: CoreError.self) { try PlantDbVerifier(publicKeyPem: "-----BEGIN PUBLIC KEY-----\nAAAA\n-----END PUBLIC KEY-----") } }

    /// The release that comes with the app verifies end to end.
    @Test(.enabled(if: Shared.mustHaveReleases || Shared.plantDb != nil)) func bundledReleaseVerifies() throws {
        let dir = try #require(Shared.plantDb)
        func file(_ name: String) -> URL { dir.appendingPathComponent(name) }
        let manifest = try manifestVerifier().verifyManifest(Data(contentsOf: file("manifest.json")), signature: Data(contentsOf: file("manifest.sig")))
        try manifestVerifier().verifyDatabase(manifest, file("plant.db"))
    }
}

/// What the site serves, by path.
private final class Site: @unchecked Sendable {
    let key = try! MLDSA65.PrivateKey()
    var files: [String: Data] = [:]
    var asked: [String] = []

    var pem: String { "-----BEGIN PUBLIC KEY-----\n\((Data(PlantDbVerifier.prefix) + key.publicKey.rawRepresentation).base64EncodedString())\n-----END PUBLIC KEY-----\n" }

    @discardableResult
    func publish(_ version: String, schema: String = PlantDbUpdates.schema) throws -> String {
        let db = Data("data of \(version)".utf8)
        let sha = hex(SHA384.hash(data: db))
        let json = Data(#"{"schema_version": "\#(schema)", "data_version": "\#(version)", "species_count": 1, "file": "plant.db", "size": \#(db.count), "sha384": "\#(sha)"}"#.utf8)
        files["/data/plant-db/signed/manifest.json"] = json
        files["/data/plant-db/signed/manifest.sig"] = Data(try key.signature(for: json))
        files["/data/plant-db/\(sha).db"] = db
        return "/data/plant-db/\(sha).db"
    }

    func fetch(_ path: String, _ maxBytes: Int) throws -> URL {
        asked.append(path)
        guard let data = files[path], data.count <= maxBytes else { throw URLError(.fileDoesNotExist) }
        let url = FileManager.default.temporaryDirectory.appendingPathComponent("rjp-\(UUID().uuidString)")
        try data.write(to: url)
        return url
    }
}

struct PlantDbUpdatesTests {
    private let site = Site()
    private let dir: URL
    private let updates: PlantDbUpdates
    private let bundled = PlantDbManifest(schemaVersion: "3", dataVersion: "2026.12.24", speciesCount: 412, size: 1, sha384: "0")

    init() throws {
        dir = try Shared.temporaryFolder().appendingPathComponent("updates")
        updates = PlantDbUpdates(dir: dir, verifier: try PlantDbVerifier(publicKeyPem: site.pem))
    }

    private func download(_ current: PlantDbManifest? = nil, accept: @Sendable (PlantDbManifest, URL) throws -> Void = { _, _ in }) async throws -> PlantDbUpdates.Outcome {
        try await updates.download(current: current ?? bundled, from: { [site] in try site.fetch($0, $1) }, accept: accept)
    }

    private var kept: [String] { ((try? FileManager.default.contentsOfDirectory(atPath: dir.path)) ?? []).sorted() }

    @Test func aNewerReleaseIsUsedFromTheNextStart() async throws {
        try site.publish("2026.12.25")
        #expect(updates.newest(after: bundled) == nil)
        #expect(try await download() == .updated)
        let found = try #require(updates.newest(after: bundled))
        #expect(found.manifest.dataVersion == "2026.12.25")
        #expect(try Data(contentsOf: found.file) == Data("data of 2026.12.25".utf8))
        // It is not downloaded again before that start, nor after it.
        site.asked = []
        #expect(try await download() == .upToDate)
        #expect(try await download(found.manifest) == .upToDate)
        #expect(!site.asked.contains { $0.hasSuffix(".db") })
    }

    @Test func aNewerDownloadReplacesTheOneBefore() async throws {
        try site.publish("2026.12.25")
        _ = try await download()
        try site.publish("2026.12.26")
        #expect(try await download() == .updated)
        #expect(updates.newest(after: bundled)?.manifest.dataVersion == "2026.12.26")
        #expect(kept == ["2026.12.26"])
    }

    @Test func anOlderOrTheSameReleaseIsNotTaken() async throws {
        for version in ["2026.12.23", "2026.12.24"] {
            try site.publish(version)
            #expect(try await download() == .upToDate)
        }
        #expect(updates.newest(after: bundled) == nil)
    }

    @Test func anAppWithNewerDataOfItsOwnDropsTheDownload() async throws {
        try site.publish("2026.12.25")
        _ = try await download()
        var newer = bundled
        newer.dataVersion = "2026.12.25"
        #expect(updates.newest(after: newer) == nil)
        #expect(kept == [])
    }

    @Test func aReleaseWithAnotherSchemaIsNotTaken() async throws {
        try site.publish("2026.12.25", schema: "999")
        #expect(try await download() == .otherSchema)
        #expect(!site.asked.contains { $0.hasSuffix(".db") })
        // A download from before an app update that expects another schema is dropped too.
        try site.publish("2026.12.25")
        _ = try await download()
        #expect(try PlantDbUpdates(dir: dir, verifier: PlantDbVerifier(publicKeyPem: site.pem), schema: "999").newest(after: bundled) == nil)
    }

    @Test func aReleaseWithoutAValidSignatureIsNotTaken() async throws {
        try site.publish("2026.12.25")
        let path = "/data/plant-db/signed/manifest.json"
        site.files[path] = Data(String(decoding: try #require(site.files[path]), as: UTF8.self).replacingOccurrences(of: "2026.12.25", with: "2026.12.26").utf8)
        await #expect(throws: PlantDbVerificationError.self) { try await download() }
        #expect(updates.newest(after: bundled) == nil)
    }

    @Test func aBrokenDownloadLeavesNothingBehindAndIsTriedAgain() async throws {
        let path = try site.publish("2026.12.25")
        let db = try #require(site.files[path])
        var changed = db
        changed[3] = 0
        for broken in [db.prefix(5), changed] {
            site.files[path] = Data(broken)
            await #expect(throws: PlantDbVerificationError.self) { try await download() }
        }
        site.files[path] = nil
        await #expect(throws: URLError.self) { try await download() }
        #expect(kept == [])
        site.files[path] = db
        #expect(try await download() == .updated)
    }

    @Test func aDamagedOrUnfinishedDownloadIsDroppedAtTheStart() async throws {
        try site.publish("2026.12.25")
        _ = try await download()
        let folder = dir.appendingPathComponent("2026.12.25")
        try Data("x".utf8).write(to: folder.appendingPathComponent("plant.db"))
        #expect(updates.newest(after: bundled) == nil)
        #expect(kept == [])
        #expect(try await download() == .updated)
        try FileManager.default.moveItem(at: folder, to: dir.appendingPathComponent("new"))
        #expect(updates.newest(after: bundled) == nil)
        #expect(kept == [])
    }

    @Test func aReleaseThatDoesNotFitTheAppIsDownloadedOnce() async throws {
        try site.publish("2026.12.25")
        #expect(try await download { _, _ in throw CoreError("does not fit") } == .refused)
        site.asked = []
        #expect(try await download() == .refused)
        #expect(!site.asked.contains { $0.hasSuffix(".db") })
        #expect(updates.newest(after: bundled) == nil)
        try site.publish("2026.12.26")
        #expect(try await download() == .updated)
    }

    @Test func theDatabaseMustFitTheApp() throws {
        var manifest = bundled
        (manifest.schemaVersion, manifest.dataVersion) = ("5", "2026.12.25")
        func problem(_ recognised: [String], _ manifest: PlantDbManifest, _ change: String = "") throws -> String? {
            let db = try Database(path: ":memory:")
            try db.run(script: Shared.plantSchema() + """
                ;INSERT INTO db_meta VALUES ('schema_version', '5'), ('data_version', '2026.12.25');
                INSERT INTO species VALUES ('00000000-0000-5000-8000-000000000001', 'Dracaena trifasciata', NULL, NULL, NULL);
                INSERT INTO species_name VALUES ('00000000-0000-5000-8000-000000000001', 'la', 'Dracaena trifasciata', 1);
                INSERT INTO species_name VALUES ('00000000-0000-5000-8000-000000000001', 'la', 'Sansevieria trifasciata', 0);
                INSERT INTO check_text VALUES ('nl', 'a', 'b'), ('en', 'a', 'b'), ('fr', 'a', 'b'), ('de', 'a', 'b');
                """ + change)
            do {
                try PlantDb(db).requireFits(manifest, recognised: recognised)
                return nil
            } catch { return "\(error)" }
        }
        #expect(try problem(["Dracaena trifasciata"], manifest) == nil)
        #expect(try problem(["Sansevieria trifasciata"], manifest) == nil, "a former name counts")
        #expect(try problem(["Dracaena trifasciata", "Monstera deliciosa"], manifest) == "1 plants of the recognition model are missing")
        #expect(try problem([], manifest, "DELETE FROM check_text WHERE lang = 'en'") == "no plant check texts in en")
        manifest.dataVersion = "2026.12.26"
        #expect(try problem([], manifest) == "not the database of the manifest")
    }
}
