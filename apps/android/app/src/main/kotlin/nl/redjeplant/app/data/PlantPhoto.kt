package nl.redjeplant.app.data

import android.content.Context
import android.graphics.Bitmap
import android.graphics.ColorSpace
import android.graphics.ImageDecoder
import android.net.Uri
import androidx.core.content.FileProvider
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

/**
 * The one photo that is being identified, in the cache. The camera app writes it through a content URI; a chosen photo is
 * copied, because the permission to read it ends with the app. It is deleted when the user leaves the result.
 */
class PlantPhoto(private val context: Context) {
    private val dir = File(context.cacheDir, "photo")
    private val current = File(dir, "plant")
    private val incoming = File(dir, "new.jpg")

    /** Where the camera app may write a new photo. */
    fun forCamera(): Uri {
        dir.mkdirs()
        incoming.delete()
        return FileProvider.getUriForFile(context, "${context.packageName}.photo", incoming)
    }

    /** Takes the photo that the camera app wrote; false if there is none. */
    fun accept(): Boolean = incoming.length() > 0 && incoming.renameTo(current)

    suspend fun copy(uri: Uri): Boolean = withContext(Dispatchers.IO) {
        dir.mkdirs()
        runCatching {
            context.contentResolver.openInputStream(uri)!!.use { input -> incoming.outputStream().use { input.copyTo(it) } }
        }.isSuccess && accept()
    }

    /** The photo upright and in sRGB, no larger than needed: its short side is at most [side] pixels. */
    suspend fun read(side: Int): Bitmap = withContext(Dispatchers.IO) {
        ImageDecoder.decodeBitmap(ImageDecoder.createSource(current)) { decoder, info, _ ->
            decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
            decoder.setTargetColorSpace(ColorSpace.get(ColorSpace.Named.SRGB))
            val short = minOf(info.size.width, info.size.height)
            if (short > side) {
                val scale = side.toDouble() / short
                decoder.setTargetSize(maxOf(side, (info.size.width * scale).toInt()), maxOf(side, (info.size.height * scale).toInt()))
            }
        }
    }

    fun delete() {
        dir.listFiles()?.forEach { it.delete() }
    }
}
