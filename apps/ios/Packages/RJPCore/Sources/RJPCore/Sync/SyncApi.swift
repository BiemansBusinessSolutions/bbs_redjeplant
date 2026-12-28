import Foundation
#if canImport(FoundationNetworking)
import FoundationNetworking
#endif

/// Whether a garden is paid for, as the server tells it.
public struct Subscription: Hashable, Sendable {
    public enum State: String, Sendable { case active, lapsed, none }
    public enum Provider: String, Sendable { case stripe, google, apple, gift }

    public var state: State
    public var provider: Provider?
    /// Sync works until this moment (UTC).
    public var until: String?
    /// It is paid again after that.
    public var renews: Bool
    /// When what is on the server will be deleted, after a subscription ended.
    public var keptUntil: String?

    public init(state: State, provider: Provider? = nil, until: String? = nil, renews: Bool = false, keptUntil: String? = nil) {
        (self.state, self.provider, self.until, self.renews, self.keptUntil) = (state, provider, until, renews, keptUntil)
    }

    public init?(json: JSON?) {
        guard let state = json?["state"]?.string.flatMap(State.init) else { return nil }
        self.init(
            state: state, provider: json?["provider"]?.string.flatMap(Provider.init), until: json?["until"]?.string,
            renews: json?["renews"]?.bool ?? false, keptUntil: json?["kept_until"]?.string,
        )
    }
}

public struct Garden: Hashable, Sendable {
    let epoch: String
    let seq: Int
    /// The only thing a payment provider gets to know of a garden.
    public let billingRef: String
    public let records: Int
    public var subscription: Subscription
    /// What the devices said about themselves, encrypted, by their id.
    let devices: [String: Data]

    init(_ json: JSON) throws(SyncError) {
        guard let epoch = json["epoch"]?.string, let seq = json["seq"]?.int, let ref = json["billing_ref"]?.string, let subscription = Subscription(json: json["subscription"]) else { throw .offline }
        (self.epoch, self.seq, billingRef, records, self.subscription) = (epoch, seq, ref, json["records"]?.int ?? 0, subscription)
        devices = (json["devices"]?.array ?? []).reduce(into: [:]) { all, one in
            if let id = one["id"]?.string { all[id] = one["data"]?.string.flatMap { Data(base64Encoded: $0) } }
        }
    }
}

/// An answer other than 200, with the code of the server, or `offline` when there was no usable answer.
public struct SyncError: Error, Hashable, Sendable {
    public let code: String
    public init(_ code: String) { self.code = code }
    public static let offline = SyncError("offline")
}

/// The requests of sync (shared/sync/SPEC.md §4).
public struct SyncApi: Sendable {
    struct Sealed: Sendable { let name: String, version: Int, data: Data }

    /// Empty for a new device that waits for the code: only `pairing` works then.
    private let token: String
    private let send: Site.Send

    public init(token: String, send: @escaping Site.Send) { (self.token, self.send) = (token, send) }

    private func request(_ method: String, _ path: String, _ body: Data? = nil, type: String = "application/json", maxBytes: Int = 256 * 1024) async throws(SyncError) -> Data {
        guard let url = URL(string: "\(Site.url)/v1/\(path)") else { throw .offline }
        var request = URLRequest(url: url, timeoutInterval: 60)
        request.httpMethod = method
        if !token.isEmpty { request.setValue("Bearer \(token)", forHTTPHeaderField: "Authorization") }
        if let body {
            request.httpBody = body
            request.setValue(type, forHTTPHeaderField: "Content-Type")
        }
        let answer: Site.Answer
        do { answer = try await send(request, maxBytes) } catch { throw .offline }
        if answer.status == 200 { return answer.body }
        throw SyncError((try? JSON.parse(answer.body))?["error"]?.string ?? "server_error")
    }

    /// A request in JSON as this garden. Paying uses it too.
    public func json(_ method: String, _ path: String, _ body: JSON? = nil, maxBytes: Int = 256 * 1024) async throws(SyncError) -> JSON {
        let answer = try await request(method, path, body.map { Data($0.text.utf8) }, maxBytes: maxBytes)
        // The page of a hotel's Wi-Fi is no JSON, for example.
        guard let json = try? JSON.parse(answer) else { throw .offline }
        return json
    }

    public func garden() async throws(SyncError) -> Garden { try Garden(await json("GET", "sync/garden")) }
    func create() async throws(SyncError) -> Garden { try Garden(await json("PUT", "sync/garden")) }
    func delete() async throws(SyncError) { _ = try await json("DELETE", "sync/garden") }
    func takeOver(from old: String) async throws(SyncError) { _ = try await json("POST", "sync/garden/take-over", .object(["from": .string(old)])) }

    func describeDevice(_ about: Data) async throws(SyncError) { _ = try await json("PUT", "sync/device", .object(["data": .string(about.base64EncodedString())])) }
    func removeDevice(_ id: String) async throws(SyncError) { _ = try await json("DELETE", "sync/devices/\(id)") }

    /// What waits for a new device under this name, or nil.
    func pairing(_ id: String) async throws(SyncError) -> Data? { try await json("GET", "sync/pair/\(id)")["data"]?.string.flatMap { Data(base64Encoded: $0) } }
    func answerPairing(_ id: String, _ sealed: Data) async throws(SyncError) { _ = try await json("PUT", "sync/pair/\(id)", .object(["data": .string(sealed.base64EncodedString())])) }

    func pull(epoch: String, since: Int) async throws(SyncError) -> (records: [Sealed], next: Int, more: Bool) {
        let page = try await json("GET", "sync/records?epoch=\(epoch.addingPercentEncoding(withAllowedCharacters: .alphanumerics) ?? "")&since=\(since)", maxBytes: 32 * 1024 * 1024)
        guard let records = page["records"]?.array, let next = page["next"]?.int, let more = page["more"]?.bool else { throw .offline }
        var sealed: [Sealed] = []
        for record in records {
            guard let name = record["id"]?.string, let version = record["version"]?.int, let data = record["data"]?.string.flatMap({ Data(base64Encoded: $0) }) else { throw .offline }
            sealed.append(Sealed(name: name, version: version, data: data))
        }
        return (sealed, next, more)
    }

    /// The versions of the records that were stored; another device was first with the others.
    func push(epoch: String, _ records: [(name: String, base: Int, data: Data)]) async throws(SyncError) -> [String: Int] {
        let body = JSON.object([
            "epoch": .string(epoch),
            "records": .array(records.map { .object(["id": .string($0.name), "base": .number(Double($0.base)), "data": .string($0.data.base64EncodedString())]) }),
        ])
        guard let results = try await json("POST", "sync/records", body)["results"]?.array else { throw .offline }
        return results.reduce(into: [:]) { stored, one in
            if one["ok"]?.bool == true, let name = one["id"]?.string { stored[name] = one["version"]?.int }
        }
    }

    func storePhoto(_ name: String, _ data: Data) async throws(SyncError) { _ = try await request("PUT", "sync/photos/\(name)", data, type: "application/octet-stream") }
    func deletePhoto(_ name: String) async throws(SyncError) { _ = try await request("DELETE", "sync/photos/\(name)") }
    func photo(_ name: String) async throws(SyncError) -> Data { try await request("GET", "sync/photos/\(name)", maxBytes: 4 * 1024 * 1024) }
}
