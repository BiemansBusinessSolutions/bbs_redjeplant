package nl.redjeplant.core

import androidx.sqlite.driver.bundled.BundledSQLiteDriver
import androidx.sqlite.execSQL
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import nl.redjeplant.core.sql.SqlScript
import nl.redjeplant.core.userdb.Migration
import nl.redjeplant.core.userdb.Migrator
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class UserDbMigrationTest {
    private val migrations = Shared.dir.resolve("user-db/migrations").listFiles { f -> f.name.endsWith(".sql") }!!
        .map { Migration(it.name, it.readText()) }
    private val lock = Shared.json("user-db/migrations.lock.json").jsonObject.mapValues { it.value.jsonPrimitive.content }

    @Test
    fun runsTheSharedMigrationsOnceWithTheBundledSqlite() {
        BundledSQLiteDriver().open(":memory:").use { db ->
            assertEquals(migrations.map { it.name }.sorted(), Migrator.migrate(db, migrations, lock))
            assertEquals(emptyList<String>(), Migrator.migrate(db, migrations, lock))
            val tables = mutableListOf<String>()
            db.prepare("SELECT name FROM sqlite_schema WHERE type = 'table' ORDER BY name").use { while (it.step()) tables += it.getText(0) }
            assertTrue(tables.containsAll(listOf("plant", "care_event", "photo", "observation", "reminder", "setting", "sync_meta")))
            // STRICT and the CHECK constraints are live.
            assertThrows(Exception::class.java) {
                db.execSQL("INSERT INTO plant (id, created_at, updated_at, hlc) VALUES ('NOT-A-UUID', 'x', 'x', 'x')")
            }
            // Foreign keys are on.
            assertThrows(Exception::class.java) {
                db.execSQL(
                    "INSERT INTO care_event (id, plant_id, type, occurred_at, created_at, updated_at, hlc) VALUES " +
                        "('01a27998-d2ba-76e8-a28f-e7d152df59ba', '01a27998-d2ba-76e8-a28f-e7d152df59bb', 'watered', '2026-01-30T00:30:00+01:00', 'x', 'x', 'x')",
                )
            }
        }
    }

    @Test
    fun refusesAMigrationThatDoesNotMatchTheLock() {
        val changed = migrations.map { Migration(it.name, it.sql + "\n-- changed\n") }
        BundledSQLiteDriver().open(":memory:").use { db ->
            assertThrows(IllegalStateException::class.java) { Migrator.migrate(db, changed, lock) }
        }
    }

    @Test
    fun splitsScripts() {
        assertEquals(
            listOf("CREATE TABLE a (x TEXT CHECK (x <> ';'))", "SELECT \"a;b\""),
            SqlScript.split("-- c; d\nCREATE TABLE a (x TEXT CHECK (x <> ';'));\n/* ; */ SELECT \"a;b\";\n"),
        )
    }
}
