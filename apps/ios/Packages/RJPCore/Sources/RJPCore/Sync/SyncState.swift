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
    public enum Attention: Sendable { case gone, lapsed, full }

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
    public private(set) var running = false
    /// Why the last round failed: a code of the server, `offline` or `unexpected`.
    public private(set) var problem: String?
    public private(set) var last: Date?

    /// Waits this long after a change, so that a few in a row go together.
    public nonisolated static let afterChange = 4.0
    /// After an error, and then ever longer.
    private nonisolated static let retry = 30.0

    @ObservationIgnored private let users: UserStore
    @ObservationIgnored private let secrets: any SyncSecrets
    @ObservationIgnored private let send: Site.Send
    @ObservationIgnored private let derive: @Sendable (Data) throws -> Data
    @ObservationIgnored private var secret: Secret?
    @ObservationIgnored private(set) var keys: GardenKeys?
    @ObservationIgnored private var round: Task<Void, Never>?
    @ObservationIgnored private var again = false
    @ObservationIgnored private var timer: Task<Void, Never>?
    @ObservationIgnored private var failures = 0

    /// `derive` is only for tests: the real one is slow on purpose.
    public init(users: UserStore, secrets: any SyncSecrets, send: @escaping Site.Send, derive: @escaping @Sendable (Data) throws -> Data = GardenKeys.root) {
        (self.users, self.secrets, self.send, self.derive) = (users, secrets, send, derive)
    }

    public var attention: Attention? {
        guard status == .on else { return nil }
        return problem == "unknown_garden" ? .gone : problem == "full" ? .full : garden?.subscription.state == .lapsed ? .lapsed : nil
    }

    /// To pay as this garden; nil when sync is off.
    public var api: SyncApi? { keys.map { SyncApi(token: $0.token, send: send) } }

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
            return use(nil, nil)
        }
        do {
            let secret = try JSONDecoder().decode(Secret.self, from: found)
            let keys = try GardenKeys(root: secret.root)
            use(secret, keys)
            kept = settings[.kept] == "1"
            last = settings[.last].flatMap { try? Date($0, strategy: .iso8601) }
        } catch {
            use(nil, nil)
        }
    }

    private func use(_ secret: Secret?, _ keys: GardenKeys?) {
        (self.secret, self.keys, code) = (secret, keys, secret?.code)
        (kept, garden, problem, last, failures) = (false, nil, nil, nil, 0)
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
            try await change(to: Secret(code: code, root: root), keys, kept: false)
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
            try await change(to: Secret(code: code, root: root), keys, kept: true)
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
            try await change(to: Secret(code: code, root: root, old: old), keys, kept: false)
        }
        await sync()
    }

    /// Only this device stops; its plants stay, and so does the garden.
    public func stop() async throws { try await alone { try await change(to: nil, nil, kept: false) } }

    /// Deletes what is on the server, and stops. The plants stay on every device.
    public func delete() async throws {
        try await alone {
            if let old = secret?.old { try await ignoreGone { try await SyncApi(token: old, send: send).delete() } }
            if let api { try await ignoreGone { try await api.delete() } }
            try await change(to: nil, nil, kept: false)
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

    private func change(to secret: Secret?, _ keys: GardenKeys?, kept: Bool) async throws {
        // Sync is on when both the secret and the setting are there. In this order a crash halfway leaves it as it was, or off.
        if let secret { try secrets.write(JSONEncoder().encode(secret)) }
        try await users.merge { try $0.syncStartOver([.kept: secret == nil ? nil : kept ? "1" : "0", .last: nil]) }
        if secret == nil { try secrets.write(nil) }
        use(secret, keys)
        self.kept = kept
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
        garden = try await SyncEngine(users: users, api: api, keys: keys).round()
        if let old = secret?.old, garden?.subscription.state == .active {
            try await ignoreGone { try await SyncApi(token: old, send: send).delete() }
            try forgetOld()
        }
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
