import Foundation
#if canImport(FoundationNetworking)
import FoundationNetworking
#endif

/// The read-only plant DB. The app comes with a signed release; its ML-DSA-65 signature and its SHA-384 are checked at every
/// start. A newer release that was downloaded (ADR 0021) goes before it.
public actor PlantStore {
    private struct Opened {
        let manifest: PlantDbManifest
        let db: PlantDb
        let downloaded: Bool
    }

    private let bundled: URL
    private let texts: URL
    private let storage: URL
    private var opened: Opened?

    /// `bundled` holds plant.db, manifest.json, manifest.sig and the public key; `texts` the app's own texts of the plant
    /// check; `storage` is where downloads go.
    public init(bundled: URL, texts: URL, storage: URL) { (self.bundled, self.texts, self.storage) = (bundled, texts, storage) }

    private func verifier() throws -> PlantDbVerifier {
        try PlantDbVerifier(publicKeyPem: String(contentsOf: bundled.appendingPathComponent("plant-db-mldsa65.pub.pem"), encoding: .utf8))
    }

    private func updates() throws -> PlantDbUpdates { try PlantDbUpdates(dir: storage.appendingPathComponent("plant-db-updates"), verifier: verifier()) }

    private func open() throws -> Opened {
        if let opened { return opened }
        func read(_ name: String) throws -> Data { try Data(contentsOf: bundled.appendingPathComponent(name)) }
        let manifest = try verifier().verifyManifest(read("manifest.json"), signature: read("manifest.sig"))
        let now: Opened
        if let newer = try updates().newest(after: manifest), let db = try? PlantDb(file: newer.file) {
            now = Opened(manifest: newer.manifest, db: db, downloaded: true)
        } else {
            let file = bundled.appendingPathComponent("plant.db")
            try verifier().verifyDatabase(manifest, file)
            now = Opened(manifest: manifest, db: try PlantDb(file: file), downloaded: false)
        }
        opened = now
        return now
    }

    public func use<T: Sendable>(_ block: @Sendable (PlantDb) throws -> T) throws -> T { try block(open().db) }

    /// The version of the plant data in use.
    public var dataVersion: String { get throws { try open().manifest.dataVersion } }

    /// The words of the plant check: from the plant data when that was downloaded, otherwise from the app.
    public func checkTexts(_ lang: Lang) throws -> CheckTexts {
        let now = try open()
        if now.downloaded { return try CheckTexts(now.db.checkTexts(lang)) }
        return try CheckTexts(json: Data(contentsOf: texts.appendingPathComponent("checks.\(lang.rawValue).json")))
    }

    // MARK: Newer data

    /// Its date is the moment of the last check.
    private var checked: URL { storage.appendingPathComponent("plant-db-checked") }
    private var checking = false

    /// Looks for newer plant data on the site, at most once a day. The app works with it from its next start. If anything goes
    /// wrong, the app keeps the data it has. `recognised` are the plants that the recognition model knows.
    @discardableResult
    public func checkDaily(_ send: @escaping Site.Send, recognised: @Sendable () async throws -> [String]) async -> PlantDbUpdates.Outcome? {
        if checking { return nil }
        checking = true
        defer { checking = false }
        let last = try? FileManager.default.attributesOfItem(atPath: checked.path)[.modificationDate] as? Date
        if let last, (0..<86_400).contains(Date().timeIntervalSince(last)) { return nil }
        do {
            let outcome = try await update(send, recognised: recognised())
            markChecked()
            return outcome
        } catch is Site.Unreachable {
            return nil // Again the next time the app opens.
        } catch is CancellationError {
            return nil
        } catch {
            markChecked()
            return nil
        }
    }

    func update(_ send: @escaping Site.Send, recognised: [String]) async throws -> PlantDbUpdates.Outcome {
        let current = try open().manifest
        return try await updates().download(current: current, from: { path, maxBytes in
            guard let url = URL(string: Site.url + path) else { throw CoreError("not an address: \(path)") }
            var request = URLRequest(url: url)
            request.setValue("application/json, application/octet-stream", forHTTPHeaderField: "Accept")
            let answer = try await send(request, maxBytes)
            guard answer.status == 200 else { throw Site.Unreachable() }
            let file = FileManager.default.temporaryDirectory.appendingPathComponent(UUID().uuidString)
            try answer.body.write(to: file)
            return file
        }, accept: { manifest, file in try PlantDb(file: file).requireFits(manifest, recognised: recognised) })
    }

    private func markChecked() {
        try? FileManager.default.createDirectory(at: storage, withIntermediateDirectories: true)
        try? Data().write(to: checked)
    }
}
