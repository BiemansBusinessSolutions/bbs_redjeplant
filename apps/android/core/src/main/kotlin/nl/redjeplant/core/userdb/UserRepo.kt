package nl.redjeplant.core.userdb

import androidx.sqlite.SQLiteConnection
import androidx.sqlite.SQLiteStatement
import androidx.sqlite.SQLITE_DATA_BLOB
import androidx.sqlite.SQLITE_DATA_INTEGER
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import nl.redjeplant.core.care.Watering
import nl.redjeplant.core.check.Advised
import nl.redjeplant.core.check.Answer
import nl.redjeplant.core.check.Outcome
import nl.redjeplant.core.check.PastCheck
import nl.redjeplant.core.ids.Uuids
import java.io.InputStream
import java.time.Clock
import java.time.LocalDate
import java.util.Base64

/** What someone chose for how their plant looks, its size and its place; null is "not filled in". */
data class PlantLook(
    val potColour: String? = null,
    val potShape: String? = null,
    val potDecoration: String? = null,
    val potDecorationColour: String? = null,
    val potDiameterCm: Int? = null,
    val heightCm: Int? = null,
    /** Scientific name of the species whose drawing to use. */
    val drawing: String? = null,
    /** The light where it stands: a `light` value of the plant DB. */
    val light: String? = null,
    /** How My plants shows it: [FRAMED] is its photo in a frame, [CUTOUT] the plant without its background; null is the drawing. */
    val shownAs: String? = null,
) {
    companion object {
        const val FRAMED = "framed"
        const val CUTOUT = "cutout"
    }
}

/** A picture of someone's own plant, already made smaller, and which part of it is the plant (shared/cutout/README.md). */
class Picture(val jpeg: ByteArray, val width: Int, val height: Int, val cutout: ByteArray? = null)

data class PlantRow(
    val id: String,
    val speciesId: String?,
    val nickname: String?,
    val location: String?,
    val createdAt: String,
    val lastWateredAt: String?,
    val lastFertilisedAt: String?,
    val lastRepottedAt: String?,
    val look: PlantLook = PlantLook(),
    /** The last time the soil was still wet when it wanted water. */
    val lastWetAt: String? = null,
    /** The days between waterings the user chose; null is what the app suggests. */
    val waterIntervalDays: Int? = null,
    /** When the user last chose or kept a rhythm (UTC). */
    val rhythmSince: String? = null,
    /** Its own photo, for [UserRepo.getPhoto]. */
    val photoId: String? = null,
)

data class CareEventRow(val id: String, val plantId: String, val type: String, val occurredAt: String, val note: String?)

enum class ReminderKind(val eventType: String) {
    water("watered"),
    fertilise("fertilised"),
    repot("repotted"),
    ;

    companion object {
        /** The reminder that a care event moves. */
        fun ofEvent(type: String): ReminderKind? = if (type == "soil_wet") water else entries.firstOrNull { it.eventType == type }
    }
}

data class ReminderRow(val id: String, val plantId: String, val kind: ReminderKind, val intervalDays: Int, val nextDueAt: LocalDate)

/**
 * Reads and writes My plants, the care log and reminders in the user DB (shared/user-db/migrations).
 * A port of apps/web/src/lib/userdb/repo.ts; keep the two in step. Not thread-safe: use one thread.
 */
class UserRepo private constructor(
    private val db: SQLiteConnection,
    private val clock: HlcClock,
    private val time: Clock,
) {
    companion object {
        /** The care event types, in the order the log buttons show them. */
        val QUICK_EVENTS = listOf("watered", "fertilised", "repotted", "pruned", "pest_treated", "moved")
        val EVENT_TYPES = QUICK_EVENTS + "soil_wet" + "note"
        const val MAX_INTERVAL_DAYS = 3650

        private val HLC_TABLES = listOf("plant", "care_event", "photo", "observation", "reminder")

        /** Reads or creates this device's id and continues the clock above every stored `hlc`. */
        fun open(db: SQLiteConnection, time: Clock = Clock.systemDefaultZone()): UserRepo {
            var deviceId = db.prepare("SELECT value FROM setting WHERE key = 'device_id'").use { if (it.step()) it.getText(0) else null }
            if (deviceId == null) {
                deviceId = Uuids.v7(time.millis())
                db.prepare("INSERT INTO setting (key, value) VALUES ('device_id', ?)").use { it.bindText(1, deviceId); it.step() }
            }
            val sql = "SELECT max(hlc) FROM (" + HLC_TABLES.joinToString(" UNION ALL ") { "SELECT max(hlc) AS hlc FROM $it" } + ")"
            val last = db.prepare(sql).use { if (it.step() && !it.isNull(0)) it.getText(0) else null }
            return UserRepo(db, HlcClock(deviceId, last, time::millis), time)
        }

        private fun lastOf(type: String) = """(SELECT e.occurred_at FROM care_event e
             WHERE e.plant_id = p.id AND e.type = '$type' AND e.deleted_at IS NULL
             ORDER BY e.occurred_at DESC, e.hlc DESC LIMIT 1)"""

        private val PLANT_SELECT = """SELECT p.id, p.species_id, p.nickname, p.location, p.created_at,
            ${lastOf("watered")}, ${lastOf("fertilised")}, ${lastOf("repotted")},
            p.pot_colour, p.pot_shape, p.pot_decoration, p.pot_diameter_cm, p.height_cm, p.drawing, p.light_at_location,
            ${lastOf("soil_wet")}, p.water_interval_days, p.rhythm_since, p.shown_as,
            -- Only with its picture: with sync, that can come later than the photo's row.
            (SELECT f.id FROM photo f JOIN photo_file x ON x.photo_id = f.id WHERE f.plant_id = p.id AND f.deleted_at IS NULL ORDER BY f.hlc DESC LIMIT 1),
            p.pot_decoration_colour
            FROM plant p WHERE p.deleted_at IS NULL"""

        /** Trimmed text, with an empty result stored as null. */
        private fun clean(v: String?): String? = v?.trim()?.takeIf { it.isNotEmpty() }
    }

    /** The side of sync that knows this database (shared/sync/SPEC.md §5). */
    val sync = SyncStore(db, clock, time) { at, hlc ->
        for (r in listReminders()) recompute(r.plantId, r.kind.eventType, at, hlc, keepToday = true)
    }

    private data class Stamp(val at: String, val hlc: String)

    /** Runs a write in a transaction with one record timestamp and a fresh hlc. */
    private fun <T> write(block: (Stamp) -> T): T = db.transaction { block(Stamp(LocalTime.utc(time.instant()), clock.tick())) }

    private fun exec(sql: String, vararg args: Any?) = db.exec(sql, *args)

    private fun <T> query(sql: String, vararg args: Any?, row: (SQLiteStatement) -> T): List<T> = db.query(sql, *args, row = row)

    private fun count(sql: String, vararg args: Any?): Long = query(sql, *args) { it.getLong(0) }.first()

    private fun SQLiteStatement.text(i: Int): String? = if (isNull(i)) null else getText(i)

    private fun SQLiteStatement.int(i: Int): Int? = if (isNull(i)) null else getLong(i).toInt()

    private fun toPlant(st: SQLiteStatement) = PlantRow(
        st.getText(0), st.text(1), st.text(2), st.text(3), st.getText(4), st.text(5), st.text(6), st.text(7),
        PlantLook(st.text(8), st.text(9), st.text(10), st.text(20), st.int(11), st.int(12), st.text(13), st.text(14), st.text(18)),
        st.text(15), st.int(16), st.text(17), st.text(19),
    )

    fun addPlant(speciesId: String?, nickname: String? = null, location: String? = null): String {
        val id = Uuids.v7(time.millis())
        write { (at, hlc) ->
            exec(
                "INSERT INTO plant (id, species_id, nickname, location, created_at, updated_at, hlc) VALUES (?, ?, ?, ?, ?, ?, ?)",
                id, speciesId, clean(nickname), clean(location), at, at, hlc,
            )
        }
        return id
    }

    fun updatePlant(id: String, nickname: String?, location: String?) = write { (at, hlc) ->
        exec(
            "UPDATE plant SET nickname = ?, location = ?, updated_at = ?, hlc = ? WHERE id = ? AND deleted_at IS NULL",
            clean(nickname), clean(location), at, hlc, id,
        )
    }

    /** Replaces the whole look; the database refuses values out of range. */
    fun setLook(id: String, look: PlantLook) = write { (at, hlc) ->
        exec(
            """UPDATE plant SET pot_colour = ?, pot_shape = ?, pot_decoration = ?, pot_decoration_colour = ?, pot_diameter_cm = ?, height_cm = ?, drawing = ?,
               light_at_location = ?, shown_as = ?, updated_at = ?, hlc = ? WHERE id = ? AND deleted_at IS NULL""",
            look.potColour, look.potShape, look.potDecoration, look.potDecorationColour, look.potDiameterCm, look.heightCm, look.drawing, look.light, look.shownAs, at, hlc, id,
        )
    }

    /** Sets a rhythm of the user's own (null: what the app suggests); a live water reminder follows with [days]. */
    fun setRhythm(id: String, own: Int?, days: Int) {
        require(days in 1..MAX_INTERVAL_DAYS) { "invalid interval $days" }
        write { (at, hlc) ->
            exec(
                "UPDATE plant SET water_interval_days = ?, rhythm_since = ?, updated_at = ?, hlc = ? WHERE id = ? AND deleted_at IS NULL",
                own, at, at, hlc, id,
            )
            exec(
                """UPDATE reminder SET interval_days = ?, next_due_at = ?, updated_at = ?, hlc = ?
                   WHERE plant_id = ? AND kind = 'water' AND deleted_at IS NULL""",
                days, dueDate(id, ReminderKind.water, days).toString(), at, hlc, id,
            )
        }
    }

    /** The user keeps the rhythm as it is: offering another one starts from scratch. */
    fun keepRhythm(id: String) = write { rhythmSince(id, it) }

    private fun rhythmSince(id: String, stamp: Stamp) =
        exec("UPDATE plant SET rhythm_since = ?, updated_at = ?, hlc = ? WHERE id = ? AND deleted_at IS NULL", stamp.at, stamp.at, stamp.hlc, id)

    /** Tombstones the plant with its care events, reminders, checks and photos. */
    fun deletePlant(id: String) = write { (at, hlc) ->
        exec("UPDATE plant SET deleted_at = ?, updated_at = ?, hlc = ? WHERE id = ? AND deleted_at IS NULL", at, at, hlc, id)
        for (table in listOf("care_event", "reminder", "observation")) {
            exec("UPDATE $table SET deleted_at = ?, updated_at = ?, hlc = ? WHERE plant_id = ? AND deleted_at IS NULL", at, at, hlc, id)
        }
        dropPhotos(id, at, hlc)
    }

    // --- The photo of a plant (shared/user-db/README.md, Photos) ---

    /** Tombstones the plant's photos; the pictures themselves are gone for good. */
    private fun dropPhotos(plantId: String, at: String, hlc: String) {
        exec("DELETE FROM photo_file WHERE photo_id IN (SELECT id FROM photo WHERE plant_id = ?)", plantId)
        exec("UPDATE photo SET deleted_at = ?, updated_at = ?, hlc = ? WHERE plant_id = ? AND deleted_at IS NULL", at, at, hlc, plantId)
    }

    private fun showAs(plantId: String, shownAs: String?, at: String, hlc: String) =
        exec("UPDATE plant SET shown_as = ?, updated_at = ?, hlc = ? WHERE id = ?", shownAs, at, hlc, plantId)

    /** Stores the plant's photo, in place of the one it had, and shows it. Returns the photo's id. */
    fun setPhoto(plantId: String, picture: Picture): String {
        val id = Uuids.v7(time.millis())
        write { (at, hlc) ->
            check(count("SELECT count(*) FROM plant WHERE id = ? AND deleted_at IS NULL", plantId) == 1L) { "no plant $plantId" }
            dropPhotos(plantId, at, hlc)
            exec(
                "INSERT INTO photo (id, plant_id, width, height, cutout, created_at, updated_at, hlc) VALUES (?, ?, ?, ?, ?, ?, ?, ?)",
                id, plantId, picture.width, picture.height, picture.cutout, at, at, hlc,
            )
            exec("INSERT INTO photo_file (photo_id, jpeg) VALUES (?, ?)", id, picture.jpeg)
            showAs(plantId, if (picture.cutout != null) PlantLook.CUTOUT else PlantLook.FRAMED, at, hlc)
        }
        return id
    }

    /** Keeps which part of the photo is the plant (shared/cutout/README.md), and shows only that. */
    fun setCutout(plantId: String, photoId: String, cutout: ByteArray) = write { (at, hlc) ->
        exec("UPDATE photo SET cutout = ?, updated_at = ?, hlc = ? WHERE id = ? AND plant_id = ? AND deleted_at IS NULL", cutout, at, hlc, photoId, plantId)
        check(count("SELECT changes()") == 1L) { "no photo $photoId" }
        showAs(plantId, PlantLook.CUTOUT, at, hlc)
    }

    fun removePhoto(plantId: String) = write { (at, hlc) ->
        dropPhotos(plantId, at, hlc)
        showAs(plantId, null, at, hlc)
    }

    fun getPhoto(photoId: String): Picture? =
        query("SELECT f.jpeg, p.width, p.height, p.cutout FROM photo p JOIN photo_file f ON f.photo_id = p.id WHERE p.id = ?", photoId) {
            Picture(it.getBlob(0), it.getLong(1).toInt(), it.getLong(2).toInt(), if (it.isNull(3)) null else it.getBlob(3))
        }.firstOrNull()

    // --- Plant checks (shared/user-db/README.md, Plant checks) ---

    /** Keeps a finished check. A later one for the same symptom on the same day replaces it, unless its outcome is known. */
    fun saveCheck(plantId: String, symptom: String, answers: List<Answer>, advised: Advised, occurredAt: String): String {
        val new = Uuids.v7(time.millis())
        val symptoms = Json.encodeToString(listOf(symptom))
        val given = Json.encodeToString(answers.map { listOf(it.question, it.answer) })
        val causes = Json.encodeToString(advised.causes)
        return write { (at, hlc) ->
            check(count("SELECT count(*) FROM plant WHERE id = ? AND deleted_at IS NULL", plantId) == 1L) { "no plant $plantId" }
            val same = query(
                """SELECT id FROM observation WHERE plant_id = ? AND symptoms = ? AND substr(occurred_at, 1, 10) = ?
                   AND result IS NOT NULL AND outcome IS NULL AND deleted_at IS NULL""",
                plantId, symptoms, occurredAt.take(10),
            ) { it.getText(0) }.firstOrNull()
            if (same != null) {
                exec(
                    "UPDATE observation SET occurred_at = ?, answers = ?, result = ?, causes = ?, updated_at = ?, hlc = ? WHERE id = ?",
                    occurredAt, given, advised.result, causes, at, hlc, same,
                )
            } else {
                exec(
                    """INSERT INTO observation (id, plant_id, symptoms, source, occurred_at, answers, result, causes, created_at, updated_at, hlc)
                       VALUES (?, ?, ?, 'user', ?, ?, ?, ?, ?, ?, ?)""",
                    new, plantId, symptoms, occurredAt, given, advised.result, causes, at, at, hlc,
                )
            }
            same ?: new
        }
    }

    /** How it went after the check; null takes the answer back. */
    fun setOutcome(checkId: String, outcome: Outcome?) = write { (at, hlc) ->
        exec("UPDATE observation SET outcome = ?, updated_at = ?, hlc = ? WHERE id = ? AND deleted_at IS NULL", outcome?.name, at, hlc, checkId)
    }

    fun deleteCheck(checkId: String) = write { (at, hlc) ->
        exec("UPDATE observation SET deleted_at = ?, updated_at = ?, hlc = ? WHERE id = ? AND deleted_at IS NULL", at, at, hlc, checkId)
    }

    /** Brings back a deleted check (undo of [deleteCheck]), but not that of a deleted plant. */
    fun restoreCheck(checkId: String) = write { (at, hlc) ->
        exec(
            """UPDATE observation SET deleted_at = NULL, updated_at = ?, hlc = ? WHERE id = ? AND deleted_at IS NOT NULL
               AND plant_id IN (SELECT id FROM plant WHERE deleted_at IS NULL)""",
            at, hlc, checkId,
        )
    }

    /** The checks of one plant, or of all, newest first. */
    fun listChecks(plantId: String? = null): List<PastCheck> = query(
        """SELECT id, symptoms, answers, result, causes, occurred_at, outcome, plant_id FROM observation
           WHERE deleted_at IS NULL AND result IS NOT NULL AND (?1 IS NULL OR plant_id = ?1) ORDER BY occurred_at DESC, hlc DESC""",
        plantId,
    ) { st ->
        PastCheck(
            st.getText(0), Json.decodeFromString<List<String>>(st.getText(1)).first(),
            Json.decodeFromString<List<List<String>>>(st.text(2) ?: "[]").map { (question, answer) -> Answer(question, answer) },
            Advised(st.getText(3), Json.decodeFromString(st.text(4) ?: "[]")),
            st.getText(5), st.text(6)?.let(Outcome::valueOf), st.getText(7),
        )
    }

    fun listPlants(): List<PlantRow> = query("$PLANT_SELECT ORDER BY p.created_at DESC, p.hlc DESC", row = ::toPlant)

    fun getPlant(id: String): PlantRow? = query("$PLANT_SELECT AND p.id = ?", id, row = ::toPlant).firstOrNull()

    /** Logs a care event at [occurredAt] (RFC 3339 with the local offset), and moves the matching reminder. */
    fun logCare(plantId: String, type: String, occurredAt: String, note: String? = null): String {
        require(type in EVENT_TYPES) { "unknown care event type $type" }
        val id = Uuids.v7(time.millis())
        write { (at, hlc) ->
            check(count("SELECT count(*) FROM plant WHERE id = ? AND deleted_at IS NULL", plantId) == 1L) { "no plant $plantId" }
            exec(
                "INSERT INTO care_event (id, plant_id, type, occurred_at, note, created_at, updated_at, hlc) VALUES (?, ?, ?, ?, ?, ?, ?, ?)",
                id, plantId, type, occurredAt, clean(note), at, at, hlc,
            )
            recompute(plantId, type, at, hlc)
        }
        return id
    }

    fun listCareEvents(plantId: String): List<CareEventRow> = query(
        """SELECT id, plant_id, type, occurred_at, note FROM care_event
           WHERE plant_id = ? AND deleted_at IS NULL ORDER BY occurred_at DESC, hlc DESC""",
        plantId,
    ) { CareEventRow(it.getText(0), it.getText(1), it.getText(2), it.getText(3), it.text(4)) }

    fun deleteCareEvent(id: String) = write { (at, hlc) ->
        exec("UPDATE care_event SET deleted_at = ?, updated_at = ?, hlc = ? WHERE id = ? AND deleted_at IS NULL", at, at, hlc, id)
        recomputeForEvent(id, at, hlc)
    }

    /** Brings back a deleted care event (undo of [deleteCareEvent]); refused when its plant is deleted. */
    fun restoreCareEvent(id: String) = write { (at, hlc) ->
        check(
            count("SELECT count(*) FROM care_event e JOIN plant p ON p.id = e.plant_id WHERE e.id = ? AND p.deleted_at IS NULL", id) == 1L,
        ) { "no care event $id on a live plant" }
        exec("UPDATE care_event SET deleted_at = NULL, updated_at = ?, hlc = ? WHERE id = ? AND deleted_at IS NOT NULL", at, hlc, id)
        recomputeForEvent(id, at, hlc)
    }

    // --- Backup (shared/user-db/EXPORT.md) ---

    private fun migrations(): List<String> = query("SELECT name FROM rjp_migrations ORDER BY name") { it.getText(0) }

    /** Writes everything the user entered, deleted rows included, as a backup file. Row by row: photos make it large. */
    fun exportBackup(out: Appendable) {
        out.append("""{"format":"${Backup.FORMAT}","version":${Backup.VERSION},"exported_at":"${LocalTime.utc(time.instant())}","migrations":""")
        out.append(migrations().joinToString(",", "[", "]") { JsonPrimitive(it).toString() })
        for ((table, columns) in Backup.TABLES) {
            out.append(",\n\"$table\":[")
            // A photo whose picture is still to come from another device stays out: a backup cannot have one without.
            val where = if (table == "photo") "WHERE deleted_at IS NOT NULL OR id IN (SELECT photo_id FROM photo_file)" else ""
            db.prepare("SELECT ${columns.joinToString { it.name }} FROM $table $where ORDER BY id").use { st ->
                var first = true
                while (st.step()) {
                    out.append(if (first) "\n" else ",\n")
                    first = false
                    val row = buildJsonObject {
                        columns.forEachIndexed { i, column ->
                            when {
                                st.isNull(i) -> put(column.name, JsonNull)
                                st.getColumnType(i) == SQLITE_DATA_INTEGER -> put(column.name, st.getLong(i))
                                st.getColumnType(i) == SQLITE_DATA_BLOB -> put(column.name, Base64.getEncoder().encodeToString(st.getBlob(i)))
                                else -> put(column.name, st.getText(i))
                            }
                        }
                        if (table == "photo") put("jpeg", getPhoto(st.getText(0))?.let { Base64.getEncoder().encodeToString(it.jpeg) })
                    }
                    out.append(row.toString())
                }
            }
            out.append("]")
        }
        out.append("}\n")
    }

    /**
     * Merges a backup file: per id, the row with the larger `hlc` wins, so an old backup cannot bring back something
     * deleted later. All or nothing: a file with one invalid value changes nothing.
     * @throws BackupException when the file is refused.
     */
    fun importBackup(json: InputStream): RestoreResult {
        val content = Backup.parse(json, migrations())
        var inserted = 0
        var updated = 0
        var skipped = 0
        db.transaction {
            var newest = ""
            for ((table, rows) in content.rows) {
                val columns = Backup.TABLES.getValue(table).map { it.name }
                val hlcAt = columns.indexOf("hlc")
                val plantAt = columns.indexOf("plant_id")
                val insert = "INSERT INTO $table (${columns.joinToString()}) VALUES (${columns.joinToString { "?" }})"
                val update = "UPDATE $table SET ${columns.drop(1).joinToString { "$it = ?" }} WHERE id = ?"
                for (row in rows) {
                    val hlc = row[hlcAt] as String
                    if (plantAt >= 0 && count("SELECT count(*) FROM plant WHERE id = ?", row[plantAt]) == 0L) {
                        skipped++
                        continue
                    }
                    val stored = query("SELECT hlc FROM $table WHERE id = ?", row[0]) { it.getText(0) }.firstOrNull()
                    when {
                        stored == null -> { exec(insert, *row.toTypedArray()); inserted++ }
                        hlc > stored -> { exec(update, *row.drop(1).toTypedArray(), row[0]); updated++ }
                        else -> { skipped++; continue }
                    }
                    if (table == "photo") {
                        exec("DELETE FROM photo_file WHERE photo_id = ?", row[0])
                        content.pictures[row[0]]?.let { exec("INSERT INTO photo_file (photo_id, jpeg) VALUES (?, ?)", row[0], Base64.getDecoder().decode(it)) }
                    }
                    if (hlc > newest) newest = hlc
                }
            }
            if (inserted + updated > 0) {
                // The next local change must sort after everything in the file.
                clock.observe(newest)
                val at = LocalTime.utc(time.instant())
                val hlc = clock.tick()
                // Merged care events can move due dates.
                for (r in listReminders()) recompute(r.plantId, r.kind.eventType, at, hlc)
            }
        }
        return RestoreResult(inserted, updated, skipped)
    }

    // --- Reminders (next_due_at rule: shared/user-db/README.md) ---

    /** The last matching event's local date + interval, else today; for water also after "still wet". */
    private fun dueDate(plantId: String, kind: ReminderKind, intervalDays: Int): LocalDate {
        fun last(type: String) = query(
            "SELECT max(occurred_at) FROM care_event WHERE plant_id = ? AND type = ? AND deleted_at IS NULL", plantId, type,
        ) { it.text(0) }.first()
        val wet = if (kind == ReminderKind.water) last("soil_wet") else null
        return Watering.due(last(kind.eventType), wet, intervalDays) ?: LocalDate.now(time)
    }

    /**
     * Brings the plant's live reminder for this event type up to date. With [keepToday], a reminder without an event keeps its
     * date: "due today" would be another date on every device and every day.
     */
    private fun recompute(plantId: String, type: String, at: String, hlc: String, keepToday: Boolean = false) {
        val kind = ReminderKind.ofEvent(type) ?: return
        val row = query(
            "SELECT id, interval_days, next_due_at FROM reminder WHERE plant_id = ? AND kind = ? AND deleted_at IS NULL",
            plantId, kind.name,
        ) { Triple(it.getText(0), it.getLong(1).toInt(), it.getText(2)) }.firstOrNull() ?: return
        if (keepToday && count("SELECT count(*) FROM care_event WHERE plant_id = ? AND type = ? AND deleted_at IS NULL", plantId, kind.eventType) == 0L) return
        val due = dueDate(plantId, kind, row.second).toString()
        if (due == row.third) return
        exec("UPDATE reminder SET next_due_at = ?, updated_at = ?, hlc = ? WHERE id = ?", due, at, hlc, row.first)
    }

    private fun recomputeForEvent(eventId: String, at: String, hlc: String) {
        query("SELECT plant_id, type FROM care_event WHERE id = ?", eventId) { it.getText(0) to it.getText(1) }
            .firstOrNull()?.let { (plantId, type) -> recompute(plantId, type, at, hlc) }
    }

    /** Sets (or changes) the plant's reminder of this kind; returns its id. */
    fun setReminder(plantId: String, kind: ReminderKind, intervalDays: Int): String {
        require(intervalDays in 1..MAX_INTERVAL_DAYS) { "invalid interval $intervalDays" }
        return write { (at, hlc) ->
            check(count("SELECT count(*) FROM plant WHERE id = ? AND deleted_at IS NULL", plantId) == 1L) { "no plant $plantId" }
            val due = dueDate(plantId, kind, intervalDays).toString()
            val row = query("SELECT id, interval_days FROM reminder WHERE plant_id = ? AND kind = ? AND deleted_at IS NULL", plantId, kind.name) {
                it.getText(0) to it.getLong(1).toInt()
            }.firstOrNull()
            if (row != null) {
                val (existing, before) = row
                if (kind == ReminderKind.water && before != intervalDays) rhythmSince(plantId, Stamp(at, hlc))
                exec("UPDATE reminder SET interval_days = ?, next_due_at = ?, updated_at = ?, hlc = ? WHERE id = ?", intervalDays, due, at, hlc, existing)
                existing
            } else {
                val id = Uuids.v7(time.millis())
                exec(
                    "INSERT INTO reminder (id, plant_id, kind, interval_days, next_due_at, created_at, updated_at, hlc) VALUES (?, ?, ?, ?, ?, ?, ?, ?)",
                    id, plantId, kind.name, intervalDays, due, at, at, hlc,
                )
                id
            }
        }
    }

    fun deleteReminder(plantId: String, kind: ReminderKind) = write { (at, hlc) ->
        exec(
            "UPDATE reminder SET deleted_at = ?, updated_at = ?, hlc = ? WHERE plant_id = ? AND kind = ? AND deleted_at IS NULL",
            at, at, hlc, plantId, kind.name,
        )
    }

    /** Live reminders of live plants (one plant, or all), soonest first. */
    fun listReminders(plantId: String? = null): List<ReminderRow> = query(
        """SELECT r.id, r.plant_id, r.kind, r.interval_days, r.next_due_at FROM reminder r
           JOIN plant p ON p.id = r.plant_id AND p.deleted_at IS NULL
           WHERE r.deleted_at IS NULL AND (?1 IS NULL OR r.plant_id = ?1)
           ORDER BY r.next_due_at, r.kind""",
        plantId,
    ) { ReminderRow(it.getText(0), it.getText(1), ReminderKind.valueOf(it.getText(2)), it.getLong(3).toInt(), LocalDate.parse(it.getText(4))) }
}
