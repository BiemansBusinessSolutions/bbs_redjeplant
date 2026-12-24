package nl.redjeplant.core

import androidx.sqlite.SQLiteConnection
import androidx.sqlite.driver.bundled.BundledSQLiteDriver
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import nl.redjeplant.core.check.Advised
import nl.redjeplant.core.check.Answer
import nl.redjeplant.core.check.Outcome
import nl.redjeplant.core.check.PastCheck
import nl.redjeplant.core.userdb.BackupException
import nl.redjeplant.core.userdb.HlcClock
import nl.redjeplant.core.userdb.LocalTime
import nl.redjeplant.core.userdb.Migration
import nl.redjeplant.core.userdb.Migrator
import nl.redjeplant.core.userdb.Picture
import nl.redjeplant.core.userdb.PlantLook
import nl.redjeplant.core.userdb.ReminderKind
import nl.redjeplant.core.userdb.RestoreResult
import nl.redjeplant.core.userdb.UserRepo
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.io.File
import java.time.Clock
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

/** Mirrors apps/web/test/userdb-repo.test.ts and userdb-reminders.test.ts. */
class UserRepoTest {
    private val species = "01a27998-d2ba-76e8-a28f-e7d152df59ba"
    private val zone = ZoneId.of("Europe/Amsterdam")
    // A fixed local "now": 1 February 2026, 12:00 in Amsterdam.
    private val now = Clock.fixed(Instant.parse("2026-02-01T11:00:00Z"), zone)

    private lateinit var file: File
    private lateinit var db: SQLiteConnection
    private lateinit var repo: UserRepo

    private fun openDb(path: String): SQLiteConnection {
        val conn = BundledSQLiteDriver().open(path)
        val migrations = Shared.dir.resolve("user-db/migrations").listFiles { f -> f.name.endsWith(".sql") }!!
            .map { Migration(it.name, it.readText()) }
        val lock = Shared.json("user-db/migrations.lock.json").jsonObject.mapValues { it.value.jsonPrimitive.content }
        Migrator.migrate(conn, migrations, lock)
        return conn
    }

    @Before
    fun setUp() {
        file = File.createTempFile("user", ".db").also { it.delete() }
        db = openDb(file.path)
        repo = UserRepo.open(db, now)
    }

    @After
    fun tearDown() {
        db.close()
        file.delete()
    }

    @Test
    fun keepsTheChosenLookAlsoInABackup() {
        val look = PlantLook("green", "belly", "heart", "yellow", 12, 45, "Ficus lyrata", "shade")
        val id = repo.addPlant(species)
        assertEquals(PlantLook(), repo.getPlant(id)!!.look)
        repo.setLook(id, look)
        assertEquals(look, repo.listPlants().single().look)
        assertThrows(Exception::class.java) { repo.setLook(id, look.copy(heightCm = 0)) }
        assertThrows(Exception::class.java) { repo.setLook(id, look.copy(potColour = "#fff\"/>")) }

        val otherFile = File.createTempFile("other", ".db").also { it.delete() }
        openDb(otherFile.path).use { conn ->
            val other = UserRepo.open(conn, now)
            other.restore(repo.backup())
            assertEquals(look, other.getPlant(id)!!.look)
        }
        otherFile.delete()
    }

    private fun picture(fill: Int, size: Int = 40_000) =
        Picture(ByteArray(size) { i -> listOf(0xff, 0xd8, 0xff).getOrElse(i) { fill }.toByte() }, 768, 1024)

    @Test
    fun aPhotoReplacesTheOneBeforeItAndGoesWithItsPlant() {
        val p = repo.addPlant(null)
        assertNull(repo.getPlant(p)!!.photoId)
        val first = repo.setPhoto(p, picture(1))
        val second = repo.setPhoto(p, picture(2))
        assertEquals(second, repo.getPlant(p)!!.photoId)
        assertEquals(PlantLook.FRAMED, repo.listPlants().single().look.shownAs)
        assertNull(repo.getPhoto(first))
        assertArrayEquals(picture(2).jpeg, repo.getPhoto(second)!!.jpeg)

        assertThrows(Exception::class.java) { repo.setPhoto(p, Picture(ByteArray(100), 10, 10)) }
        assertThrows(Exception::class.java) { repo.setPhoto(p, picture(1, 2 * 1024 * 1024 + 1)) }
        assertEquals(second, repo.getPlant(p)!!.photoId)

        repo.removePhoto(p)
        assertNull(repo.getPhoto(second))
        assertEquals(PlantLook(), repo.getPlant(p)!!.look)

        val third = repo.setPhoto(p, picture(3))
        repo.deletePlant(p)
        assertNull(repo.getPhoto(third))
        assertThrows(IllegalStateException::class.java) { repo.setPhoto(p, picture(1)) }
    }

    @Test
    fun aPhotoCanBeCutOutAndKeepsThatInABackup() {
        val p = repo.addPlant(null)
        val photo = repo.setPhoto(p, picture(1))
        assertNull(repo.getPhoto(photo)!!.cutout)
        val cutout = ByteArray(8192) { 0x0f }
        repo.setCutout(p, photo, cutout)
        assertEquals(PlantLook.CUTOUT, repo.getPlant(p)!!.look.shownAs)
        assertArrayEquals(cutout, repo.getPhoto(photo)!!.cutout)
        val other = freshRepo()
        other.restore(repo.backup())
        assertArrayEquals(cutout, other.getPhoto(photo)!!.cutout)

        assertThrows(Exception::class.java) { repo.setCutout(p, photo, ByteArray(100)) }
        // Undoing a deletion stores the picture again, cut out as it was.
        val kept = repo.getPhoto(photo)!!
        repo.removePhoto(p)
        assertThrows(IllegalStateException::class.java) { repo.setCutout(p, photo, cutout) }
        assertNull(repo.getPlant(p)!!.look.shownAs)
        assertArrayEquals(cutout, repo.getPhoto(repo.setPhoto(p, kept))!!.cutout)
        assertEquals(PlantLook.CUTOUT, repo.getPlant(p)!!.look.shownAs)
    }

    @Test
    fun aPhotoComesBackFromABackupAndANewerDeletionWins() {
        val p = repo.addPlant(null)
        val photo = repo.setPhoto(p, picture(7))
        val old = repo.backup()
        val other = freshRepo()
        other.restore(old)
        assertEquals(photo, other.getPlant(p)!!.photoId)
        assertArrayEquals(picture(7).jpeg, other.getPhoto(photo)!!.jpeg)
        repo.removePhoto(p)
        other.restore(repo.backup())
        assertNull(other.getPlant(p)!!.photoId)
        assertNull(other.getPhoto(photo))
        repo.restore(old)
        assertNull(repo.getPhoto(photo))
    }

    @Test
    fun addsAndListsPlantsNewestFirst() {
        val a = repo.addPlant(species, nickname = "  Fred ", location = " ")
        val b = repo.addPlant(null)
        assertEquals(listOf(b, a), repo.listPlants().map { it.id })
        val fred = repo.getPlant(a)!!
        assertEquals("Fred", fred.nickname)
        assertNull(fred.location)
        assertEquals(species, fred.speciesId)
        assertNull(repo.getPlant(b)!!.speciesId)
    }

    @Test
    fun updatesNicknameAndLocation() {
        val p = repo.addPlant(species)
        repo.updatePlant(p, "Bob", "Woonkamer")
        assertEquals("Bob" to "Woonkamer", repo.getPlant(p)!!.let { it.nickname to it.location })
        repo.updatePlant(p, "", null)
        assertEquals(null to null, repo.getPlant(p)!!.let { it.nickname to it.location })
    }

    @Test
    fun tombstonesAPlantAndItsCareEvents() {
        val p = repo.addPlant(species)
        repo.logCare(p, "watered", "2026-01-30T00:30:00+01:00")
        repo.setReminder(p, ReminderKind.water, 7)
        repo.deletePlant(p)
        assertNull(repo.getPlant(p))
        assertTrue(repo.listPlants().isEmpty())
        assertTrue(repo.listCareEvents(p).isEmpty())
        assertTrue(repo.listReminders().isEmpty())
        val tombstones = db.prepare("SELECT count(*) FROM care_event WHERE deleted_at IS NOT NULL").use { it.step(); it.getLong(0) }
        assertEquals(1L, tombstones)
    }

    @Test
    fun keepsTheLocalOffsetAsWritten() {
        val p = repo.addPlant(species)
        repo.logCare(p, "watered", "2026-01-30T00:30:00+01:00")
        repo.logCare(p, "fertilised", "2026-07-01T23:30:00+02:00")
        val plant = repo.getPlant(p)!!
        assertEquals("2026-01-30T00:30:00+01:00", plant.lastWateredAt)
        assertEquals("2026-07-01T23:30:00+02:00", plant.lastFertilisedAt)
        assertNull(plant.lastRepottedAt)
    }

    @Test
    fun deletingAndRestoringAnEventMovesLastWatered() {
        val p = repo.addPlant(species)
        repo.logCare(p, "watered", "2026-01-28T08:00:00+01:00")
        val e = repo.logCare(p, "watered", "2026-01-30T08:00:00+01:00")
        assertEquals(listOf("2026-01-30T08:00:00+01:00", "2026-01-28T08:00:00+01:00"), repo.listCareEvents(p).map { it.occurredAt })
        repo.deleteCareEvent(e)
        assertEquals("2026-01-28T08:00:00+01:00", repo.getPlant(p)!!.lastWateredAt)
        repo.restoreCareEvent(e)
        assertEquals("2026-01-30T08:00:00+01:00", repo.getPlant(p)!!.lastWateredAt)
    }

    @Test
    fun refusesCareForADeletedOrUnknownPlant() {
        val p = repo.addPlant(species)
        val e = repo.logCare(p, "watered", "2026-01-30T08:00:00+01:00")
        repo.deleteCareEvent(e)
        repo.deletePlant(p)
        assertThrows(IllegalStateException::class.java) { repo.restoreCareEvent(e) }
        assertThrows(IllegalStateException::class.java) { repo.logCare(p, "watered", "2026-01-30T08:00:00+01:00") }
        assertThrows(IllegalStateException::class.java) { repo.logCare("01a27998-d2ba-76e8-a28f-e7d152df5900", "watered", "2026-01-30T08:00:00+01:00") }
        assertThrows(IllegalArgumentException::class.java) { repo.logCare(p, "sang_to_it", "2026-01-30T08:00:00+01:00") }
    }

    @Test
    fun everyWriteGetsALargerHlcAndTheClockContinuesAfterReopening() {
        val p = repo.addPlant(species)
        repo.logCare(p, "watered", "2026-01-30T08:00:00+01:00")
        repo.updatePlant(p, "x", null)
        val hlcs = db.prepare("SELECT hlc FROM plant UNION ALL SELECT hlc FROM care_event").use { st ->
            buildList { while (st.step()) add(st.getText(0)) }
        }
        val device = db.prepare("SELECT value FROM setting WHERE key = 'device_id'").use { it.step(); it.getText(0) }
        assertTrue(hlcs.all { it.endsWith(device) })
        db.close()
        db = openDb(file.path)
        repo = UserRepo.open(db, now)
        repo.updatePlant(p, "y", null)
        val after = db.prepare("SELECT hlc FROM plant").use { it.step(); it.getText(0) }
        assertTrue(after > hlcs.max())
        assertTrue(after.endsWith(device))
    }

    @Test
    fun reminderIsDueTodayWithoutCare() {
        val p = repo.addPlant(species)
        repo.setReminder(p, ReminderKind.water, 7)
        assertEquals(LocalDate.parse("2026-02-01"), repo.listReminders(p).single().nextDueAt)
    }

    @Test
    fun asksAgainTwoDaysAfterTheSoilWasStillWet() {
        val p = repo.addPlant(species)
        repo.logCare(p, "watered", "2026-01-24T08:00:00+01:00")
        repo.setReminder(p, ReminderKind.water, 7)
        fun due() = repo.listReminders(p).single().nextDueAt.toString()
        val e = repo.logCare(p, "soil_wet", "2026-01-31T08:00:00+01:00")
        assertEquals("2026-02-02", due())
        assertEquals("2026-01-31T08:00:00+01:00", repo.getPlant(p)!!.lastWetAt)
        repo.deleteCareEvent(e)
        assertEquals("2026-01-31", due())
        repo.restoreCareEvent(e)
        repo.logCare(p, "watered", "2026-02-02T08:00:00+01:00")
        assertEquals("2026-02-09", due())
    }

    @Test
    fun aChosenRhythmMovesTheWaterReminder() {
        val p = repo.addPlant(species)
        repo.logCare(p, "watered", "2026-01-30T08:00:00+01:00")
        repo.setRhythm(p, 9, 9)
        assertEquals(9, repo.getPlant(p)!!.waterIntervalDays)
        assertNotNull(repo.getPlant(p)!!.rhythmSince)
        assertTrue(repo.listReminders(p).isEmpty())
        repo.setReminder(p, ReminderKind.water, 9)
        repo.setRhythm(p, null, 7)
        assertNull(repo.getPlant(p)!!.waterIntervalDays)
        val reminder = repo.listReminders(p).single()
        assertEquals(7 to "2026-02-06", reminder.intervalDays to reminder.nextDueAt.toString())
        assertThrows(IllegalArgumentException::class.java) { repo.setRhythm(p, 0, 0) }
    }

    @Test
    fun remembersWhenTheRhythmWasKeptOrChangedByHand() {
        val p = repo.addPlant(species)
        repeat(2) { repo.setReminder(p, ReminderKind.water, 7) }
        assertNull(repo.getPlant(p)!!.rhythmSince)
        repo.setReminder(p, ReminderKind.water, 8)
        assertNotNull(repo.getPlant(p)!!.rhythmSince)
        val other = repo.addPlant(species)
        repo.keepRhythm(other)
        assertNotNull(repo.getPlant(other)!!.rhythmSince)
        assertNull(repo.getPlant(other)!!.waterIntervalDays)
    }

    @Test
    fun reminderFollowsTheCareLogAndUndoMovesItBack() {
        val p = repo.addPlant(species)
        repo.setReminder(p, ReminderKind.water, 7)
        val e = repo.logCare(p, "watered", "2026-01-30T00:30:00+01:00")
        assertEquals(LocalDate.parse("2026-02-06"), repo.listReminders(p).single().nextDueAt)
        repo.logCare(p, "fertilised", "2026-01-31T09:00:00+01:00")
        assertEquals(LocalDate.parse("2026-02-06"), repo.listReminders(p).single().nextDueAt)
        repo.deleteCareEvent(e)
        assertEquals(LocalDate.parse("2026-02-01"), repo.listReminders(p).single().nextDueAt)
        repo.setReminder(p, ReminderKind.water, 14)
        repo.restoreCareEvent(e)
        assertEquals(1, repo.listReminders(p).size)
        assertEquals(LocalDate.parse("2026-02-13"), repo.listReminders(p).single().nextDueAt)
        repo.deleteReminder(p, ReminderKind.water)
        assertTrue(repo.listReminders(p).isEmpty())
        assertThrows(IllegalArgumentException::class.java) { repo.setReminder(p, ReminderKind.repot, 0) }
        assertThrows(IllegalArgumentException::class.java) { repo.setReminder(p, ReminderKind.repot, 3651) }
    }

    @Test
    fun hlcClock() {
        var t = 1_000L
        val c = HlcClock("dev", now = { t })
        val a = c.tick()
        val b = c.tick()
        t = 900 // the clock goes back
        val d = c.tick()
        t = 2_000
        val e = c.tick()
        assertEquals("0000000001000-0000-dev", a)
        assertEquals("0000000001000-0001-dev", b)
        assertEquals("0000000001000-0002-dev", d)
        assertEquals("0000000002000-0000-dev", e)
        c.observe("0000000005000-00ff-other")
        assertEquals("0000000005000-0100-dev", c.tick())
    }

    @Test
    fun localTimestamps() {
        assertEquals("2026-01-30T00:30:00+01:00", LocalTime.local(Instant.parse("2026-01-29T23:30:00.123Z"), zone))
        assertEquals("2026-07-01T23:30:00+02:00", LocalTime.local(Instant.parse("2026-07-01T21:30:00Z"), zone))
        assertEquals("2026-12-15T10:33:00.000Z", LocalTime.utc(Instant.parse("2026-12-15T10:33:00Z")))
        assertEquals(LocalDate.parse("2026-01-30"), LocalTime.dateOf("2026-01-30T00:30:00+01:00"))
    }

    // --- Backup ---

    private fun UserRepo.backup() = StringBuilder().also(::exportBackup).toString()

    private fun UserRepo.restore(json: String) = importBackup(json.byteInputStream())

    private fun freshRepo(clock: Clock = now): UserRepo = UserRepo.open(openDb(":memory:"), clock)

    @Test
    fun backupRoundTripsIntoAFreshDatabase() {
        val plant = repo.addPlant(species, "Fikkie")
        repo.logCare(plant, "watered", "2026-01-30T00:30:00+01:00", "Aan \"tafel\"")
        repo.setReminder(plant, ReminderKind.water, 7)
        repo.deletePlant(repo.addPlant(null))
        val file = repo.backup()

        val other = freshRepo()
        assertEquals(RestoreResult(4, 0, 0), other.restore(file))
        assertEquals(repo.listPlants(), other.listPlants())
        assertEquals(repo.listCareEvents(plant), other.listCareEvents(plant))
        assertEquals(repo.listReminders(), other.listReminders())
        assertEquals(RestoreResult(0, 0, 4), other.restore(file))
    }

    @Test
    fun backupNeverHoldsTheDeviceIdOrSyncState() {
        repo.addPlant(species)
        val file = repo.backup()
        assertTrue("setting" !in file && "sync_meta" !in file && "device_id" !in file)
    }

    @Test
    fun theLaterChangeWins() {
        val plant = repo.addPlant(species)
        val old = repo.backup()
        val other = freshRepo()
        other.restore(old)
        other.deletePlant(plant)
        val newer = other.backup()

        assertEquals(1, repo.restore(newer).updated)
        assertTrue(repo.listPlants().isEmpty())
        assertEquals(0, repo.restore(old).updated)
        assertTrue(repo.listPlants().isEmpty())
    }

    @Test
    fun restoredCareEventsMoveTheReminder() {
        val plant = repo.addPlant(species)
        val other = freshRepo()
        other.restore(repo.backup())
        other.logCare(plant, "watered", "2026-01-31T09:00:00+01:00")
        repo.setReminder(plant, ReminderKind.water, 7)
        repo.restore(other.backup())
        assertEquals(LocalDate.parse("2026-02-07"), repo.listReminders().single().nextDueAt)
    }

    @Test
    fun changesAfterARestoreSortAfterTheFile() {
        // A backup from a device whose clock ran far ahead.
        val ahead = freshRepo(Clock.fixed(Instant.parse("2030-01-01T00:00:00Z"), zone))
        val plant = ahead.addPlant(species)
        repo.restore(ahead.backup())
        repo.updatePlant(plant, "Later", null)
        ahead.restore(repo.backup())
        assertEquals("Later", ahead.getPlant(plant)!!.nickname)
    }

    @Test
    fun sharedBackupVectors() {
        val vectors = Shared.json("conformance/backup/backup.json").jsonObject
        val valid = vectors.getValue("valid")
        val counts = vectors.getValue("restored").jsonObject.mapValues { it.value.jsonPrimitive.int }
        assertEquals(RestoreResult(counts["inserted"]!!, counts["updated"]!!, counts["skipped"]!!), freshRepo().restore(valid.toString()))

        fun change(at: JsonElement, path: List<JsonPrimitive>, value: JsonElement): JsonElement {
            val key = path.firstOrNull() ?: return value
            return when (at) {
                is JsonObject -> JsonObject(at + (key.content to change(at[key.content] ?: JsonNull, path.drop(1), value)))
                is JsonArray -> JsonArray(at.mapIndexed { i, e -> if (i == key.int) change(e, path.drop(1), value) else e })
                else -> error("bad path")
            }
        }
        val invalid = vectors.getValue("invalid").jsonArray.map { it.jsonObject }
        assertTrue(invalid.size > 20)
        for (case in invalid) {
            val name = case.getValue("name").jsonPrimitive.content
            val doc = change(valid, case.getValue("path").jsonArray.map { it.jsonPrimitive }, case.getValue("value"))
            val refused = assertThrows(name, BackupException::class.java) { repo.restore(doc.toString()) }
            assertEquals(name, case.getValue("error").jsonPrimitive.content, refused.reason.name.lowercase())
        }
        for (junk in listOf("", "null", "not json at all", "[]", "[".repeat(200_000))) {
            assertThrows(BackupException::class.java) { repo.restore(junk) }
        }
        assertTrue(repo.listPlants().isEmpty())
    }

    @Test
    fun keepsChecksNewestFirst() {
        val id = repo.addPlant(null)
        val other = repo.addPlant(null)
        val wet = Advised("one", listOf("too_wet"))
        val answers = listOf(Answer("soil", "wet"), Answer("pest", "none"))
        val first = repo.saveCheck(id, "yellow_leaves", answers, wet, "2026-06-01T23:30:00+02:00")
        val second = repo.saveCheck(id, "spots", emptyList(), Advised(Advised.NOTHING_LEFT, emptyList()), "2026-06-15T10:00:00+02:00")
        repo.saveCheck(other, "yellow_leaves", answers, wet, "2026-06-01T23:30:00+02:00")
        assertEquals(listOf(second, first), repo.listChecks(id).map { it.id })
        assertEquals(PastCheck(first, "yellow_leaves", answers, wet, "2026-06-01T23:30:00+02:00", null, id), repo.listChecks(id)[1])
        assertEquals(3, repo.listChecks().size)
    }

    @Test
    fun aCheckOnTheSameDayReplacesTheLastOneUntilItsOutcomeIsKnown() {
        val id = repo.addPlant(null)
        val first = repo.saveCheck(id, "yellow_leaves", emptyList(), Advised("one", listOf("too_wet")), "2026-06-01T10:00:00+02:00")
        val dry = Advised("two", listOf("too_dry", "dry_air"))
        assertEquals(first, repo.saveCheck(id, "yellow_leaves", emptyList(), dry, "2026-06-01T10:05:00+02:00"))
        assertEquals(dry, repo.listChecks(id).single().advised)
        repo.setOutcome(first, Outcome.same)
        assertEquals(Outcome.same, repo.listChecks(id).single().outcome)
        repo.saveCheck(id, "yellow_leaves", emptyList(), dry, "2026-06-01T10:10:00+02:00")
        assertEquals(2, repo.listChecks(id).size)
        repo.setOutcome(first, null)
        assertTrue(repo.listChecks(id).all { it.outcome == null })
    }

    @Test
    fun checksCanBeDeletedAndBroughtBackAndGoWithTheirPlant() {
        val id = repo.addPlant(null)
        val kept = repo.saveCheck(id, "spots", emptyList(), Advised("one", listOf("leaf_spot")), "2026-06-01T10:00:00+02:00")
        repo.deleteCheck(kept)
        assertEquals(emptyList<PastCheck>(), repo.listChecks(id))
        repo.restoreCheck(kept)
        assertEquals(1, repo.listChecks(id).size)
        repo.deletePlant(id)
        repo.restoreCheck(kept)
        assertEquals(emptyList<PastCheck>(), repo.listChecks())
    }
}
