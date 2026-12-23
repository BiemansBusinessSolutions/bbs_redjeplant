import Foundation

/// A plant DB that was downloaded, checked and put in place.
public struct DownloadedPlantDb: Sendable {
    public let manifest: PlantDbManifest
    public let file: URL
}

/// Plant-DB releases that came after the app itself (ADR 0021). Each is a folder in `dir`, named after its data version, that
/// gets its name only when everything in it has been checked. A new release is used from the next start of the app, so the
/// data never changes under an open screen.
public struct PlantDbUpdates: Sendable {
    /// The schema_version (data/pipeline/build.py) this app was made for. Raise it together with the code that reads the new schema.
    public static let schema = "4"
    private static let path = "/data/plant-db"

    /// Downloads a file of the site, by its path, to a place of its own; never more than so many bytes. Anything else than
    /// the file itself is an error.
    public typealias Source = @Sendable (_ path: String, _ maxBytes: Int) async throws -> URL

    public enum Outcome: String, Sendable { case upToDate, updated, otherSchema, refused }

    private let dir: URL
    private let verifier: PlantDbVerifier
    private let schema: String
    private var files: FileManager { .default }

    public init(dir: URL, verifier: PlantDbVerifier, schema: String = PlantDbUpdates.schema) { (self.dir, self.verifier, self.schema) = (dir, verifier, schema) }

    private func isFolder(_ url: URL) -> Bool {
        var folder: ObjCBool = false
        return files.fileExists(atPath: url.path, isDirectory: &folder) && folder.boolValue
    }

    /// The newest download that is newer than the `bundled` release, checked again, or nil. Everything else is deleted, so
    /// only call this before a download is opened.
    public func newest(after bundled: PlantDbManifest) -> DownloadedPlantDb? {
        let folders = ((try? files.contentsOfDirectory(atPath: dir.path)) ?? []).sorted(by: >).map { dir.appendingPathComponent($0) }.filter(isFolder)
        var found: DownloadedPlantDb?
        for folder in folders {
            if found == nil, let one = try? check(folder), one.manifest.dataVersion == folder.lastPathComponent, usable(one.manifest),
               one.manifest.dataVersion > bundled.dataVersion {
                found = one
            } else {
                try? files.removeItem(at: folder)
            }
        }
        return found
    }

    /// Downloads the release on the site if it is newer than `current`. `accept` gets the checked file and throws when the app
    /// can't work with it; that release is then not downloaded again. Without a connection this throws what `source` throws.
    public func download(current: PlantDbManifest, from source: Source, accept: @Sendable (PlantDbManifest, URL) throws -> Void) async throws -> Outcome {
        func small(_ name: String) async throws -> Data {
            let file = try await source("\(Self.path)/signed/\(name)", 64 * 1024)
            defer { try? files.removeItem(at: file) }
            return try Data(contentsOf: file)
        }
        let json = try await small("manifest.json")
        let signature = try await small("manifest.sig")
        let manifest = try verifier.verifyManifest(json, signature: signature)
        // An older release has a valid signature too, so the version decides.
        guard manifest.dataVersion > current.dataVersion else { return .upToDate }
        guard usable(manifest) else { return .otherSchema }
        if isFolder(dir.appendingPathComponent(manifest.dataVersion)) { return .upToDate }
        let refused = dir.appendingPathComponent("refused")
        if (try? String(contentsOf: refused, encoding: .utf8)) == manifest.sha384 { return .refused }

        let new = dir.appendingPathComponent("new")
        try? files.removeItem(at: new)
        try files.createDirectory(at: new, withIntermediateDirectories: true)
        defer { try? files.removeItem(at: new) }
        try json.write(to: new.appendingPathComponent("manifest.json"))
        try signature.write(to: new.appendingPathComponent("manifest.sig"))
        let db = new.appendingPathComponent("plant.db")
        try files.moveItem(at: try await source("\(Self.path)/\(manifest.sha384).db", manifest.size), to: db)
        try verifier.verifyDatabase(manifest, db)
        do {
            try accept(manifest, db)
        } catch {
            try manifest.sha384.write(to: refused, atomically: true, encoding: .utf8)
            return .refused
        }
        try files.moveItem(at: new, to: dir.appendingPathComponent(manifest.dataVersion))
        return .updated
    }

    private func check(_ folder: URL) throws -> DownloadedPlantDb {
        func read(_ name: String) throws -> Data { try Data(contentsOf: folder.appendingPathComponent(name)) }
        let manifest = try verifier.verifyManifest(read("manifest.json"), signature: read("manifest.sig"))
        let db = folder.appendingPathComponent("plant.db")
        try verifier.verifyDatabase(manifest, db)
        return DownloadedPlantDb(manifest: manifest, file: db)
    }

    private func usable(_ manifest: PlantDbManifest) -> Bool {
        manifest.schemaVersion == schema && manifest.dataVersion.wholeMatch(of: /[0-9]{4}\.[0-9]{2}\.[0-9]{2}/) != nil
    }
}

extension PlantDb {
    /// Throws when a downloaded database does not fit this app: it is another release than its manifest says, a plant that the
    /// recognition model knows is missing, or the plant check has no texts.
    public func requireFits(_ manifest: PlantDbManifest, recognised: [String]) throws {
        let meta = try meta()
        try require(meta["data_version"] == manifest.dataVersion && meta["schema_version"] == manifest.schemaVersion, "not the database of the manifest")
        let missing = recognised.count - (try named(recognised, .nl)).count
        try require(missing == 0, "\(missing) plants of the recognition model are missing")
        for lang in Lang.allCases where try checkTexts(lang).isEmpty { throw CoreError("no plant check texts in \(lang.rawValue)") }
    }
}
