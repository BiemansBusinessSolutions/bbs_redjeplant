package nl.redjeplant.core

import androidx.sqlite.SQLiteConnection
import androidx.sqlite.driver.bundled.BundledSQLiteDriver
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import nl.redjeplant.core.userdb.Migration
import nl.redjeplant.core.userdb.Migrator

/** An empty user DB in memory. */
object TestUserDb {
    private val migrations = Shared.dir.resolve("user-db/migrations").listFiles { f -> f.name.endsWith(".sql") }!!.map { Migration(it.name, it.readText()) }
    private val lock = Shared.json("user-db/migrations.lock.json").jsonObject.mapValues { it.value.jsonPrimitive.content }

    fun open(): SQLiteConnection = BundledSQLiteDriver().open(":memory:").also { Migrator.migrate(it, migrations, lock) }
}
