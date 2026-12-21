package nl.redjeplant.app.data

import android.content.Context
import androidx.sqlite.SQLiteConnection
import androidx.sqlite.driver.bundled.BundledSQLiteDriver
import androidx.sqlite.driver.bundled.SQLITE_OPEN_READONLY
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import nl.redjeplant.core.plantdb.PlantDb
import nl.redjeplant.core.plantdb.PlantDbManifest
import nl.redjeplant.core.plantdb.PlantDbVerifier
import java.io.File
import java.util.concurrent.Executors

/**
 * The read-only plant DB. The app bundles a signed release (assets/plant-db/); on first use it checks the
 * ML-DSA-65 signature over manifest.json, copies plant.db into app storage under its SHA-384 and checks the
 * size and SHA-384 of the copy before opening it. Every open checks the copy again, so a damaged file is
 * replaced instead of read. One connection, used from one thread.
 */
class PlantDbStore(private val context: Context) {
    private val dispatcher: CoroutineDispatcher = Executors.newSingleThreadExecutor { Thread(it, "plant-db") }.asCoroutineDispatcher()
    private val mutex = Mutex()
    private var opened: Pair<PlantDbManifest, PlantDb>? = null
    private var connection: SQLiteConnection? = null

    /** Runs [block] on the plant-DB thread with the open database. */
    suspend fun <T> use(block: (PlantDb) -> T): T = withContext(dispatcher) {
        val db = mutex.withLock { opened ?: open().also { opened = it } }.second
        block(db)
    }

    suspend fun manifest(): PlantDbManifest = withContext(dispatcher) { mutex.withLock { opened ?: open().also { opened = it } }.first }

    private fun open(): Pair<PlantDbManifest, PlantDb> {
        val assets = context.assets
        val verifier = PlantDbVerifier(assets.open("$ASSETS/plant-db-mldsa65.pub.pem").use { it.readBytes().decodeToString() })
        val manifest = verifier.verifyManifest(
            assets.open("$ASSETS/manifest.json").use { it.readBytes() },
            assets.open("$ASSETS/manifest.sig").use { it.readBytes() },
        )
        val dir = File(context.noBackupFilesDir, "plant-db").apply { mkdirs() }
        val target = File(dir, "${manifest.sha384}.db")
        val valid = target.isFile && runCatching { target.inputStream().use { verifier.verifyDatabase(manifest, it) } }.isSuccess
        if (!valid) {
            val tmp = File(dir, "plant.db.tmp")
            assets.open("$ASSETS/plant.db").use { input -> tmp.outputStream().use { input.copyTo(it) } }
            tmp.inputStream().use { verifier.verifyDatabase(manifest, it) }
            check(tmp.renameTo(target)) { "could not move the plant DB into place" }
        }
        dir.listFiles()?.filter { it != target }?.forEach { it.delete() }
        val conn = BundledSQLiteDriver().open(target.path, SQLITE_OPEN_READONLY)
        connection = conn
        return manifest to PlantDb(conn)
    }

    private companion object {
        const val ASSETS = "plant-db"
    }
}
