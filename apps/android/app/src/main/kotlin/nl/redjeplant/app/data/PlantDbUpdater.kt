package nl.redjeplant.app.data

import android.content.Context
import android.util.Log
import androidx.sqlite.driver.bundled.BundledSQLiteDriver
import androidx.sqlite.driver.bundled.SQLITE_OPEN_READONLY
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.withContext
import nl.redjeplant.core.plantdb.PlantDb
import nl.redjeplant.core.plantdb.PlantDbUpdates
import nl.redjeplant.core.plantdb.PlantDbUpdates.Outcome
import nl.redjeplant.core.plantdb.requireFits
import java.io.File
import java.io.IOException
import java.io.InputStream

/**
 * Fetches newer plant data from the site when the app comes on the screen, at most once a day (ADR 0021). The app works
 * with it from its next start. If anything goes wrong, the app keeps the data it has.
 */
class PlantDbUpdater(
    context: Context,
    private val plantDb: PlantDbStore,
    private val identifier: PlantIdentifier,
    private val source: PlantDbUpdates.Source = PlantDbUpdates.Source(::fetch),
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val busy = Mutex()

    /** Its date is the moment of the last check. */
    private val checked = File(context.noBackupFilesDir, "plant-db-checked")

    fun checkDaily() {
        scope.launch {
            if (!busy.tryLock()) return@launch
            try {
                if (System.currentTimeMillis() - checked.lastModified() in 0 until DAY) return@launch
                val outcome = check()
                Log.i(TAG, "plant data: $outcome")
                markChecked()
            } catch (e: IOException) {
                Log.i(TAG, "plant data: no answer", e) // Again the next time the app opens.
            } catch (e: Exception) {
                Log.w(TAG, "plant data: not used", e)
                runCatching { markChecked() }
            } finally {
                busy.unlock()
            }
        }
    }

    suspend fun check(): Outcome {
        val current = plantDb.manifest()
        return withContext(Dispatchers.IO) {
            plantDb.updates.download(current, source) { manifest, file ->
                BundledSQLiteDriver().open(file.path, SQLITE_OPEN_READONLY).use { PlantDb(it).requireFits(manifest, identifier.species) }
            }
        }
    }

    private fun markChecked() {
        checked.writeText("")
        checked.setLastModified(System.currentTimeMillis())
    }

    private companion object {
        const val TAG = "PlantDbUpdater"
        const val DAY = 24 * 60 * 60 * 1000L

        fun fetch(path: String, block: (InputStream) -> Unit) =
            Site.get(Site.URL + path, "application/json, application/octet-stream") { connection ->
                if (connection.responseCode != 200) throw IOException("$path: HTTP ${connection.responseCode}")
                connection.inputStream.use(block)
            }
    }
}
