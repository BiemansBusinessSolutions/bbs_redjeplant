package nl.redjeplant.app.data

import android.content.Context
import android.graphics.BitmapFactory
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException

/** The photos of the plant guide, from the site. Android may remove the kept copies when it needs the room. */
class GalleryPhotos(private val context: Context) {
    /** The photo at [path] of the site, or null when it cannot be had. */
    suspend fun load(path: String): ImageBitmap? = withContext(Dispatchers.IO) {
        runCatching {
            val file = File(context.cacheDir, "gallery/${path.substringAfterLast('/')}")
            if (!file.exists()) {
                val bytes = Site.get(Site.URL + path, "image/*") { connection ->
                    if (connection.responseCode != 200) throw IOException("photo: HTTP ${connection.responseCode}")
                    connection.inputStream.use { it.readBytes() }
                }
                file.parentFile!!.mkdirs()
                // Through a second file: half a photo must never stay.
                val new = File.createTempFile("new", null, file.parentFile)
                new.writeBytes(bytes)
                if (!new.renameTo(file)) new.delete()
            }
            BitmapFactory.decodeFile(file.path)?.asImageBitmap()
        }.getOrNull()
    }
}
