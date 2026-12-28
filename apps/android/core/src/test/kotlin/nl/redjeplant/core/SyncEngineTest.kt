package nl.redjeplant.core

import androidx.sqlite.SQLITE_DATA_BLOB
import nl.redjeplant.core.sync.GardenInfo
import nl.redjeplant.core.sync.GardenKeys
import nl.redjeplant.core.sync.Subscription
import nl.redjeplant.core.sync.SyncApi
import nl.redjeplant.core.sync.SyncDb
import nl.redjeplant.core.sync.SyncEngine
import nl.redjeplant.core.sync.SyncException
import nl.redjeplant.core.sync.toHex
import nl.redjeplant.core.userdb.LocalTime
import nl.redjeplant.core.userdb.Picture
import nl.redjeplant.core.userdb.ReminderKind
import nl.redjeplant.core.userdb.UserRepo
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import java.security.GeneralSecurityException
import java.time.Clock
import java.time.Duration
import java.time.Instant
import java.time.ZoneId
import java.time.ZoneOffset
import kotlin.random.Random

/** Several devices with one garden. Mirrors apps/web/test/sync-engine.test.ts. */
class SyncEngineTest {
    private val keys = GardenKeys(ByteArray(32) { 7 })
    private var now = Instant.parse("2026-02-01T12:00:00Z")
    private var server = FakeSyncServer()
    private val garden get() = server.gardens.getValue(keys.token)

    private inner class Device(skew: Duration = Duration.ZERO) : SyncDb {
        val db = TestUserDb.open()
        val repo = UserRepo.open(db, object : Clock() {
            override fun getZone(): ZoneId = ZoneOffset.UTC
            override fun withZone(zone: ZoneId) = this
            override fun instant(): Instant = now + skew
        })
        var changes = 0
        val api = SyncApi(keys.token) { method, path, token, body, type -> server.send(method, path, token, body, type) }
        override fun <T> use(block: (UserRepo) -> T): T = block(repo)
        override fun changed() { changes++ }
        fun sync(): GardenInfo = SyncEngine(this, api, keys).round()
        /** All rows that sync, with their pictures, as text. */
        fun content() = listOf("plant", "care_event", "reminder", "photo", "photo_file", "observation").joinToString("\n") { table ->
            db.prepare("SELECT * FROM $table ORDER BY 1").use {
                val rows = mutableListOf(table)
                while (it.step()) {
                    rows += (0 until it.getColumnCount()).joinToString("|") { i ->
                        if (it.isNull(i)) "-" else if (it.getColumnType(i) == SQLITE_DATA_BLOB) it.getBlob(i).toHex() else it.getText(i)
                    }
                }
                rows.joinToString("\n")
            }
        }
        fun count(sql: String) = db.prepare(sql).use { it.step(); it.getLong(0) }
    }

    private fun start(first: Device) {
        first.api.create()
        garden.state = "active"
    }

    private fun jpeg(n: Int) = byteArrayOf(-1, -40, -1, n.toByte(), 0, 0)

    @Test
    fun `plants, their log and their photo come to another device`() {
        val a = Device().also(::start)
        val b = Device()
        val plant = a.repo.addPlant(null, "Fien")
        a.repo.logCare(plant, "watered", "2026-01-30T08:00:00+01:00")
        a.repo.setReminder(plant, ReminderKind.water, 7)
        val photo = a.repo.setPhoto(plant, Picture(jpeg(1), 10, 20, ByteArray(8192) { 3 }))
        a.sync()
        b.sync()
        assertEquals(a.content(), b.content())
        assertArrayEquals(jpeg(1), b.repo.getPhoto(photo)!!.jpeg)
        assertEquals("2026-02-06", b.repo.listReminders().single().nextDueAt.toString())
        assertTrue(b.changes > 0)
        server.log.clear()
        b.changes = 0
        b.sync()
        assertEquals(listOf("GET garden", "GET records"), server.log)
        assertEquals(0, b.changes)
    }

    @Test
    fun `without a subscription it only reads`() {
        val a = Device().also(::start)
        val b = Device()
        a.repo.addPlant(null, "Een")
        a.sync()
        garden.state = "lapsed"
        b.repo.addPlant(null, "Twee")
        assertEquals(Subscription.State.LAPSED, b.sync().subscription.state)
        assertEquals(2, b.repo.listPlants().size)
        assertEquals(1, b.repo.sync.pending(10).size)
    }

    @Test
    fun `another device that was first does not lose its change`() {
        val a = Device().also(::start)
        val b = Device()
        val plant = a.repo.addPlant(null, "Een")
        a.sync()
        b.sync()
        a.repo.updatePlant(plant, "Van A", null)
        now += Duration.ofSeconds(1)
        b.repo.updatePlant(plant, "Van B", null)
        server.before = { if (it == "POST records") { server.before = null; b.sync() } }
        a.sync()
        assertEquals("Van B", a.repo.getPlant(plant)!!.nickname)
        assertTrue(a.repo.sync.pending(10).isEmpty())
    }

    @Test
    fun `a garden that was deleted and made again is filled again`() {
        val a = Device().also(::start)
        val b = Device()
        val plant = a.repo.addPlant(null, "Fien")
        a.repo.setPhoto(plant, Picture(jpeg(1), 1, 1))
        a.sync()
        server.gardens.clear()
        assertEquals(SyncException.UNKNOWN_GARDEN, assertThrows(SyncException::class.java) { a.sync() }.code)
        start(a)
        a.sync()
        b.sync()
        assertEquals(a.content(), b.content())
    }

    @Test
    fun `a photo without its picture stays out of sight`() {
        val a = Device().also(::start)
        val b = Device()
        val plant = a.repo.addPlant(null, "Fien")
        a.repo.setPhoto(plant, Picture(jpeg(1), 1, 1))
        a.sync()
        val pictures = garden.photos.toMap()
        garden.photos.clear()
        b.sync()
        assertNull(b.repo.getPlant(plant)!!.photoId)
        garden.photos += pictures
        b.sync()
        assertFalse(b.repo.getPlant(plant)!!.photoId == null)
    }

    @Test
    fun `a record that the server moved is refused`() {
        val a = Device().also(::start)
        a.repo.addPlant(null, "Een")
        a.repo.addPlant(null, "Twee")
        a.sync()
        val (x, y) = garden.records.keys.toList()
        val (first, second) = garden.records.getValue(x) to garden.records.getValue(y)
        garden.records[x] = FakeSyncServer.Stored(first.seq, first.version, second.data)
        val b = Device()
        assertThrows(GeneralSecurityException::class.java) { b.sync() }
        assertTrue(b.repo.listPlants().isEmpty())
    }

    @Test
    fun `every device ends with the same plants, whatever they did and in whatever order they synced`() {
        for (seed in 1..25) {
            server = FakeSyncServer()
            val random = Random(seed)
            // One clock is a day behind, one an hour ahead.
            val devices = listOf(Device(), Device(Duration.ofDays(-1)), Device(Duration.ofHours(1)))
            start(devices[0])
            repeat(60) { step ->
                now += Duration.ofMinutes(random.nextLong(5))
                val d = devices.random(random)
                val plant = d.repo.listPlants().randomOrNull(random)?.id
                when (val act = random.nextInt(12)) {
                    0 -> d.repo.addPlant(null)
                    10, 11 -> {
                        if (random.nextInt(4) == 0) server.dropAnswerTo = "POST records"
                        runCatching { d.sync() }
                    }
                    else -> if (plant == null) d.repo.addPlant(null) else when (act) {
                        1 -> d.repo.updatePlant(plant, "naam $step", null)
                        2 -> d.repo.deletePlant(plant)
                        3 -> d.repo.setReminder(plant, ReminderKind.water, 1 + random.nextInt(9))
                        4 -> d.repo.deleteReminder(plant, ReminderKind.water)
                        5 -> d.repo.setPhoto(plant, Picture(jpeg(step), 1, 1))
                        6 -> d.repo.removePhoto(plant)
                        7, 8 -> d.repo.logCare(plant, if (random.nextInt(4) == 0) "soil_wet" else "watered", LocalTime.utc(now))
                        else -> d.repo.listCareEvents(plant).firstOrNull()?.let { d.repo.deleteCareEvent(it.id) }
                    }
                }
            }
            server.dropAnswerTo = null
            // They settle, and then they stay quiet.
            repeat(3) { devices.forEach { it.sync() } }
            val contents = devices.map { it.content() }
            assertEquals("seed $seed", contents[0], contents[1])
            assertEquals("seed $seed", contents[0], contents[2])
            server.log.clear()
            devices.forEach { it.sync() }
            assertEquals("seed $seed", emptyList<String>(), server.log.filter { it.startsWith("POST") })
            assertEquals(devices[0].count("SELECT count(*) FROM photo_file"), garden.photos.size.toLong())
            devices.forEach { it.db.close() }
        }
    }
}
