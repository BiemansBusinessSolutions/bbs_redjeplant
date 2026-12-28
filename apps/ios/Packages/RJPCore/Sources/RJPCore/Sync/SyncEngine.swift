import Foundation

/// One round of sync (shared/sync/SPEC.md §5): pull, merge, push, and get the pictures.
struct SyncEngine: Sendable {
    private static let maxTries = 5
    /// The server takes 200 records and 4 MiB of data at once.
    private static let batch = 200
    private static let batchBytes = 3_500_000

    let users: UserStore
    let api: SyncApi
    let keys: GardenKeys

    /// Returns what the server said about the garden. Without an active subscription it only pulls. `greet` hears of
    /// the garden before anything else happens.
    func round(_ greet: @Sendable (Garden) async throws -> Void = { _ in }) async throws -> Garden {
        for attempt in 0..<Self.maxTries {
            let garden = try await api.garden()
            if attempt == 0 { try await greet(garden) }
            let settings = try await users.read { try $0.syncSettings() }
            if let epoch = settings[.epoch], epoch != garden.epoch || Int(settings[.since] ?? "") ?? 0 > garden.seq { try await users.merge { try $0.syncStartOver() } }
            do {
                try await pull(garden.epoch)
                var done = true
                if garden.subscription.state == .active { done = try await push(garden.epoch) }
                if done {
                    try await getPictures()
                    return garden
                }
            } catch let error as SyncError where error.code == "start_over" {
                // The server lost its memory just now: the next try finds that out by itself.
            }
        }
        throw SyncError("busy")
    }

    private func pull(_ epoch: String) async throws {
        var since = Int(try await users.read { try $0.syncSettings() }[.since] ?? "") ?? 0
        var more = true
        while more {
            let page = try await api.pull(epoch: epoch, since: since)
            let records = try page.records.map { record in
                guard let name = GardenKeys.bytes(hex: record.name) else { throw CoreError("not a name") }
                return PulledRecord(name: record.name, version: record.version, json: try keys.openRecord(name, version: record.version, record.data))
            }
            try await users.merge { try $0.syncApply(records, epoch: epoch, since: page.next) }
            (since, more) = (page.next, page.more)
        }
        try await users.merge(told: { $0 }) { try $0.syncSettle() }
    }

    /// False when another device was first with one of the records: pull, and try again.
    private func push(_ epoch: String) async throws -> Bool {
        while true {
            let pending = try await users.read { try $0.syncPending(Self.batch) }
            if pending.isEmpty { return true }
            var records: [(name: String, base: Int, data: Data)] = []
            var sent: [String: PendingRecord] = [:]
            var bytes = 0
            for record in pending {
                let name = keys.recordName(record.id)
                let data = keys.sealRecord(name, version: record.base + 1, record.json)
                // One that is too large alone goes alone, and the server says so.
                if !records.isEmpty, bytes + data.count > Self.batchBytes { break }
                if record.picture == .store, let picture = try await users.read({ try $0.photo(record.id) }) {
                    let name = keys.photoName(record.id)
                    try await api.storePhoto(hex(name), keys.sealPhoto(name, picture.jpeg))
                }
                bytes += data.count
                records.append((hex(name), record.base, data))
                sent[hex(name)] = record
            }
            let versions = try await api.push(epoch: epoch, records)
            var stored: [(record: PendingRecord, version: Int)] = []
            for (name, version) in versions {
                guard let record = sent[name] else { continue }
                if record.picture == .delete { try await api.deletePhoto(hex(keys.photoName(record.id))) }
                stored.append((record, version))
            }
            try await users.merge { [stored] in try $0.syncPushed(stored) }
            if stored.count < records.count { return false }
        }
    }

    private func getPictures() async throws {
        for id in try await users.read({ try $0.syncMissingPictures() }) {
            let name = keys.photoName(id)
            do {
                let jpeg = try keys.openPhoto(name, await api.photo(hex(name)))
                try await users.merge(told: { $0 }) { try $0.syncStorePicture(id, jpeg) }
            } catch let error as SyncError where error.code == "no_photo" {
                // Deleted on another device a moment ago; the next pull brings that.
            }
        }
    }
}
