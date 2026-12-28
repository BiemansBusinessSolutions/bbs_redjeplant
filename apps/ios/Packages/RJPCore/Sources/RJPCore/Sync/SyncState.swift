import Foundation
import Observation

/// Where the code and its keys are kept: the best place the system has for a secret. A test has its own.
public protocol SyncSecrets: Sendable {
    func read() throws -> Data?
    /// Nil removes it.
    func write(_ secret: Data?) throws
}

/// Sync on this device: whether it is on, with which code, and when a round runs (shared/sync/SPEC.md §5, §7 and §8).
/// A port of apps/web/src/lib/sync/state.svelte.ts.
@MainActor @Observable
public final class SyncState {
    public enum Status: Sendable { case loading, off, on }
    /// What the user has to do something about; an error of the network solves itself.
    public enum Attention: Sendable { case removed, gone, lapsed, full }

    private struct Secret: Codable {
        let code: Data
        let root: Data
        /// The token of the garden this one takes over from.
        var old: String?
    }

    public private(set) var status = Status.loading
    /// The code, as 14 bytes.
    public private(set) var code: Data?
    /// Whether the user said to have kept the code. Until then there is nothing to pay or to sync.
    public private(set) var kept = false
    /// What the server last said.
    public private(set) var garden: Garden?
    /// All devices of the garden, this one first; empty until the server told.
    public private(set) var devices: [Device] = []
    /// Another device removed this one.
    public private(set) var removed = false
    public private(set) var running = false
    /// Why the last round failed: a code of the server, `offline` or `unexpected`.
    public private(set) var problem: String?
    public private(set) var last: Date?

    /// Waits this long after a change, so that a few in a row go together.
    public nonisolated static let afterChange = 4.0
    /// After an error, and then ever longer.
    private nonisolated static let retry = 30.0
    /// Stopping does not wait longer than this for the server.
    private nonisolated static let goodbye = 4.0

    @ObservationIgnored private let users: UserStore
    @ObservationIgnored private let secrets: any SyncSecrets
    @ObservationIgnored private let send: Site.Send
    @ObservationIgnored private let derive: @Sendable (Data) throws -> Data
    /// What the other devices call this one.
    @ObservationIgnored private let name: String
    @ObservationIgnored private var secret: Secret?
    /// The id of this device in the garden.
    @ObservationIgnored private var device = ""
    @ObservationIgnored private(set) var keys: GardenKeys?
    @ObservationIgnored private var round: Task<Void, Never>?
    @ObservationIgnored private var again = false
    @ObservationIgnored private var timer: Task<Void, Never>?
    @ObservationIgnored private var failures = 0

    /// `derive` is only for tests: the real one is slow on purpose.
    public init(users: UserStore, secrets: any SyncSecrets, name: String, send: @escaping Site.Send, derive: @escaping @Sendable (Data) throws -> Data = GardenKeys.root) {
        (self.users, self.secrets, self.name, self.send, self.derive) = (users, secrets, name, send, derive)
    }

    public var attention: Attention? {
        if status == .off && removed { return .removed }
        guard status == .on else { return nil }
        return problem == "unknown_garden" ? .gone : problem == "full" ? .full : garden?.subscription.state == .lapsed ? .lapsed : nil
    }

    /// To pay as this garden; nil when sync is off.
    public var api: SyncApi? { keys.map { SyncApi(token: $0.token(of: device), send: send) } }

    /// A change waits to be pushed.
    public var waiting: Bool { timer != nil }

    /// Reads how it was left; call it again as long as `status` is `loading`. The keychain can outlive the app; what it has without our own data is removed.
    public func load() async {
        guard status == .loading else { return }
        let settings: [SyncSetting: String], found: Data?
        do {
            settings = try await users.read { try $0.syncSettings() }
            found = try settings[.kept] == nil ? nil : secrets.read()
        } catch {
            // Not readable now, such as before the first unlock. It must not look as if sync is off: a new code would replace this one.
            return
        }
        guard let found else {
            try? secrets.write(nil)
            use(nil, nil)
            removed = settings[.removed] == "1"
            return
        }
        do {
            let secret = try JSONDecoder().decode(Secret.self, from: found)
            let keys = try GardenKeys(root: secret.root)
            // Sync that started before devices had an id.
            device = settings[.device] ?? Device.newId()
            if settings[.device] == nil { try await users.merge { [device] in try $0.setSync([.device: device]) } }
            use(secret, keys)
            kept = settings[.kept] == "1"
            last = settings[.last].flatMap { try? Date($0, strategy: .iso8601) }
        } catch {
            use(nil, nil)
        }
    }

    private func use(_ secret: Secret?, _ keys: GardenKeys?) {
        (self.secret, self.keys, code) = (secret, keys, secret?.code)
        (kept, garden, problem, last, failures, devices, removed) = (false, nil, nil, nil, 0, [], false)
        status = secret == nil ? .off : .on
    }

    @concurrent private nonisolated func open(_ code: Data) async throws -> (root: Data, keys: GardenKeys, api: SyncApi) {
        let root = try derive(code)
        let keys = try GardenKeys(root: root)
        return (root, keys, SyncApi(token: keys.token, send: send))
    }

    /// Ends the round that runs, and keeps others from starting, while the garden changes.
    private func alone<T>(_ block: () async throws -> T) async throws -> T {
        calm()
        while let round { await round.value }
        let (stream, gate) = AsyncStream.makeStream(of: Void.self)
        round = Task { for await _ in stream {} }
        defer {
            round = nil
            gate.finish()
            if again { soon(0) }
        }
        return try await block()
    }

    /// A new garden with a new code. Nothing leaves the device before there is a subscription.
    public func start() async throws {
        try await alone {
            let code = PlantCode.random()
            let (root, keys, api) = try await open(code)
            let garden = try await api.create()
            try await change(to: Secret(code: code, root: root), keys, kept: false, device: Device.newId())
            self.garden = garden
        }
    }

    /// Looks whether there is a garden with this code. Throws a `SyncError` `unknown_garden` when there is none.
    public func find(_ code: Data) async throws -> Garden { try await open(code).api.garden() }

    /// Puts the plants on this device and those of a garden together.
    public func join(_ code: Data) async throws {
        try await alone {
            let (root, keys, api) = try await open(code)
            let garden = try await api.garden()
            try await change(to: Secret(code: code, root: root), keys, kept: true, device: Device.newId())
            self.garden = garden
        }
        await sync()
    }

    public func keep() async throws {
        try await users.merge { try $0.setSync([.kept: "1"]) }
        kept = true
        await sync()
    }

    /// Another code for the same plants, and the subscription goes along. Other devices need the new code after this.
    public func replace() async throws {
        await sync()
        if let problem { throw SyncError(problem) }
        guard garden?.subscription.state == .active, let old = keys?.token else { throw SyncError("subscription_required") }
        try await alone {
            let code = PlantCode.random()
            let (root, keys, api) = try await open(code)
            _ = try await api.create()
            // From here the new code is safe on this device; every round first finishes the move.
            try await change(to: Secret(code: code, root: root, old: old), keys, kept: false, device: device)
        }
        await sync()
    }

    /// Only this device stops; its plants stay, and so does the garden.
    public func stop() async throws {
        try await alone {
            if let api {
                await withTaskGroup { [device] group in
                    group.addTask { try? await api.removeDevice(device) }
                    group.addTask { try? await Task.sleep(for: .seconds(Self.goodbye)) }
                    await group.next()
                    group.cancelAll()
                }
            }
            try await change(to: nil, nil)
        }
    }

    /// Shuts out another device: it forgets the code as soon as it asks the server something.
    public func remove(_ id: String) async throws {
        try await api?.removeDevice(id)
        devices.removeAll { $0.id == id }
    }

    /// Gives the code to a new device that showed its public key in a QR code.
    public func answer(_ publicKey: Data) async throws {
        guard let api, let code else { return }
        try await api.answerPairing(Pairing.id(publicKey), Pairing.seal(code, for: publicKey))
        // By then it is in the list.
        soon(10)
    }

    /// What another device sent for this pairing: the code, or nil as long as there is nothing. Without a connection there is nothing.
    public func received(_ pairing: Pairing) async throws -> Data? {
        try (try? await SyncApi(token: "", send: send).pairing(Pairing.id(pairing.publicKey))).map(pairing.open)
    }

    /// The user read that this device was removed.
    public func seen() async {
        guard removed else { return }
        removed = false
        try? await users.merge { try $0.setSync([.removed: nil]) }
    }

    /// Deletes what is on the server, and stops. The plants stay on every device.
    public func delete() async throws {
        try await alone {
            if let old = secret?.old { try await ignoreGone { try await SyncApi(token: old, send: send).delete() } }
            if let api { try await ignoreGone { try await api.delete() } }
            try await change(to: nil, nil)
        }
    }

    /// False when there is no such garden any more.
    @discardableResult
    private func ignoreGone(_ request: () async throws -> Void) async throws -> Bool {
        do {
            try await request()
            return true
        } catch let error as SyncError where error.code == "unknown_garden" {
            return false
        }
    }

    private func change(to secret: Secret?, _ keys: GardenKeys?, kept: Bool = false, device: String? = nil, removed: Bool = false) async throws {
        // Sync is on when both the secret and the setting are there. In this order a crash halfway leaves it as it was, or off.
        if let secret { try secrets.write(JSONEncoder().encode(secret)) }
        try await users.merge { try $0.syncStartOver([.kept: secret == nil ? nil : kept ? "1" : "0", .last: nil, .device: device, .removed: removed ? "1" : nil]) }
        if secret == nil { try secrets.write(nil) }
        self.device = device ?? ""
        use(secret, keys)
        (self.kept, self.removed) = (kept, removed)
    }

    /// Paying knows it first.
    public func paid(_ subscription: Subscription) {
        garden?.subscription = subscription
        Task { await sync() }
    }

    // MARK: When a round runs

    /// One round, now. When one runs already, another follows it, because that one may have missed the last change. Never throws.
    public func sync() async {
        guard status == .on else { return }
        if let round {
            again = true
            return await round.value
        }
        calm()
        running = true
        let task = Task {
            await run()
            round = nil
            running = false
        }
        round = task
        await task.value
    }

    private func run() async {
        do {
            repeat {
                again = false
                try await once()
            } while again
            (problem, failures) = (nil, 0)
            let now = Date()
            last = now
            try await users.merge { try $0.setSync([.last: now.formatted(.iso8601)]) }
        } catch {
            again = false
            if (error as? SyncError)?.code == "device_removed" {
                do { return try await change(to: nil, nil, removed: true) } catch {}
            }
            problem = (error as? SyncError)?.code ?? "unexpected"
            if attention != .gone {
                soon(Self.retry * Double(1 << min(failures, 5)))
                failures += 1
            }
        }
    }

    private func once() async throws {
        guard let keys, let api else { return }
        // The garden that this one takes over from may be gone already, when the last answer got lost.
        if let old = secret?.old, try await !ignoreGone({ try await api.takeOver(from: old) }) { try forgetOld() }
        garden = try await SyncEngine(users: users, api: api, keys: keys).round { try await self.greet(api, keys, $0) }
        if let old = secret?.old, garden?.subscription.state == .active {
            try await ignoreGone { try await SyncApi(token: old, send: send).delete() }
            try forgetOld()
        }
    }

    /// Reads who else is there, and tells the others about this device when that changed or was another day.
    private func greet(_ api: SyncApi, _ keys: GardenKeys, _ garden: Garden) async throws {
        let own = Device(id: device, name: name, app: "ios", seen: LocalDate(Date(), in: .current))
        let said = garden.devices[device].flatMap { try? Device(id: device, json: keys.openDevice(device, $0)) }
        if said != own {
            // The plants matter more than the list.
            do { try await api.describeDevice(keys.sealDevice(device, own.json)) } catch { if error.code == "device_removed" { throw error } }
        }
        devices = Device.all(garden, keys, own: own)
    }

    private func forgetOld() throws {
        secret?.old = nil
        if let secret { try secrets.write(JSONEncoder().encode(secret)) }
    }

    private func calm() {
        timer?.cancel()
        timer = nil
    }

    /// A round after a while; a later call moves it.
    public func soon(_ seconds: Double = afterChange) {
        calm()
        guard status == .on else { return }
        timer = Task {
            try? await Task.sleep(for: .seconds(seconds))
            if Task.isCancelled { return }
            timer = nil
            await sync()
        }
    }
}
