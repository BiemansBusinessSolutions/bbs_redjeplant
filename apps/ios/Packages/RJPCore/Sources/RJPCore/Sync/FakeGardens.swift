#if DEBUG
import Foundation
import Synchronization
#if canImport(FoundationNetworking)
import FoundationNetworking
#endif

/// The sync API in memory, with the rules of server/site/src (shared/sync/SPEC.md §4). Like apps/web/test/helpers/sync-server.ts.
/// For the tests, and for the round through the app (`-fakeSync`). It is not in a release.
public final class FakeGardens: Sendable {
    struct Record { var seq: Int, version: Int, data: String }
    struct One {
        let secret: String
        var epoch = UUID().uuidString.lowercased()
        var ref = UUID().uuidString.lowercased()
        var seq = 0
        var state = Subscription.State.none
        var renews = false
        var provider: Subscription.Provider?
        var until: String?
        var records: [String: Record] = [:]
        var photos: [String: Data] = [:]
        /// What each device said about itself; an empty text when it was removed.
        var devices: [String: String] = [:]
    }
    struct State {
        var gardens: [String: One] = [:]
        /// Codes that wait for a new device.
        var pairs: [String: String] = [:]
        var offline = false
        /// Every request, as `METHOD path`.
        var log: [String] = []
        /// Drops the answer to the next request of this kind, after handling it.
        var dropAnswerTo: String?
        /// Runs once, before the first request of this kind is handled.
        var before: (request: String, act: @Sendable () async throws -> Void)?
    }
    let state = Mutex(State())

    public init() {}

    static func id(_ token: String) -> String { String(token.split(separator: ".")[1]) }
    subscript(token: String) -> One? {
        get { state.withLock { $0.gardens[Self.id(token)] } }
        set { state.withLock { $0.gardens[Self.id(token)] = newValue } }
    }
    func pay(_ token: String) { self[token]?.state = .active }

    @Sendable public func send(_ request: URLRequest, _ maxBytes: Int) async throws -> Site.Answer {
        let url = request.url!
        let kind = "\(request.httpMethod!) \(url.path.replacingOccurrences(of: "/v1/sync/", with: ""))"
        let first = state.withLock { s -> (@Sendable () async throws -> Void)? in
            if s.offline { return nil }
            s.log.append(kind)
            guard let before = s.before, kind.hasPrefix(before.request) else { return nil }
            s.before = nil
            return before.act
        }
        if state.withLock({ $0.offline }) { throw Site.Unreachable() }
        try await first?()
        let query = URLComponents(url: url, resolvingAgainstBaseURL: false)!.queryItems ?? []
        let (status, body) = state.withLock { handle(&$0, kind, query, request.value(forHTTPHeaderField: "Authorization") ?? "", request.httpBody) }
        if state.withLock({ s in s.dropAnswerTo == kind && { s.dropAnswerTo = nil; return true }() }) { throw Site.Unreachable() }
        return Site.Answer(status: status, body: body)
    }

    private func handle(_ s: inout State, _ request: String, _ query: [URLQueryItem], _ auth: String, _ raw: Data?) -> (Int, Data) {
        func json(_ status: Int, _ body: [String: JSON]) -> (Int, Data) { (status, Data(JSON.object(body).text.utf8)) }
        func error(_ status: Int, _ code: String) -> (Int, Data) { json(status, ["error": .string(code)]) }
        let last = String(request.split(separator: "/").last!)
        if request.hasPrefix("GET pair/") { return json(200, ["data": s.pairs[last].map(JSON.string) ?? .null]) }
        let parts = auth.split(separator: ".").map(String.init)
        let device = parts.count > 3 ? parts[3] : nil
        let id = parts[1]
        if request == "PUT garden", s.gardens[id] == nil { s.gardens[id] = One(secret: parts[2]) }
        guard var g = s.gardens[id], g.secret == parts[2] else { return error(401, "unknown_garden") }
        if let device, g.devices[device] == "" { return error(401, "device_removed") }
        defer { if s.gardens[id] != nil { s.gardens[id] = g } }
        let body = raw.flatMap { try? JSON.parse($0) }
        func info() -> (Int, Data) {
            json(200, [
                "epoch": .string(g.epoch), "billing_ref": .string(g.ref), "seq": .number(Double(g.seq)), "records": .number(Double(g.records.count)),
                "subscription": .object(["state": .string(g.state.rawValue), "provider": g.provider.map { .string($0.rawValue) } ?? .null, "until": g.until.map(JSON.string) ?? .null, "renews": .bool(g.renews), "kept_until": .null]),
                "devices": .array(g.devices.filter { $0.value != "" }.map { .object(["id": .string($0.key), "data": .string($0.value)]) }),
            ])
        }
        switch request {
        case "PUT garden", "GET garden": return info()
        case "DELETE garden":
            if g.renews { return error(409, "subscription_renews") }
            s.gardens[id] = nil
            return json(200, [:])
        case "POST garden/take-over":
            let oldId = Self.id(body!["from"]!.string!)
            guard var old = s.gardens[oldId] else { return error(401, "unknown_garden") }
            if old.state != .none {
                (g.state, g.renews, g.ref) = (old.state, old.renews, old.ref)
                (old.state, old.renews, old.ref) = (.none, false, UUID().uuidString)
                s.gardens[oldId] = old
            }
            return info()
        case "PUT device":
            g.devices[device!] = body!["data"]!.string!
            return json(200, [:])
        case "PUT pair/\(last)":
            if s.pairs[last] != nil { return error(409, "answered") }
            s.pairs[last] = body!["data"]!.string!
            return json(200, [:])
        case "DELETE devices/\(last)":
            if last == device { g.devices[last] = nil } else if g.devices[last] != nil { g.devices[last] = "" }
            return json(200, [:])
        case "GET /v1/billing/apple": return json(200, ["ready": .bool(true)])
        case "POST /v1/billing/apple":
            (g.state, g.renews, g.provider, g.until) = (.active, true, .apple, "2030-01-24T12:00:00Z")
            return info()
        case "GET records":
            let since = Int(query.first { $0.name == "since" }!.value!)!
            if query.first(where: { $0.name == "epoch" })!.value != g.epoch || since > g.seq { return error(409, "start_over") }
            let all = g.records.filter { $0.value.seq > since }.sorted { $0.value.seq < $1.value.seq }
            let page = all.prefix(7)
            let more = all.count > page.count
            return json(200, [
                "epoch": .string(g.epoch), "next": .number(Double(more ? page.last!.value.seq : g.seq)), "more": .bool(more),
                "records": .array(page.map { .object(["id": .string($0.key), "version": .number(Double($0.value.version)), "data": .string($0.value.data)]) }),
            ])
        default: break
        }
        if !request.hasPrefix("GET"), !request.hasPrefix("DELETE"), g.state != .active { return error(402, "subscription_required") }
        if request == "POST records" {
            if body!["epoch"]!.string != g.epoch { return error(409, "start_over") }
            return json(200, ["epoch": .string(g.epoch), "results": .array(body!["records"]!.array!.map { r in
                let name = r["id"]!.string!
                let version = g.records[name]?.version ?? 0
                if version != r["base"]!.int { return .object(["id": .string(name), "ok": .bool(false), "version": .number(Double(version))]) }
                g.seq += 1
                g.records[name] = Record(seq: g.seq, version: version + 1, data: r["data"]!.string!)
                return .object(["id": .string(name), "ok": .bool(true), "version": .number(Double(version + 1))])
            })])
        }
        if request.hasPrefix("PUT photos/") { g.photos[last] = raw }
        if request.hasPrefix("DELETE photos/") { g.photos[last] = nil }
        if !request.hasPrefix("GET photos/") { return json(200, [:]) }
        return g.photos[last].map { (200, $0) } ?? error(404, "no_photo")
    }
}
#endif
