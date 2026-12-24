package nl.redjeplant.core.userdb

import androidx.sqlite.SQLITE_DATA_BLOB
import androidx.sqlite.SQLITE_DATA_INTEGER
import androidx.sqlite.SQLITE_DATA_NULL
import androidx.sqlite.SQLiteConnection
import androidx.sqlite.SQLiteStatement
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import java.time.Clock
import java.util.Base64

/** A record from the server, decrypted: its name there in hex, and `{"table": …, "row": {…}}`. */
class PulledRecord(val name: String, val version: Int, val json: String)

/** A row that has to be pushed. [base] is the version it is based on; 0 when the server does not have it. */
class PendingRecord(val id: String, val hlc: String, val base: Int, val json: String, val picture: PictureStep?)

/** What has to happen with the picture of a photo: stored before its record, or deleted after it. */
enum class PictureStep { STORE, DELETE }

class PushedRecord(val id: String, val version: Int, val hlc: String)

/**
 * The user DB's side of sync (shared/sync/SPEC.md §5): which rows have to be pushed, and how rows from other devices are merged.
 * Knows nothing of encryption or the network. A port of apps/web/src/lib/userdb/sync-store.ts; keep the two in step.
 */
class SyncStore internal constructor(
    private val db: SQLiteConnection,
    private val clock: HlcClock,
    private val time: Clock,
    /** Brings the reminders that follow from an event up to date. */
    private val recomputeReminders: (at: String, hlc: String) -> Unit,
) {
    /** The settings of sync. Like all settings they stay on this device and are never in a backup. */
    fun settings(): Map<String, String> =
        db.query("SELECT key, value FROM setting WHERE key LIKE 'sync!_%' ESCAPE '!'") { it.getText(0) to it.getText(1) }.toMap()

    /** Null removes a setting. */
    fun set(vararg settings: Pair<String, String?>) = db.transaction { put(settings.toMap()) }

    private fun put(settings: Map<String, String?>) {
        for ((key, value) in settings) {
            require(key.startsWith("sync_"))
            if (value == null) db.exec("DELETE FROM setting WHERE key = ?", key)
            else db.exec("INSERT INTO setting (key, value) VALUES (?, ?) ON CONFLICT (key) DO UPDATE SET value = excluded.value", key, value)
        }
    }

    /** Forgets what the server knows, so that everything is compared and pushed again. */
    fun startOver(settings: Map<String, String?> = emptyMap()) = db.transaction {
        db.exec("DELETE FROM sync_meta")
        db.exec("DELETE FROM sync_held")
        put(mapOf(EPOCH to null, SINCE to null, SETTLE to null) + settings)
    }

    // --- Out ---

    /** Rows that changed here since they were last on the server, plants first. */
    fun pending(limit: Int): List<PendingRecord> {
        val out = mutableListOf<PendingRecord>()
        for ((table, all) in Backup.TABLES) {
            if (out.size >= limit) break
            val columns = all.map { it.name }
            val picture = if (table == "photo") "EXISTS (SELECT 1 FROM photo_file f WHERE f.photo_id = t.id)" else "0"
            out += db.query(
                """SELECT m.server_version, m.extra, $picture, ${columns.joinToString { "t.$it" }}
                   FROM $table t LEFT JOIN sync_meta m ON m.record_id = t.id
                   WHERE m.record_id IS NULL OR m.synced_hlc <> t.hlc ORDER BY t.id LIMIT ?""",
                limit - out.size,
            ) { st ->
                val row = columns.withIndex().associate { (i, name) -> name to st.json(i + 3) }
                val base = if (st.isNull(0)) 0 else st.getLong(0).toInt()
                val extra = if (st.isNull(1)) emptyMap() else Json.parseToJsonElement(st.getText(1)).jsonObject
                // A picture never changes: another one is another photo.
                val step = when {
                    table != "photo" -> null
                    row["deleted_at"] !is JsonNull -> PictureStep.DELETE
                    base == 0 && st.getLong(2) == 1L -> PictureStep.STORE
                    else -> null
                }
                val json = JsonObject(mapOf("table" to JsonPrimitive(table), "row" to JsonObject(extra + row)))
                PendingRecord(row.text("id"), row.text("hlc"), base, json.toString(), step)
            }
        }
        return out
    }

    private fun Map<String, JsonElement>.text(name: String) = (getValue(name) as JsonPrimitive).content

    private fun SQLiteStatement.json(i: Int): JsonElement = when (getColumnType(i)) {
        SQLITE_DATA_NULL -> JsonNull
        SQLITE_DATA_INTEGER -> JsonPrimitive(getLong(i))
        SQLITE_DATA_BLOB -> JsonPrimitive(Base64.getEncoder().encodeToString(getBlob(i)))
        else -> JsonPrimitive(getText(i))
    }

    /** The server has these now. A row that changed in the meantime has another `hlc`, and is pushed again. */
    fun pushed(records: List<PushedRecord>) = db.transaction {
        for (r in records) {
            val table = Backup.TABLES.keys.find { db.query("SELECT 1 FROM $it WHERE id = ?", r.id) {}.isNotEmpty() } ?: continue
            meta(r.id, table, r.version, r.hlc, null)
        }
    }

    // --- In ---

    private enum class Merged { CHANGED, SAME, HELD }

    /** Merges one page, and remembers how far this device is. True when a row changed. */
    fun apply(records: List<PulledRecord>, epoch: String, since: Long): Boolean = db.transaction {
        var changed = false
        for (r in records) changed = merge(r) == Merged.CHANGED || changed
        put(mapOf(EPOCH to epoch, SINCE to since.toString()) + if (changed) mapOf(SETTLE to "1") else emptyMap())
        changed
    }

    /** At the end of a pull: tries what had to wait, and puts right what two devices did at the same time. True when a row changed. */
    fun settle(): Boolean {
        var changed = SETTLE in settings()
        db.transaction {
            // A row can wait for another row that waits, but never further than the plant.
            repeat(2) {
                val held = db.query("SELECT name, version, record FROM sync_held") { PulledRecord(it.getText(0), it.getLong(1).toInt(), it.getText(2)) }
                for (r in held) changed = merge(r) == Merged.CHANGED || changed
            }
        }
        if (!changed) return false
        db.transaction {
            val at = LocalTime.utc(time.instant())
            val hlc = clock.tick()
            keepNewest("reminder", "plant_id, kind", at, hlc)
            keepNewest("photo", "plant_id", at, hlc)
            // The photo of a plant that another device deleted goes with it.
            db.exec(
                """UPDATE photo SET deleted_at = ?, updated_at = ?, hlc = ?
                   WHERE deleted_at IS NULL AND plant_id IN (SELECT id FROM plant WHERE deleted_at IS NOT NULL)""",
                at, at, hlc,
            )
            db.exec("DELETE FROM photo_file WHERE photo_id IN (SELECT id FROM photo WHERE deleted_at IS NOT NULL)")
            recomputeReminders(at, hlc)
            put(mapOf(SETTLE to null))
        }
        return true
    }

    /** Two devices can each add a reminder or a photo; the newest stays, on every device the same one. */
    private fun keepNewest(table: String, per: String, at: String, hlc: String) = db.exec(
        """UPDATE $table SET deleted_at = ?, updated_at = ?, hlc = ? WHERE id IN (
             SELECT id FROM (SELECT id, row_number() OVER (PARTITION BY $per ORDER BY hlc DESC) AS n FROM $table WHERE deleted_at IS NULL)
             WHERE n > 1)""",
        at, at, hlc,
    )

    private fun merge(record: PulledRecord): Merged {
        fun hold(): Merged {
            db.exec(
                """INSERT INTO sync_held (name, version, record) VALUES (?1, ?2, ?3)
                   ON CONFLICT (name) DO UPDATE SET version = ?2, record = ?3 WHERE ?2 >= version""",
                record.name, record.version, record.json,
            )
            return Merged.HELD
        }
        val content = Json.parseToJsonElement(record.json) as? JsonObject ?: return hold()
        val table = (content["table"] as? JsonPrimitive)?.contentOrNull?.takeIf { it in Backup.TABLES } ?: return hold()
        val row = content["row"] as? JsonObject ?: return hold()
        val id = (row["id"] as? JsonPrimitive)?.contentOrNull ?: return hold()
        val (known, synced) = db.query("SELECT server_version, synced_hlc FROM sync_meta WHERE record_id = ?", id) { it.getLong(0) to it.getText(1) }
            .firstOrNull() ?: (null to null)
        if (known != null && known > record.version) {
            db.exec("DELETE FROM sync_held WHERE name = ? AND version <= ?", record.name, record.version)
            return Merged.SAME
        }
        val stored = db.query("SELECT hlc FROM $table WHERE id = ?", id) { it.getText(0) }.firstOrNull()
        val valid = Backup.row(table, row)
        if (valid == null) {
            // The row here must not be pushed over the newer one that this app cannot read.
            if (stored != null) meta(id, table, record.version, stored, null)
            return hold()
        }
        val columns = Backup.TABLES.getValue(table).map { it.name }
        fun value(name: String) = valid.values[columns.indexOf(name)]
        if (table != "plant" && db.query("SELECT 1 FROM plant WHERE id = ?", value("plant_id")) {}.isEmpty()) return hold()
        db.exec("DELETE FROM sync_held WHERE name = ?", record.name)
        val hlc = value("hlc") as String
        clock.observe(hlc)
        val newer = stored == null || hlc > stored
        if (newer) {
            db.exec(
                """INSERT INTO $table (${columns.joinToString()}) VALUES (${columns.joinToString { "?" }})
                   ON CONFLICT (id) DO UPDATE SET ${columns.drop(1).joinToString { "$it = excluded.$it" }}""",
                *valid.values.toTypedArray(),
            )
        }
        // Our own change, of which the answer got lost. For a deleted photo the picture still has to go: push it once more.
        val unfinished = table == "photo" && value("deleted_at") != null && hlc == stored && synced != hlc
        meta(id, table, record.version, if (unfinished) "" else hlc, valid.extra)
        return if (newer) Merged.CHANGED else Merged.SAME
    }

    /** Without [extra], what was known of a newer app's columns stays. */
    private fun meta(id: String, table: String, version: Int, hlc: String, extra: JsonObject?) = db.exec(
        """INSERT INTO sync_meta (record_id, table_name, server_version, synced_hlc, extra) VALUES (?1, ?2, ?3, ?4, ?5)
           ON CONFLICT (record_id) DO UPDATE SET server_version = ?3, synced_hlc = ?4${if (extra != null) ", extra = ?5" else ""}""",
        id, table, version, hlc, extra?.takeIf { it.isNotEmpty() }?.toString(),
    )

    // --- Pictures ---

    /** Photos that came without their picture. */
    fun missingPictures(): List<String> = db.query(
        """SELECT f.id FROM photo f JOIN plant p ON p.id = f.plant_id AND p.deleted_at IS NULL
           WHERE f.deleted_at IS NULL AND NOT EXISTS (SELECT 1 FROM photo_file x WHERE x.photo_id = f.id)""",
    ) { it.getText(0) }

    /** The database refuses what is not a JPEG of at most 2 MiB. */
    fun storePicture(photoId: String, jpeg: ByteArray): Boolean {
        db.exec("INSERT OR IGNORE INTO photo_file (photo_id, jpeg) SELECT id, ?2 FROM photo WHERE id = ?1 AND deleted_at IS NULL", photoId, jpeg)
        return db.query("SELECT changes()") { it.getLong(0) }.first() == 1L
    }

    companion object {
        const val EPOCH = "sync_epoch"
        const val SINCE = "sync_since"
        private const val SETTLE = "sync_settle"
    }
}
