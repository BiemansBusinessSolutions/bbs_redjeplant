import Foundation
import Synchronization
import Testing
@testable import RJPCore

private let species = "01a27998-d2ba-76e8-a28f-e7d152df59ba"

@Suite struct PlantCodeTests {
    let plants: PlantCode
    let shared: JSON
    init() throws {
        plants = try PlantCode(list: String(decoding: Shared.data("sync/plants.txt"), as: UTF8.self))
        shared = try Shared.json("conformance/sync/crypto.json")
    }

    @Test func isWrittenAndReadLikeTheVectors() throws {
        for v in shared.list("vectors") {
            let code = try #require(GardenKeys.bytes(hex: v.text("entropy")!))
            #expect(plants.names(of: code).joined(separator: " ") == v.text("code"))
            #expect(plants.link(to: code) == v.text("link"))
            let read = try plants.read(v.text("code")!)
            #expect(read == code)
        }
    }

    @Test func isReadHoweverItWasWrittenDown() throws {
        let code = GardenKeys.bytes(hex: shared.list("vectors")[0].text("entropy")!)
        for text in shared["reading"]!.list("accepted") {
            let read = try plants.read(text.string!)
            #expect(read == code, "\(text)")
        }
    }

    @Test func saysWhatIsWrong() {
        for one in shared["reading"]!.list("refused") {
            let text = one.text("text")!
            do {
                _ = try plants.read(text)
                Issue.record("\(text) was read")
            } catch {
                switch error {
                case .count: #expect(one.text("why") == "count")
                case .unknown(let word): #expect(one.text("why") == "unknown" && one.text("word") == word)
                case .check: #expect(one.text("why") == "check")
                }
            }
        }
    }

    @Test func isAnotherOneEveryTime() throws {
        let codes = (0..<50).map { _ in PlantCode.random() }
        #expect(Set(codes).count == 50)
        for code in codes {
            let read = try plants.read(plants.link(to: code))
            #expect(read == code)
        }
    }

    @Test func finishesAName() {
        #expect(plants.suggest("mon").contains("Monstera"))
        #expect(plants.suggest(" ").isEmpty)
        #expect(plants.find("mons") == "Monstera")
        #expect(plants.find("mon") == nil)
    }
}

@Suite struct GardenKeysTests {
    let vectors: [JSON]
    init() throws { vectors = try Shared.json("conformance/sync/crypto.json").list("vectors") }
    private func bytes(_ json: JSON, _ key: String) -> Data { GardenKeys.bytes(hex: json.text(key)!)! }

    @Test func areThoseOfTheVectors() throws {
        for v in vectors {
            let root = try GardenKeys.root(of: bytes(v, "entropy"))
            #expect(root == bytes(v, "root"))
            let keys = try GardenKeys(root: root)
            #expect(keys.token == "rjp1.\(v.text("garden_id")!).\(v.text("secret")!)")
            for r in v.list("records") {
                let (name, version, data) = (keys.recordName(r.text("id")!), r.number("version")!, Data(base64Encoded: r.text("data")!)!)
                #expect(name == bytes(r, "name"))
                #expect(keys.sealRecord(name, version: version, r.text("json")!, nonce: bytes(r, "nonce")) == data)
                let json = try keys.openRecord(name, version: version, data)
                #expect(json == r.text("json"))
            }
            let photo = v["photo"]!
            let (name, jpeg, data) = (keys.photoName(photo.text("id")!), Data(base64Encoded: photo.text("jpeg")!)!, Data(base64Encoded: photo.text("data")!)!)
            #expect(name == bytes(photo, "name"))
            #expect(keys.sealPhoto(name, jpeg, nonce: bytes(photo, "nonce")) == data)
            let opened = try keys.openPhoto(name, data)
            #expect(opened == jpeg)
        }
    }

    @Test func refuseARecordInAnotherPlaceOfAnotherVersionOrChanged() throws {
        let keys = try GardenKeys(root: bytes(vectors[0], "root"))
        let (r, other) = (vectors[0].list("records")[0], vectors[0].list("records")[1])
        let (name, version, data) = (bytes(r, "name"), r.number("version")!, Data(base64Encoded: r.text("data")!)!)
        #expect(throws: CoreError.self) { try keys.openRecord(bytes(other, "name"), version: version, data) }
        #expect(throws: CoreError.self) { try keys.openRecord(name, version: version + 1, data) }
        #expect(throws: CoreError.self) { try keys.openRecord(name, version: version, Data()) }
        for at in [0, 1, 30, data.count - 1] {
            var changed = data
            changed[at] ^= 1
            #expect(throws: CoreError.self) { try keys.openRecord(name, version: version, changed) }
        }
    }
}

@Suite struct MergeTests {
    @Test func mergesLikeTheVectors() throws {
        let shared = try Shared.json("conformance/sync/merge.json")
        let now = try #require(LocalTime.moment(shared.text("now")!))
        let defaults = shared["defaults"]!.object!
        func bind(_ v: JSON) -> Bind {
            switch v {
            case .string(let s): .text(s)
            case .number(let n): .int(Int(n))
            case .bool(let b): .int(b ? 1 : 0)
            default: .null
            }
        }
        func insert(_ db: Database, _ table: String, _ row: [String: JSON]) throws {
            let columns = Array(row.keys)
            try db.run("INSERT INTO \(table) (\(columns.joined(separator: ", "))) VALUES (\(columns.map { _ in "?" }.joined(separator: ", ")))", columns.map { bind(row[$0]!) })
        }
        let cases = shared.list("cases")
        #expect(cases.count >= 19)
        for c in cases {
            let name = c.text("name")!
            let db = try Database(path: ":memory:")
            _ = try Migrator.migrate(db, Shared.migrations(), lock: Shared.lock())
            for (table, rows) in (c["here"]?.object ?? [:]).sorted(by: { $0.key == "plant" && $1.key != "plant" }) {
                for row in rows.array! {
                    try insert(db, table, defaults.merging(row.object!) { $1 })
                    if table == "photo" { try db.run("INSERT INTO photo_file (photo_id, jpeg) VALUES (?, ?)", [.text(row.text("id")!), .blob(Data([0xff, 0xd8, 0xff, 0xe0]))]) }
                }
            }
            for k in c.list("known") {
                try insert(db, "sync_meta", ["record_id": k["id"]!, "table_name": k["table"]!, "server_version": k["version"]!, "synced_hlc": k["hlc"]!])
            }
            let repo = try UserRepo(db, now: { Date(timeIntervalSince1970: Double(now.seconds)) }, zone: { .gmt })
            for (i, page) in c.list("pulled").enumerated() {
                let records = page.array!.map { one in
                    let (table, row) = (one["record"]!.text("table")!, one["record"]!["row"]!.object!)
                    return PulledRecord(
                        name: "\(table)-\(row["id"]!.string!)", version: one.number("version")!,
                        json: JSON.object(["table": .string(table), "row": .object(defaults.merging(row) { $1 })]).text,
                    )
                }
                try repo.syncApply(records, epoch: "epoch", since: i + 1)
            }
            _ = try repo.syncSettle()
            for (table, rows) in c["rows"]!.object! {
                let count = try db.rows("SELECT count(*) FROM \(table)") { $0.int(0) }[0]
                #expect(count == rows.array!.count, "\(name)")
                for row in rows.array! {
                    for (column, value) in row.object! {
                        let stored = try db.rows("SELECT \(column) FROM \(table) WHERE id = ?", [.text(row.text("id")!)]) { $0.json(0) }.first
                        if value == .string("*") { #expect(stored != nil && stored != .null, "\(name): \(column)") } else { #expect(stored == value, "\(name): \(column)") }
                    }
                }
            }
            let pending = try repo.syncPending(100)
            #expect(pending.map { "\($0.id) \($0.base)" } == c.list("push").map { "\($0.text("id")!) \($0.number("base")!)" }, "\(name)")
            for (sent, wanted) in zip(pending, c.list("push")) {
                let row = try JSON.parse(sent.json)["row"]!
                for (column, value) in wanted["row"]!.object! { #expect(row[column] == value, "\(name): push \(column)") }
            }
            let held = try db.rows("SELECT count(*) FROM sync_held") { $0.int(0) }[0]
            #expect(held == c.number("held") ?? 0, "\(name)")
            let settings = try repo.syncSettings()
            #expect(settings == [.epoch: "epoch", .since: "\(c.list("pulled").count)"], "\(name)")
        }
    }
}

/// A clock for all devices of a test.
private final class Clock: Sendable {
    let now = Atomic(1_769_947_200)
}

private struct Device: Sendable {
    let users: UserStore
    let api: SyncApi
    let keys: GardenKeys

    init(_ server: FakeGardens, _ keys: GardenKeys, _ clock: Clock = Clock(), skew: Int = 0) throws {
        users = UserStore { try memoryRepo(now: { Date(timeIntervalSince1970: Double(clock.now.load(ordering: .relaxed) + skew)) }) }
        (self.keys, api) = (keys, SyncApi(token: keys.token, send: server.send))
    }

    @discardableResult func sync() async throws -> Garden { try await SyncEngine(users: users, api: api, keys: keys).round() }

    /// All that is synced, as text.
    func content() async throws -> String {
        try await users.read { repo in
            var text = ""
            try repo.exportBackup { text += $0 }
            return text.replacing(/"exported_at":"[^"]*",/, with: "")
        }
    }
    func add(_ name: String? = nil) async throws -> String { try await users.write { try $0.addPlant(speciesId: species, nickname: name) } }
    func names() async throws -> [String] { try await users.read { try $0.listPlants().compactMap(\.nickname).sorted() } }
    func count(_ sql: String) async throws -> Int { try await users.read { try $0.db.rows(sql) { $0.int(0) }[0] } }
}

private func memoryRepo(now: @escaping () -> Date) throws -> UserRepo {
    let db = try Database(path: ":memory:")
    _ = try Migrator.migrate(db, Shared.migrations(), lock: Shared.lock())
    return try UserRepo(db, now: now, zone: { .gmt })
}

private func picture(_ n: Int) -> Picture { Picture(jpeg: Data([0xff, 0xd8, 0xff, UInt8(n), 1, 2]), width: 10, height: 20) }

@Suite struct SyncRoundTests {
    let server = FakeGardens()
    let keys: GardenKeys
    private let a: Device
    private let b: Device

    init() async throws {
        keys = try GardenKeys(root: Data(repeating: 7, count: 32))
        (a, b) = (try Device(server, keys), try Device(server, keys))
        _ = try await a.api.create()
        server.pay(keys.token)
    }

    @Test func bringsPlantsTheirLogAndTheirPhoto() async throws {
        let plant = try await a.add("Fien")
        let photo = try await a.users.write { repo in
            _ = try repo.logCare(plant, "watered", at: "2026-01-30T08:00:00+01:00")
            try repo.setReminder(plant, .water, intervalDays: 7)
            return try repo.setPhoto(plant, Picture(jpeg: picture(1).jpeg, width: 10, height: 20, cutout: Data(repeating: 3, count: 8192)))
        }
        try await a.sync()
        try await b.sync()
        let (here, there) = (try await a.content(), try await b.content())
        #expect(here == there)
        let jpeg = try await b.users.read { try $0.photo(photo)?.jpeg }
        #expect(jpeg == picture(1).jpeg)
    }

    @Test func showsTheServerNothingThatCanBeRead() async throws {
        let plant = try await a.add("Fien")
        try await a.sync()
        let (name, record) = try #require(server[keys.token]?.records.first)
        #expect(!name.contains(plant.replacing("-", with: "")))
        let data = try #require(Data(base64Encoded: record.data))
        #expect(data.range(of: Data("Fien".utf8)) == nil && data.range(of: Data("plant".utf8)) == nil)
        #expect((data.count - 41) % 256 == 0)
    }

    @Test func doesNothingWhenNothingChanged() async throws {
        _ = try await a.add()
        try await a.sync()
        server.state.withLock { $0.log = [] }
        try await a.sync()
        #expect(server.state.withLock { $0.log } == ["GET garden", "GET records"])
    }

    @Test func pullsFirstWhenAnotherDeviceWasAhead() async throws {
        let plant = try await a.add("Een")
        try await a.sync()
        try await b.sync()
        try await a.users.write { try $0.updatePlant(plant, nickname: "Van A", location: nil) }
        try await b.users.write { repo in for i in 0..<20 { try repo.updatePlant(plant, nickname: "Van B \(i)", location: nil) } }
        server.state.withLock { [b] in $0.before = ("POST records", { _ = try await b.sync() }) }
        try await a.sync()
        let names = try await a.names()
        #expect(names == ["Van B 19"])
        let pending = try await a.users.read { try $0.syncPending(10).count }
        #expect(pending == 0)
    }

    @Test func goesOnAfterAnAnswerThatNeverArrived() async throws {
        let plant = try await a.add("Een")
        try await a.users.write { _ = try $0.setPhoto(plant, picture(1)) }
        server.state.withLock { $0.dropAnswerTo = "POST records" }
        await #expect(throws: SyncError.offline) { try await a.sync() }
        try await a.sync()
        try await b.sync()
        let (here, there) = (try await a.content(), try await b.content())
        #expect(here == there)
        #expect(server[keys.token]!.records.values.allSatisfy { $0.version == 1 })
    }

    @Test func onlyReadsWithoutASubscription() async throws {
        _ = try await a.add("Een")
        try await a.sync()
        server[keys.token]?.state = .lapsed
        _ = try await b.add("Twee")
        let garden = try await b.sync()
        #expect(garden.subscription.state == .lapsed)
        let names = try await b.names()
        #expect(names == ["Een", "Twee"])
        #expect(server[keys.token]?.records.count == 1)
        server.pay(keys.token)
        try await b.sync()
        #expect(server[keys.token]?.records.count == 2)
    }

    @Test func startsOverWhenTheServerWentBackToABackup() async throws {
        _ = try await a.add("Een")
        try await a.sync()
        let backup = try #require(server[keys.token])
        _ = try await a.add("Twee")
        try await a.sync()
        server[keys.token] = backup
        server[keys.token]?.epoch = "new"
        try await a.sync()
        try await b.sync()
        let names = try await b.names()
        #expect(names == ["Een", "Twee"])
    }

    @Test func leavesAPhotoWithoutItsPictureOutUntilItArrives() async throws {
        let plant = try await a.add()
        let photo = try await a.users.write { try $0.setPhoto(plant, picture(1)) }
        try await a.sync()
        server.state.withLock { $0.before = ("GET photos/", { throw Site.Unreachable() }) }
        await #expect(throws: SyncError.offline) { try await b.sync() }
        let (shown, content) = (try await b.users.read { try $0.plant(id: plant)?.photoId }, try await b.content())
        #expect(shown == nil && !content.contains(photo))
        try await b.sync()
        let later = try await b.users.read { try $0.plant(id: plant)?.photoId }
        #expect(later == photo)
    }

    @Test func refusesARecordThatTheServerMoved() async throws {
        _ = try await a.add()
        _ = try await a.add()
        try await a.sync()
        let names = Array(server[keys.token]!.records.keys)
        server.state.withLock { s in
            let id = FakeGardens.id(keys.token)
            let first = s.gardens[id]!.records[names[0]]!.data
            s.gardens[id]!.records[names[0]]!.data = s.gardens[id]!.records[names[1]]!.data
            s.gardens[id]!.records[names[1]]!.data = first
        }
        await #expect(throws: CoreError.self) { try await b.sync() }
        let count = try await b.count("SELECT count(*) FROM plant")
        #expect(count == 0)
    }

    /// The same random test as on the site: whatever three devices do and in whatever order they sync.
    @Test func endsWithTheSamePlantsOnEveryDevice() async throws {
        for seed in 1...25 {
            let (server, clock) = (FakeGardens(), Clock())
            var s = seed * 7919
            func random(_ n: Int) -> Int {
                s = s * 48271 % 2_147_483_647
                return s % n
            }
            // One clock is a day behind, one an hour ahead.
            let devices = [try Device(server, keys, clock), try Device(server, keys, clock, skew: -86_400), try Device(server, keys, clock, skew: 3_600)]
            _ = try await devices[0].api.create()
            server.pay(keys.token)
            for step in 0..<60 {
                clock.now.add(random(5) * 60, ordering: .relaxed)
                let d = devices[random(3)]
                let plants = try await d.users.read { try $0.listPlants() }
                let at = random(max(1, plants.count))
                let act = random(12)
                guard at < plants.count, act > 0 else {
                    _ = try await d.add()
                    continue
                }
                let plant = plants[at].id
                if act >= 10 {
                    if random(4) == 0 { server.state.withLock { $0.dropAnswerTo = "POST records" } }
                    _ = try? await d.sync()
                    continue
                }
                let (days, wet) = (1 + random(9), random(4) == 0)
                try await d.users.write { repo in
                    switch act {
                    case 1: try repo.updatePlant(plant, nickname: "naam \(step)", location: nil)
                    case 2: try repo.deletePlant(plant)
                    case 3: try repo.setReminder(plant, .water, intervalDays: days)
                    case 4: try repo.deleteReminder(plant, .water)
                    case 5: try repo.setPhoto(plant, picture(step))
                    case 6: try repo.removePhoto(plant)
                    case 9: if let event = try repo.listCareEvents(plant).first { try repo.deleteCareEvent(event.id) }
                    default: _ = try repo.logCare(plant, wet ? "soil_wet" : "watered", at: repo.localNow)
                    }
                }
            }
            server.state.withLock { $0.dropAnswerTo = nil }
            // They settle, and then they stay quiet.
            for _ in 0..<3 { for d in devices { try await d.sync() } }
            let contents = [try await devices[0].content(), try await devices[1].content(), try await devices[2].content()]
            #expect(contents[0] == contents[1] && contents[1] == contents[2], "seed \(seed)")
            server.state.withLock { $0.log = [] }
            for d in devices { try await d.sync() }
            #expect(server.state.withLock { $0.log.filter { $0.hasPrefix("POST") } }.isEmpty, "seed \(seed)")
            let twice = try await devices[0].count("SELECT count(*) FROM (SELECT 1 FROM reminder WHERE deleted_at IS NULL GROUP BY plant_id, kind HAVING count(*) > 1)")
            let missing = try await devices[0].count("SELECT count(*) FROM photo f WHERE f.deleted_at IS NULL AND NOT EXISTS (SELECT 1 FROM photo_file x WHERE x.photo_id = f.id)")
            let pictures = try await devices[0].count("SELECT count(*) FROM photo_file")
            #expect(twice == 0 && missing == 0 && server[keys.token]?.photos.count == pictures, "seed \(seed)")
        }
    }
}

private final class MemorySecrets: SyncSecrets {
    let kept = Mutex<Data?>(nil)
    let locked = Mutex(false)
    struct Locked: Error {}
    func read() throws -> Data? {
        if locked.withLock({ $0 }) { throw Locked() }
        return kept.withLock { $0 }
    }
    func write(_ secret: Data?) { kept.withLock { $0 = secret } }
}

@MainActor @Suite struct SyncStateTests {
    let server = FakeGardens()

    @MainActor private struct Phone {
        let users: UserStore
        let secrets: MemorySecrets
        let sync: SyncState

        init(_ server: FakeGardens, users: UserStore? = nil, secrets: MemorySecrets = MemorySecrets()) async throws {
            self.users = users ?? UserStore { try memoryRepo(now: { Date() }) }
            self.secrets = secrets
            // Argon2id is slow on purpose; it has its own test.
            sync = SyncState(users: self.users, secrets: secrets, send: server.send) { Data(sha256($0)) }
            await sync.load()
        }

        func add(_ name: String) async throws { _ = try await users.write { try $0.addPlant(speciesId: nil, nickname: name) } }
        func names() async throws -> [String] { try await users.read { try $0.listPlants().compactMap(\.nickname).sorted() } }

        /// A garden with a subscription, as after paying.
        func started(_ server: FakeGardens) async throws {
            try await sync.start()
            try await sync.keep()
            server.pay(sync.keys!.token)
            await sync.sync()
        }
    }

    @Test func isOffAndAsksNothing() async throws {
        let a = try await Phone(server)
        await a.sync.sync()
        #expect(a.sync.status == .off)
        #expect(server.state.withLock { $0.log }.isEmpty)
    }

    @Test func bringsThePlantsToANewDeviceWithTheCodeAlone() async throws {
        let (a, b) = (try await Phone(server), try await Phone(server))
        try await a.add("Fien")
        try await a.started(server)
        try await b.add("Bert")
        let found = try await b.sync.find(a.sync.code!)
        #expect(found.records == 1)
        try await b.sync.join(a.sync.code!)
        await a.sync.sync()
        let (here, there) = (try await a.names(), try await b.names())
        #expect(here == ["Bert", "Fien"] && there == here)
        #expect(b.sync.status == .on && b.sync.kept && b.sync.problem == nil)
    }

    /// Before the first unlock of the phone. It must not look as if sync is off.
    @Test func waitsForAKeychainThatCannotBeRead() async throws {
        let secrets = MemorySecrets()
        let users = UserStore { try memoryRepo(now: { Date() }) }
        let before = try await Phone(server, users: users, secrets: secrets)
        try await before.sync.start()
        secrets.locked.withLock { $0 = true }
        let after = try await Phone(server, users: users, secrets: secrets)
        #expect(after.sync.status == .loading)
        secrets.locked.withLock { $0 = false }
        await after.sync.load()
        #expect(after.sync.status == .on && after.sync.code == before.sync.code)
    }

    @Test func isStillOnAfterTheAppClosed() async throws {
        let first = try await Phone(server)
        try await first.sync.start()
        let again = try await Phone(server, users: first.users, secrets: first.secrets)
        #expect(again.sync.status == .on && !again.sync.kept && again.sync.code == first.sync.code)
        // Installed again: the keychain still has the code, but the plants are gone.
        let new = try await Phone(server, secrets: first.secrets)
        #expect(try new.sync.status == .off && first.secrets.read() == nil)
    }

    @Test func saysWhenThereIsNoGarden() async throws {
        let a = try await Phone(server)
        await #expect(throws: SyncError("unknown_garden")) { try await a.sync.join(Data(count: 14)) }
        #expect(a.sync.status == .off)
    }

    @Test func movesEverythingToANewCode() async throws {
        let (a, b) = (try await Phone(server), try await Phone(server))
        try await a.add("Fien")
        try await a.started(server)
        let (old, code) = (a.sync.keys!.token, a.sync.code!)
        try await b.sync.join(code)
        try await a.sync.replace()
        #expect(a.sync.problem == nil && !a.sync.kept)
        #expect(server[old] == nil)
        #expect(server[a.sync.keys!.token]?.records.count == 1)
        // The other device keeps its plants, and goes on with the new code.
        await b.sync.sync()
        #expect(b.sync.attention == .gone)
        try await b.sync.join(a.sync.code!)
        let names = try await b.names()
        #expect(b.sync.attention == nil && names == ["Fien"])
    }

    @Test(arguments: ["POST garden/take-over", "POST records", "DELETE garden"])
    func finishesTheMoveLater(_ request: String) async throws {
        let a = try await Phone(server)
        try await a.add("Fien")
        try await a.started(server)
        let old = a.sync.keys!.token
        server.state.withLock { $0.dropAnswerTo = request }
        try await a.sync.replace()
        #expect(a.sync.problem == "offline")
        await a.sync.sync()
        #expect(a.sync.problem == nil && server[old] == nil)
        #expect(server[a.sync.keys!.token]?.records.count == 1)
    }

    @Test func stopsOnThisDeviceOnly() async throws {
        let a = try await Phone(server)
        try await a.add("Fien")
        try await a.started(server)
        let token = a.sync.keys!.token
        try await a.sync.stop()
        #expect(try a.sync.status == .off && a.sync.code == nil && a.secrets.read() == nil)
        let names = try await a.names()
        #expect(names == ["Fien"] && server[token]?.records.count == 1)
    }

    @Test func deletesTheGardenButNotWhileASubscriptionGoesOn() async throws {
        let a = try await Phone(server)
        try await a.started(server)
        let token = a.sync.keys!.token
        server[token]?.renews = true
        await #expect(throws: SyncError("subscription_renews")) { try await a.sync.delete() }
        #expect(a.sync.status == .on)
        server[token]?.renews = false
        try await a.sync.delete()
        #expect(a.sync.status == .off && server[token] == nil)
    }

    @Test func runsOnceMoreWhenSomethingChangedDuringARound() async throws {
        let a = try await Phone(server)
        try await a.started(server)
        server.state.withLock { $0.log = [] }
        let sync = a.sync
        server.state.withLock { $0.before = ("GET records", { Task { @MainActor in await sync.sync() } }) }
        await sync.sync()
        #expect(server.state.withLock { $0.log.filter { $0 == "GET garden" }.count } == 2)
    }
}
