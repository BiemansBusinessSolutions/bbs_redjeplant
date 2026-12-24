import RJPCore
import RJPVision
import SwiftUI

/// Everything that lives as long as the app: the data on this phone, and where the user is.
@Observable
final class AppModel {
    @ObservationIgnored let users: UserStore
    @ObservationIgnored let plants: PlantStore
    @ObservationIgnored let identifier: PlantIdentifier
    @ObservationIgnored let cutter: PlantCutter
    @ObservationIgnored let drawings: PlantDrawings
    @ObservationIgnored let ownPhotos: OwnPhotos
    @ObservationIgnored let legal: LegalStore
    @ObservationIgnored let site: Site
    /// The shared care rules.
    @ObservationIgnored let rules: [Rule]
    @ObservationIgnored let lang = Lang.current
    @ObservationIgnored private let reminders: ReminderPlanner

    var tab = AppTab.plants
    var plantsPath: [Route] = []
    var guidePath: [Route] = []
    var settingsPath: [Route] = []

    /// Goes up with every change of the user's data, and every time the app is opened: it may be another day by then.
    private(set) var revision = 0
    /// Goes up every time the app is opened.
    private(set) var visit = 0

    /// The photo to identify. It is only in memory.
    @ObservationIgnored var photo: Data?

    init() {
        let changes = Changes()
        let storage = Self.storage()
        let site = Site()
        self.site = site
        let send: Site.Send = { try await site.send($0, maxBytes: $1) }
        users = UserStore(migrations: Bundled.folder("user-db"), file: storage.appending(path: "user.db")) { changes.tell() }
        plants = PlantStore(bundled: Bundled.folder("plant-db"), texts: Bundled.folder("checks"), storage: storage)
        identifier = PlantIdentifier(folder: Bundled.folder("identify"))
        cutter = PlantCutter(folder: Bundled.folder("cutout"))
        drawings = PlantDrawings()
        ownPhotos = OwnPhotos(users)
        legal = LegalStore(file: storage.appending(path: "legal.json"), send: send)
        rules = Bundled.files("care-rules").flatMap { (try? CareEngine.parseRules(Data(contentsOf: $0))) ?? [] }
        precondition(!rules.isEmpty, "no care rules in the app")
        reminders = ReminderPlanner(users: users, plants: plants, lang: lang)
        changes.listen { [weak self] in self?.changed() }
    }

    /// The folder for the user's data and downloads: on this phone only, not in a backup of it.
    private static func storage() -> URL {
        var folder = URL.applicationSupportDirectory.appending(path: "RedJePlant", directoryHint: .isDirectory)
        // Readable from the first unlock after a start: reminders are planned while the phone is locked too.
        try? FileManager.default.createDirectory(
            at: folder, withIntermediateDirectories: true, attributes: [.protectionKey: FileProtectionType.completeUntilFirstUserAuthentication],
        )
        var values = URLResourceValues()
        values.isExcludedFromBackup = true
        try? folder.setResourceValues(values)
        return folder
    }

    private func changed() {
        revision += 1
        reminders.plan()
    }

    /// The app came on the screen.
    func opened() {
        visit += 1
        revision += 1
        reminders.plan()
        Task { [plants, identifier, site] in
            await plants.checkDaily({ try await site.send($0, maxBytes: $1) }, recognised: { try await identifier.species })
        }
    }

    /// Opens a screen on top of the current one.
    func open(_ route: Route) {
        switch tab {
        case .plants: plantsPath.append(route)
        case .guide: guidePath.append(route)
        case .settings: settingsPath.append(route)
        }
    }

    /// Finds out which plant is on this photo.
    func identify(_ photo: Data) {
        self.photo = photo
        open(.identify)
    }

    func back() {
        switch tab {
        case .plants: _ = plantsPath.popLast()
        case .guide: _ = guidePath.popLast()
        case .settings: _ = settingsPath.popLast()
        }
    }

    /// Shows a new plant under the My plants tab, with that tab's list below it.
    func openNew(_ plantId: String) {
        if tab == .guide { guidePath = [] }
        tab = .plants
        plantsPath = [.plant(plantId)]
    }

    /// Adds a plant of this species to My plants and opens it.
    func addPlant(_ speciesId: String?, nickname: String? = nil) async throws {
        openNew(try await users.write { try $0.addPlant(speciesId: speciesId, nickname: nickname) })
    }

    var today: LocalDate { LocalDate(Date(), in: .current) }
}

/// Tells about changes in the user DB, which come from its own thread.
private nonisolated final class Changes: Sendable {
    private let (stream, source) = AsyncStream.makeStream(of: Void.self, bufferingPolicy: .bufferingNewest(1))

    func tell() { source.yield() }

    @MainActor func listen(_ act: @escaping @MainActor () -> Void) {
        Task { @MainActor [stream] in for await _ in stream { act() } }
    }
}

/// What scripts/resources.py puts in the app.
nonisolated enum Bundled {
    static func folder(_ name: String) -> URL { Bundle.main.bundleURL.appending(path: name, directoryHint: .isDirectory) }

    static func files(_ name: String) -> [URL] {
        ((try? FileManager.default.contentsOfDirectory(at: folder(name), includingPropertiesForKeys: nil)) ?? []).sorted { $0.lastPathComponent < $1.lastPathComponent }
    }

    static func data(_ path: String) -> Data {
        guard let data = try? Data(contentsOf: Bundle.main.bundleURL.appending(path: path)) else { fatalError("no \(path) in the app") }
        return data
    }

    static func json(_ path: String) -> JSON {
        guard let json = try? JSON.parse(data(path)) else { fatalError("\(path) is broken") }
        return json
    }
}
