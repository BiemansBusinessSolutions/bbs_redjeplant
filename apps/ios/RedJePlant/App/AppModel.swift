import BackgroundTasks
import Network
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
    @ObservationIgnored let swings = Swings()
    @ObservationIgnored let legal: LegalStore
    @ObservationIgnored let photoVotes: PhotoVotes
    @ObservationIgnored let guidePhotos: GuidePhotos
    @ObservationIgnored let site: Site
    @ObservationIgnored let sync: SyncState
    @ObservationIgnored let shop: Shop
    /// The names that plant codes are made of.
    @ObservationIgnored let plantCode: PlantCode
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

    /// A link with a plant code, or with the key of a new device, that was just opened.
    var codeLink: String?

    @ObservationIgnored private var connected = true
    @ObservationIgnored private var started: Task<Void, Never>?

    init() {
        let changes = Changes()
        let storage = Self.storage()
        let site = Site()
        self.site = site
        let send: Site.Send = { try await site.send($0, maxBytes: $1) }
        users = UserStore(migrations: Bundled.folder("user-db"), file: storage.appending(path: "user.db")) { changes.tell($0) }
        plants = PlantStore(bundled: Bundled.folder("plant-db"), texts: Bundled.folder("checks"), storage: storage)
        identifier = PlantIdentifier(folder: Bundled.folder("identify"))
        cutter = PlantCutter(folder: Bundled.folder("cutout"))
        drawings = PlantDrawings()
        ownPhotos = OwnPhotos(users)
        legal = LegalStore(file: storage.appending(path: "legal.json"), send: send)
        photoVotes = PhotoVotes(file: storage.appending(path: "photo-votes.json"), send: send)
        guidePhotos = GuidePhotos(folder: .cachesDirectory.appending(path: "guide-photos"), send: send)
        rules = Bundled.files("care-rules").flatMap { (try? CareEngine.parseRules(Data(contentsOf: $0))) ?? [] }
        precondition(!rules.isEmpty, "no care rules in the app")
        guard let codes = try? PlantCode(list: String(decoding: Bundled.data("sync/plants.txt"), as: UTF8.self)) else { fatalError("plants.txt is broken") }
        plantCode = codes
        var syncSend = send
        #if DEBUG
        // The round through the app never makes gardens on the real server.
        if ProcessInfo.processInfo.arguments.contains("-fakeSync") { syncSend = FakeGardens().send }
        #endif
        sync = SyncState(users: users, secrets: Keychain(), name: UIDevice.current.localizedModel, send: syncSend)
        shop = Shop(sync: sync)
        reminders = ReminderPlanner(users: users, plants: plants, lang: lang)
        changes.listen { [weak self] in self?.changed($0) }
        started = Task { [sync, shop] in
            await sync.load()
            shop.listen()
        }
        watchConnection()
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

    private func changed(_ change: UserStore.Change) {
        revision += 1
        reminders.plan()
        // What sync brings needs no round of its own.
        if change == .here { sync.soon() }
    }

    /// Syncs again as soon as there is a connection.
    private func watchConnection() {
        Task { [weak self] in
            for await path in NWPathMonitor() {
                guard let self else { return }
                let now = path.status == .satisfied
                if now && !connected { await sync.sync() }
                connected = now
            }
        }
    }

    /// The app goes to the background: a change that still waits goes out now, and tomorrow's round is asked for.
    func left() {
        guard sync.status == .on else { return }
        let request = BGAppRefreshTaskRequest(identifier: Self.dailyRound)
        // Before the notification of nine o'clock, so that it knows what other devices did.
        request.earliestBeginDate = Calendar.current.nextDate(after: .now, matching: DateComponents(hour: 5), matchingPolicy: .nextTime)
        try? BGTaskScheduler.shared.submit(request)
        guard sync.waiting else { return }
        let task = UIApplication.shared.beginBackgroundTask()
        Task {
            await sync.sync()
            UIApplication.shared.endBackgroundTask(task)
        }
    }

    static let dailyRound = "nl.redjeplant.app.sync"

    /// In the background, once a day when the system finds it a good moment.
    func daily() async {
        await started?.value
        await sync.sync()
        await reminders.plan().value
        left()
    }

    /// A link to the site: only the one for sync means something here.
    func opened(_ url: URL) {
        guard url.host() == "redjeplant.nl", url.path() == "/sync", url.fragment() != nil else { return }
        codeLink = url.absoluteString
        tab = .settings
        settingsPath = [.sync]
    }

    /// The app came on the screen.
    func opened() {
        visit += 1
        revision += 1
        reminders.plan()
        Task { [started, sync] in
            await started?.value
            // The app can have started in the background before the phone was unlocked.
            await sync.load()
            await sync.sync()
        }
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
    private let (stream, source) = AsyncStream.makeStream(of: UserStore.Change.self, bufferingPolicy: .bufferingNewest(8))

    func tell(_ change: UserStore.Change) { source.yield(change) }

    @MainActor func listen(_ act: @escaping @MainActor (UserStore.Change) -> Void) {
        Task { @MainActor [stream] in for await change in stream { act(change) } }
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
