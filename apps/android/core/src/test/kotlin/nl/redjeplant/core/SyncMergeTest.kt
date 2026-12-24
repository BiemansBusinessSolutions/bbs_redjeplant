package nl.redjeplant.core

import androidx.sqlite.SQLiteConnection
import androidx.sqlite.SQLiteStatement
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import nl.redjeplant.core.userdb.PulledRecord
import nl.redjeplant.core.userdb.UserRepo
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test
import java.time.Clock
import java.time.Instant
import java.time.ZoneOffset

/** The shared merge cases (shared/conformance/sync/merge.json). Mirrors apps/web/test/sync-merge.test.ts. */
class SyncMergeTest {
    private val shared = Shared.json("conformance/sync/merge.json").jsonObject
    private val defaults = shared.getValue("defaults").jsonObject
    private val now = Clock.fixed(Instant.parse(shared.getValue("now").jsonPrimitive.content), ZoneOffset.UTC)

    private fun bind(st: SQLiteStatement, values: Collection<JsonElement>) = values.forEachIndexed { i, v ->
        val p = v as JsonPrimitive
        if (p is JsonNull) st.bindNull(i + 1) else if (p.isString) st.bindText(i + 1, p.content) else st.bindLong(i + 1, p.content.toLong())
    }

    private fun run(db: SQLiteConnection, sql: String, values: Collection<JsonElement>) = db.prepare(sql).use { bind(it, values); it.step() }

    private fun insert(db: SQLiteConnection, table: String, row: JsonObject) {
        val all = defaults + row
        run(db, "INSERT INTO $table (${all.keys.joinToString()}) VALUES (${all.keys.joinToString { "?" }})", all.values)
        if (table == "photo") db.prepare("INSERT INTO photo_file (photo_id, jpeg) VALUES (?, x'ffd8ffe0')").use { it.bindText(1, row.text("id")); it.step() }
    }

    private fun JsonObject.text(name: String) = getValue(name).jsonPrimitive.content
    private fun JsonObject.list(name: String) = this[name]?.jsonArray.orEmpty()

    @Test
    fun `merges like the shared cases`() {
        for (case in shared.list("cases").map { it.jsonObject }) TestUserDb.open().use { db -> check(case.text("name"), case, db) }
    }

    private fun SQLiteConnection.use(block: (SQLiteConnection) -> Unit) = try { block(this) } finally { close() }

    private fun check(name: String, case: JsonObject, db: SQLiteConnection) {
        for ((table, rows) in case["here"]?.jsonObject.orEmpty()) for (row in rows.jsonArray) insert(db, table, row.jsonObject)
        for (k in case.list("known").map { it.jsonObject }) {
            run(db, "INSERT INTO sync_meta (record_id, table_name, server_version, synced_hlc) VALUES (?, ?, ?, ?)", listOf("id", "table", "version", "hlc").map(k::getValue))
        }
        val sync = UserRepo.open(db, now).sync
        case.list("pulled").forEachIndexed { i, page ->
            sync.apply(page.jsonArray.map { it.jsonObject }.map { pulled ->
                val record = pulled.getValue("record").jsonObject
                val row = record.getValue("row").jsonObject
                val full = JsonObject(mapOf("table" to record.getValue("table"), "row" to JsonObject(defaults + row)))
                PulledRecord("${record.text("table")}-${row.text("id")}", pulled.getValue("version").jsonPrimitive.int, full.toString())
            }, "epoch", i + 1L)
        }
        sync.settle()
        for ((table, rows) in case.getValue("rows").jsonObject) {
            assertEquals(name, rows.jsonArray.size.toString(), one(db, "SELECT count(*) FROM $table"))
            for (row in rows.jsonArray.map { it.jsonObject }) for ((column, value) in row) {
                val stored = one(db, "SELECT $column FROM $table WHERE id = '${row.text("id")}'")
                val expected = (value as JsonPrimitive).takeIf { it !is JsonNull }?.content
                if (expected == "*") assertFalse("$name: $column", stored == null) else assertEquals("$name: $column", expected, stored)
            }
        }
        val pending = sync.pending(100)
        val push = case.list("push").map { it.jsonObject }
        assertEquals(name, push.map { it.text("id") to it.getValue("base").jsonPrimitive.int }, pending.map { it.id to it.base })
        push.zip(pending).forEach { (expected, found) ->
            val row = Json.parseToJsonElement(found.json).jsonObject.getValue("row").jsonObject
            for ((column, value) in expected.getValue("row").jsonObject) assertEquals("$name: $column", value, row[column])
        }
        assertEquals(name, case["held"]?.jsonPrimitive?.content ?: "0", one(db, "SELECT count(*) FROM sync_held"))
        assertEquals(name, mapOf("sync_epoch" to "epoch", "sync_since" to case.list("pulled").size.toString()), sync.settings())
    }

    private fun one(db: SQLiteConnection, sql: String): String? = db.prepare(sql).use { if (it.step() && !it.isNull(0)) it.getText(0) else null }
}
