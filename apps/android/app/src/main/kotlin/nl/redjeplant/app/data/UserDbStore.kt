package nl.redjeplant.app.data

import android.content.Context
import androidx.sqlite.SQLiteConnection
import androidx.sqlite.driver.bundled.BundledSQLiteDriver
import androidx.sqlite.execSQL
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import nl.redjeplant.core.userdb.Migration
import nl.redjeplant.core.userdb.Migrator
import java.util.concurrent.Executors

/**
 * The local user DB, created by the shared migrations (assets/user-db/, copied from shared/user-db/ at
 * build time). It lives in no-backup storage: user data stays on this device unless the user exports it
 * or, from release 1.1, turns on end-to-end encrypted sync.
 */
class UserDbStore(private val context: Context) {
    private val dispatcher = Executors.newSingleThreadExecutor { Thread(it, "user-db") }.asCoroutineDispatcher()
    private val mutex = Mutex()
    private var connection: SQLiteConnection? = null

    suspend fun <T> use(block: (SQLiteConnection) -> T): T = withContext(dispatcher) {
        val conn = mutex.withLock { connection ?: open().also { connection = it } }
        block(conn)
    }

    private fun open(): SQLiteConnection {
        val assets = context.assets
        val lock = Json.parseToJsonElement(assets.open("user-db/migrations.lock.json").use { it.readBytes().decodeToString() })
            .jsonObject.mapValues { it.value.jsonPrimitive.content }
        val migrations = assets.list("user-db/migrations").orEmpty().filter { it.endsWith(".sql") }.map { name ->
            Migration(name, assets.open("user-db/migrations/$name").use { it.readBytes().decodeToString() })
        }
        val file = java.io.File(context.noBackupFilesDir, "user.db")
        val conn = BundledSQLiteDriver().open(file.path)
        conn.execSQL("PRAGMA journal_mode = WAL")
        Migrator.migrate(conn, migrations, lock)
        return conn
    }
}
