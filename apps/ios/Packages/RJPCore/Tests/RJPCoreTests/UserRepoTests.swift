import Foundation
import Testing
@testable import RJPCore

private func openDb(_ path: String = ":memory:") throws -> Database {
    let db = try Database(path: path)
    try Migrator.migrate(db, Shared.migrations(), lock: Shared.lock())
    return db
}

struct UserDbMigrationTests {
    @Test func runsTheSharedMigrationsOnce() throws {
        let db = try Database(path: ":memory:")
        let migrations = try Shared.migrations()
        #expect(try Migrator.migrate(db, migrations.reversed(), lock: Shared.lock()) == migrations.map(\.name))
        #expect(try Migrator.migrate(db, migrations, lock: Shared.lock()) == [])
        let tables = Set(try db.rows("SELECT name FROM sqlite_schema WHERE type = 'table'") { $0.text(0) })
        #expect(tables.isSuperset(of: ["plant", "care_event", "photo", "observation", "reminder", "setting", "sync_meta"]))
        // STRICT and the CHECK constraints are live.
        #expect(throws: DatabaseError.self) { try db.run("INSERT INTO plant (id, created_at, updated_at, hlc) VALUES ('NOT-A-UUID', 'x', 'x', 'x')") }
        // Foreign keys are on.
        #expect(throws: DatabaseError.self) {
            try db.run("""
                INSERT INTO care_event (id, plant_id, type, occurred_at, created_at, updated_at, hlc) VALUES
                ('01a27998-d2ba-76e8-a28f-e7d152df59ba', '01a27998-d2ba-76e8-a28f-e7d152df59bb', 'watered', '2026-01-30T00:30:00+01:00', 'x', 'x', 'x')
                """)
        }
    }

    @Test func refusesAMigrationThatDoesNotMatchTheLock() throws {
        let changed = try Shared.migrations().map { Migration(name: $0.name, sql: $0.sql + "\n-- changed\n") }
        #expect(throws: CoreError.self) { try Migrator.migrate(Database(path: ":memory:"), changed, lock: Shared.lock()) }
    }
}

struct HlcClockTests {
    @Test func neverGoesBack() {
        var t = 1000
        var c = HlcClock(deviceId: "dev") { t }
        #expect(c.tick() == "0000000001000-0000-dev")
        #expect(c.tick() == "0000000001000-0001-dev")
        t = 900 // the clock goes back
        #expect(c.tick() == "0000000001000-0002-dev")
        t = 2000
        #expect(c.tick() == "0000000002000-0000-dev")
        c.observe("0000000005000-00ff-other")
        #expect(c.tick() == "0000000005000-0100-dev")
        c.observe("0000000005000-ffff-other")
        #expect(c.tick() == "0000000005001-0000-dev")
    }
}

/// Mirrors apps/web/test/userdb-repo.test.ts and userdb-reminders.test.ts.
struct UserRepoTests {
    private let species = "01a27998-d2ba-76e8-a28f-e7d152df59ba"
    private let db: Database
    private let repo: UserRepo

    /// A fixed local "now": 1 February 2026, 12:00 in Amsterdam.
    private static func repo(_ db: Database, at now: String = "2026-02-01T11:00:00Z") throws -> UserRepo {
        let now = try #require(ISO8601DateFormatter().date(from: now))
        let zone = try #require(TimeZone(identifier: "Europe/Amsterdam"))
        return try UserRepo(db, now: { now }, zone: { zone })
    }

    init() throws {
        db = try openDb()
        repo = try Self.repo(db)
    }

    private func plant(_ id: String) throws -> PlantRow { try #require(try repo.plant(id: id)) }
    private func due(_ plant: String) throws -> [String] { try repo.listReminders(plant).map(\.nextDueAt.description) }

    private func picture(_ fill: UInt8, size: Int = 40_000) -> Picture {
        Picture(jpeg: Data([0xff, 0xd8, 0xff] + Array(repeating: fill, count: size - 3)), width: 768, height: 1024)
    }

    @Test func keepsTheChosenLook() throws {
        let look = PlantLook(potColour: "green", potShape: "belly", potDecoration: "star", potDecorationColour: "pink", potDiameterCm: 12, heightCm: 45, drawing: "Ficus lyrata", light: "shade")
        let id = try repo.addPlant(speciesId: species)
        #expect(try plant(id).look == PlantLook())
        try repo.setLook(id, look)
        #expect(try repo.listPlants().map(\.look) == [look])
        var wrong = look
        wrong.heightCm = 0
        #expect(throws: DatabaseError.self) { try repo.setLook(id, wrong) }
        wrong = look
        wrong.potColour = "#fff\"/>"
        #expect(throws: DatabaseError.self) { try repo.setLook(id, wrong) }
    }

    @Test func aPhotoReplacesTheOneBeforeItAndGoesWithItsPlant() throws {
        let p = try repo.addPlant(speciesId: nil)
        #expect(try plant(p).photoId == nil)
        let first = try repo.setPhoto(p, picture(1))
        let second = try repo.setPhoto(p, picture(2))
        #expect(try plant(p).photoId == second)
        #expect(try plant(p).look.shownAs == PlantLook.framed)
        #expect(try repo.photo(first) == nil)
        #expect(try repo.photo(second) == picture(2))

        #expect(throws: DatabaseError.self) { try repo.setPhoto(p, Picture(jpeg: Data(count: 100), width: 10, height: 10)) }
        #expect(throws: DatabaseError.self) { try repo.setPhoto(p, picture(1, size: 2 * 1024 * 1024 + 1)) }
        #expect(try plant(p).photoId == second)

        try repo.removePhoto(p)
        #expect(try repo.photo(second) == nil)
        #expect(try plant(p).look == PlantLook())

        let third = try repo.setPhoto(p, picture(3))
        try repo.deletePlant(p)
        #expect(try repo.photo(third) == nil)
        #expect(throws: CoreError.self) { try repo.setPhoto(p, picture(1)) }
    }

    @Test func aPhotoCanBeCutOut() throws {
        let p = try repo.addPlant(speciesId: nil)
        let photo = try repo.setPhoto(p, picture(1))
        let cutout = Data(repeating: 0x0f, count: 8192)
        try repo.setCutout(p, photoId: photo, cutout)
        #expect(try plant(p).look.shownAs == PlantLook.cutout)
        #expect(try repo.photo(photo)?.cutout == cutout)

        #expect(throws: DatabaseError.self) { try repo.setCutout(p, photoId: photo, Data(count: 100)) }
        // Undoing a deletion stores the picture again, cut out as it was.
        let kept = try #require(try repo.photo(photo))
        try repo.removePhoto(p)
        #expect(throws: CoreError.self) { try repo.setCutout(p, photoId: photo, cutout) }
        #expect(try plant(p).look.shownAs == nil)
        #expect(try repo.photo(repo.setPhoto(p, kept))?.cutout == cutout)
        #expect(try plant(p).look.shownAs == PlantLook.cutout)
    }

    @Test func addsListsAndRenamesPlants() throws {
        let a = try repo.addPlant(speciesId: species, nickname: "  Fred ", location: " ")
        let b = try repo.addPlant(speciesId: nil)
        #expect(try repo.listPlants().map(\.id) == [b, a])
        let fred = try plant(a)
        #expect(fred.nickname == "Fred" && fred.location == nil && fred.speciesId == species)
        #expect(try plant(b).speciesId == nil)
        try repo.updatePlant(a, nickname: "Bob", location: "Woonkamer")
        #expect(try plant(a).nickname == "Bob" && plant(a).location == "Woonkamer")
        try repo.updatePlant(a, nickname: "", location: nil)
        #expect(try plant(a).nickname == nil && plant(a).location == nil)
    }

    @Test func tombstonesAPlantAndItsCareEvents() throws {
        let p = try repo.addPlant(speciesId: species)
        try repo.logCare(p, "watered", at: "2026-01-30T00:30:00+01:00")
        try repo.setReminder(p, .water, intervalDays: 7)
        try repo.deletePlant(p)
        #expect(try repo.plant(id: p) == nil && repo.listPlants().isEmpty && repo.listCareEvents(p).isEmpty && repo.listReminders().isEmpty)
        #expect(try db.rows("SELECT count(*) FROM care_event WHERE deleted_at IS NOT NULL") { $0.int(0) } == [1])
    }

    @Test func keepsTheLocalOffsetAsWritten() throws {
        let p = try repo.addPlant(speciesId: species)
        try repo.logCare(p, "watered", at: "2026-01-30T00:30:00+01:00")
        try repo.logCare(p, "fertilised", at: "2026-07-01T23:30:00+02:00")
        let row = try plant(p)
        #expect(row.lastWateredAt == "2026-01-30T00:30:00+01:00" && row.lastFertilisedAt == "2026-07-01T23:30:00+02:00" && row.lastRepottedAt == nil)
    }

    @Test func deletingAndRestoringAnEventMovesLastWatered() throws {
        let p = try repo.addPlant(speciesId: species)
        try repo.logCare(p, "watered", at: "2026-01-28T08:00:00+01:00")
        let e = try repo.logCare(p, "watered", at: "2026-01-30T08:00:00+01:00")
        #expect(try repo.listCareEvents(p).map(\.occurredAt) == ["2026-01-30T08:00:00+01:00", "2026-01-28T08:00:00+01:00"])
        try repo.deleteCareEvent(e)
        #expect(try plant(p).lastWateredAt == "2026-01-28T08:00:00+01:00")
        try repo.restoreCareEvent(e)
        #expect(try plant(p).lastWateredAt == "2026-01-30T08:00:00+01:00")
    }

    @Test func refusesCareForADeletedOrUnknownPlant() throws {
        let at = "2026-01-30T08:00:00+01:00"
        let p = try repo.addPlant(speciesId: species)
        let e = try repo.logCare(p, "watered", at: at)
        try repo.deleteCareEvent(e)
        try repo.deletePlant(p)
        #expect(throws: CoreError.self) { try repo.restoreCareEvent(e) }
        #expect(throws: CoreError.self) { try repo.logCare(p, "watered", at: at) }
        #expect(throws: CoreError.self) { try repo.logCare("01a27998-d2ba-76e8-a28f-e7d152df5900", "watered", at: at) }
        #expect(throws: CoreError.self) { try repo.logCare(p, "sang_to_it", at: at) }
    }

    @Test func everyWriteGetsALargerHlcAndTheClockContinuesAfterReopening() throws {
        let file = try Shared.temporaryFolder().appendingPathComponent("user.db").path
        let p: String
        let before: [String]
        let device: String
        do {
            let db = try openDb(file)
            let repo = try Self.repo(db)
            p = try repo.addPlant(speciesId: species)
            try repo.logCare(p, "watered", at: "2026-01-30T08:00:00+01:00")
            try repo.updatePlant(p, nickname: "x", location: nil)
            before = try db.rows("SELECT hlc FROM plant UNION ALL SELECT hlc FROM care_event") { $0.text(0) }
            device = try #require(try db.rows("SELECT value FROM setting WHERE key = 'device_id'") { $0.text(0) }.first)
        }
        let db = try openDb(file)
        try Self.repo(db).updatePlant(p, nickname: "y", location: nil)
        let after = try #require(try db.rows("SELECT hlc FROM plant") { $0.text(0) }.first)
        #expect(after > before.max()! && (before + [after]).allSatisfy { $0.hasSuffix(device) })
    }

    @Test func asksAgainTwoDaysAfterTheSoilWasStillWet() throws {
        let p = try repo.addPlant(speciesId: species)
        try repo.logCare(p, "watered", at: "2026-01-24T08:00:00+01:00")
        try repo.setReminder(p, .water, intervalDays: 7)
        let e = try repo.logCare(p, "soil_wet", at: "2026-01-31T08:00:00+01:00")
        #expect(try due(p) == ["2026-02-02"])
        #expect(try plant(p).lastWetAt == "2026-01-31T08:00:00+01:00")
        try repo.deleteCareEvent(e)
        #expect(try due(p) == ["2026-01-31"])
        try repo.restoreCareEvent(e)
        try repo.logCare(p, "watered", at: "2026-02-02T08:00:00+01:00")
        #expect(try due(p) == ["2026-02-09"])
    }

    @Test func aChosenRhythmMovesTheWaterReminder() throws {
        let p = try repo.addPlant(speciesId: species)
        try repo.logCare(p, "watered", at: "2026-01-30T08:00:00+01:00")
        try repo.setRhythm(p, own: 9, days: 9)
        #expect(try plant(p).waterIntervalDays == 9 && plant(p).rhythmSince != nil && due(p) == [])
        try repo.setReminder(p, .water, intervalDays: 9)
        try repo.setRhythm(p, own: nil, days: 7)
        #expect(try plant(p).waterIntervalDays == nil)
        #expect(try repo.listReminders(p).map(\.intervalDays) == [7] && due(p) == ["2026-02-06"])
        #expect(throws: CoreError.self) { try repo.setRhythm(p, own: 0, days: 0) }
    }

    @Test func remembersWhenTheRhythmWasKeptOrChangedByHand() throws {
        let p = try repo.addPlant(speciesId: species)
        for _ in 0..<2 { try repo.setReminder(p, .water, intervalDays: 7) }
        #expect(try plant(p).rhythmSince == nil)
        try repo.setReminder(p, .water, intervalDays: 8)
        #expect(try plant(p).rhythmSince != nil)
        let other = try repo.addPlant(speciesId: species)
        try repo.keepRhythm(other)
        #expect(try plant(other).rhythmSince != nil && plant(other).waterIntervalDays == nil)
    }

    @Test func keepsEverythingThatWasLoggedWhenThePlantIsOfAnotherSpecies() throws {
        let other = "01a27998-d2ba-76e8-a28f-e7d152df59bb"
        let p = try repo.addPlant(speciesId: species)
        try repo.updatePlant(p, nickname: "Fikkie", location: "Keuken")
        try repo.setLook(p, PlantLook(potColour: "blue", drawing: "Hedera helix"))
        try repo.logCare(p, "watered", at: "2025-02-01T09:00:00+01:00")
        try repo.logCare(p, "watered", at: "2026-01-30T09:00:00+01:00")
        try repo.setReminder(p, .water, intervalDays: 7)
        try repo.setReminder(p, .repot, intervalDays: 365)
        let (before, log, reminders) = (try plant(p), try repo.listCareEvents(p), try repo.listReminders(p))

        try repo.setSpecies(p, other, drawing: nil, intervals: [.water: 4, .repot: 365])
        var expected = before
        (expected.speciesId, expected.look.drawing, expected.rhythmSince) = (other, nil, try plant(p).rhythmSince)
        #expect(try plant(p) == expected && expected.rhythmSince != nil)
        #expect(try repo.listCareEvents(p) == log)
        #expect(try repo.listReminders(p).filter { $0.kind == .water }.map { "\($0.intervalDays) \($0.nextDueAt)" } == ["4 2026-02-03"])
        #expect(try repo.listReminders(p).filter { $0.kind == .repot } == reminders.filter { $0.kind == .repot })

        try repo.setSpecies(p, species, drawing: "Hedera helix", intervals: [.water: 7, .repot: 365], rhythmSince: .some(before.rhythmSince))
        #expect(try plant(p) == before && repo.listReminders(p) == reminders)
    }

    @Test func reminderFollowsTheCareLogAndUndoMovesItBack() throws {
        let p = try repo.addPlant(speciesId: species)
        try repo.setReminder(p, .water, intervalDays: 7)
        #expect(try due(p) == ["2026-02-01"], "due today without care")
        let e = try repo.logCare(p, "watered", at: "2026-01-30T00:30:00+01:00")
        try repo.logCare(p, "fertilised", at: "2026-01-31T09:00:00+01:00")
        #expect(try due(p) == ["2026-02-06"])
        try repo.deleteCareEvent(e)
        #expect(try due(p) == ["2026-02-01"])
        try repo.setReminder(p, .water, intervalDays: 14)
        try repo.restoreCareEvent(e)
        #expect(try due(p) == ["2026-02-13"])
        try repo.deleteReminder(p, .water)
        #expect(try due(p) == [])
        for days in [0, 3651] { #expect(throws: CoreError.self) { try repo.setReminder(p, .repot, intervalDays: days) } }
    }

    // MARK: Plant checks

    @Test func keepsChecksNewestFirst() throws {
        let (id, other) = (try repo.addPlant(speciesId: nil), try repo.addPlant(speciesId: nil))
        let wet = Advised("one", ["too_wet"])
        let answers = [Answer("soil", "wet"), Answer("pest", "none")]
        let at = "2026-06-01T23:30:00+02:00"
        let first = try repo.saveCheck(id, symptom: "yellow_leaves", answers: answers, advised: wet, at: at)
        let second = try repo.saveCheck(id, symptom: "spots", answers: [], advised: Advised(Advised.nothingLeft, []), at: "2026-06-15T10:00:00+02:00")
        try repo.saveCheck(other, symptom: "yellow_leaves", answers: answers, advised: wet, at: at)
        #expect(try repo.listChecks(id).map(\.id) == [second, first])
        #expect(try repo.listChecks(id).last == PastCheck(id: first, symptom: "yellow_leaves", answers: answers, advised: wet, occurredAt: at, outcome: nil, plantId: id))
        #expect(try repo.listChecks().count == 3)
    }

    @Test func aCheckOnTheSameDayReplacesTheLastOneUntilItsOutcomeIsKnown() throws {
        let id = try repo.addPlant(speciesId: nil)
        func save(_ advised: Advised, _ time: String) throws -> String { try repo.saveCheck(id, symptom: "yellow_leaves", answers: [], advised: advised, at: "2026-06-01T\(time):00+02:00") }
        let first = try save(Advised("one", ["too_wet"]), "10:00")
        let dry = Advised("two", ["too_dry", "dry_air"])
        #expect(try save(dry, "10:05") == first)
        #expect(try repo.listChecks(id).map(\.advised) == [dry])
        try repo.setOutcome(first, .same)
        #expect(try repo.listChecks(id).map(\.outcome) == [.same])
        _ = try save(dry, "10:10")
        #expect(try repo.listChecks(id).count == 2)
        try repo.setOutcome(first, nil)
        #expect(try repo.listChecks(id).allSatisfy { $0.outcome == nil })
    }

    @Test func checksCanBeDeletedAndBroughtBackAndGoWithTheirPlant() throws {
        let id = try repo.addPlant(speciesId: nil)
        let kept = try repo.saveCheck(id, symptom: "spots", answers: [], advised: Advised("one", ["leaf_spot"]), at: "2026-06-01T10:00:00+02:00")
        try repo.deleteCheck(kept)
        #expect(try repo.listChecks(id).isEmpty)
        try repo.restoreCheck(kept)
        #expect(try repo.listChecks(id).count == 1)
        try repo.deletePlant(id)
        try repo.restoreCheck(kept)
        #expect(try repo.listChecks().isEmpty)
    }
}
