package nl.redjeplant.app.data

import android.content.Context
import androidx.sqlite.driver.bundled.BundledSQLiteDriver
import androidx.sqlite.execSQL
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import nl.redjeplant.core.userdb.Migration
import nl.redjeplant.core.userdb.Migrator
import nl.redjeplant.core.userdb.UserRepo
import java.io.File
import java.util.concurrent.Executors

/**
 * The local user DB, created by the shared migrations (assets/user-db/, copied from shared/user-db/ at
 * build time). It lives in no-backup storage: user data stays on this device unless the user exports it
 * or turns on end-to-end encrypted sync. One connection, used from one thread.
 */
class UserDbStore(private val context: Context) {
    private val dispatcher = Executors.newSingleThreadExecutor { Thread(it, "user-db") }.asCoroutineDispatcher()
    private val mutex = Mutex()
    private var repo: UserRepo? = null
    private val _revision = MutableStateFlow(0)

    /** Increases after every write, so screens can reload. */
    val revision: StateFlow<Int> = _revision.asStateFlow()

    private val _ownChanges = MutableStateFlow(0)

    /** Increases after every write of the user, and not after what sync brings in. */
    val ownChanges: StateFlow<Int> = _ownChanges.asStateFlow()

    /** Sync brought something in: screens have to read again. */
    fun changedBySync() = _revision.update { it + 1 }

    suspend fun <T> read(block: (UserRepo) -> T): T = withContext(dispatcher) { block(open()) }

    suspend fun <T> write(block: (UserRepo) -> T): T = withContext(dispatcher) {
        block(open()).also {
            _revision.update { it + 1 }
            _ownChanges.update { it + 1 }
        }
    }

    private suspend fun open(): UserRepo = mutex.withLock { repo ?: create().also { repo = it } }

    private fun create(): UserRepo {
        val assets = context.assets
        val lock = Json.parseToJsonElement(assets.open("user-db/migrations.lock.json").use { it.readBytes().decodeToString() })
            .jsonObject.mapValues { it.value.jsonPrimitive.content }
        val migrations = assets.list("user-db/migrations").orEmpty().filter { it.endsWith(".sql") }.map { name ->
            Migration(name, assets.open("user-db/migrations/$name").use { it.readBytes().decodeToString() })
        }
        val conn = BundledSQLiteDriver().open(File(context.noBackupFilesDir, "user.db").path)
        conn.execSQL("PRAGMA journal_mode = WAL")
        Migrator.migrate(conn, migrations, lock)
        return UserRepo.open(conn)
    }
}
