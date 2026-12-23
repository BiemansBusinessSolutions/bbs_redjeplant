package nl.redjeplant.app.data

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.ColorSpace
import android.graphics.ImageDecoder
import android.net.Uri
import android.util.Size
import androidx.core.content.FileProvider
import androidx.core.graphics.applyCanvas
import androidx.core.graphics.createBitmap
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import nl.redjeplant.core.userdb.Picture
import java.io.ByteArrayOutputStream
import java.io.File
import kotlin.math.roundToInt

/**
 * One photo that was just taken or chosen, in the cache. The camera app writes it through a content URI; a chosen photo is
 * copied, because the permission to read it ends with the app. It is deleted as soon as it is no longer needed.
 */
class PlantPhoto(private val context: Context, folder: String) {
    private val dir = File(context.cacheDir, folder)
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
    suspend fun read(side: Int): Bitmap = read { side.toDouble() / minOf(it.width, it.height) }

    /** The photo as it is kept in My plants (shared/user-db/README.md, Photos): smaller, and without the camera's metadata. */
    suspend fun picture(): Picture {
        val bitmap = read { LONG_SIDE.toDouble() / maxOf(it.width, it.height) }
        return withContext(Dispatchers.Default) {
            // A JPEG has no transparency; without a white ground it would turn black.
            val opaque = if (!bitmap.hasAlpha()) bitmap else
                createBitmap(bitmap.width, bitmap.height).applyCanvas { drawColor(Color.WHITE); drawBitmap(bitmap, 0f, 0f, null) }
            val out = ByteArrayOutputStream()
            check(opaque.compress(Bitmap.CompressFormat.JPEG, QUALITY, out)) { "no picture" }
            Picture(out.toByteArray(), bitmap.width, bitmap.height)
        }
    }

    private suspend fun read(scale: (Size) -> Double): Bitmap = withContext(Dispatchers.IO) {
        ImageDecoder.decodeBitmap(ImageDecoder.createSource(current)) { decoder, info, _ ->
            decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
            decoder.setTargetColorSpace(ColorSpace.get(ColorSpace.Named.SRGB))
            val factor = scale(info.size)
            if (factor < 1) {
                decoder.setTargetSize(maxOf(1, (info.size.width * factor).roundToInt()), maxOf(1, (info.size.height * factor).roundToInt()))
            }
        }
    }

    fun delete() {
        dir.listFiles()?.forEach { it.delete() }
    }

    private companion object {
        const val LONG_SIDE = 1024
        const val QUALITY = 82
    }
}
