package nl.redjeplant.app.data

import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import nl.redjeplant.core.legal.LegalDetails
import java.io.File
import java.io.IOException

/**
 * Who makes the app, for the About part of the settings: fetched from the site when that screen opens, with the last
 * copy kept for when there is no internet.
 */
class LegalStore(private val context: Context, private val url: String = "${Site.URL}/v1/legal") {
    private val file get() = File(context.noBackupFilesDir, "legal.json")

    /** The kept copy first (if any), then the current details. */
    val details: Flow<LegalDetails?> = flow {
        emit(runCatching { LegalDetails.parse(file.readText()) }.getOrNull())
        val (status, body) = runCatching { fetch() }.getOrNull() ?: return@flow
        if (status == 503) {
            // Not available: show nothing rather than an outdated copy.
            file.delete()
            emit(null)
        } else if (status == 200) {
            LegalDetails.parse(body)?.let {
                try {
                    file.writeText(it.toJson())
                } catch (_: IOException) {
                    // Then there is no copy for next time.
                }
                emit(it)
            }
        }
    }.flowOn(Dispatchers.IO)

    private fun fetch(): Pair<Int, String> = Site.get(url, "application/json") { connection ->
        val status = connection.responseCode
        if (status != 200) return@get status to ""
        val bytes = connection.inputStream.use { input ->
            val buffer = ByteArray(MAX_BYTES + 1)
            var size = 0
            while (size < buffer.size) {
                val read = input.read(buffer, size, buffer.size - size)
                if (read < 0) break
                size += read
            }
            check(size <= MAX_BYTES) { "response too large" }
            buffer.copyOf(size)
        }
        status to bytes.decodeToString()
    }

    private companion object {
        const val MAX_BYTES = 16 * 1024
    }
}
