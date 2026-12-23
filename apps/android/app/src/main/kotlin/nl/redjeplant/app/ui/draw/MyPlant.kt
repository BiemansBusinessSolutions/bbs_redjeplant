package nl.redjeplant.app.ui.draw

import android.graphics.ImageDecoder
import android.util.LruCache
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import nl.redjeplant.app.data.UserDbStore
import nl.redjeplant.app.ui.theme.Rjp
import nl.redjeplant.core.userdb.PlantLook
import java.nio.ByteBuffer

/** The photos of someone's own plants, read from the user DB. */
class OwnPhotos(private val userDb: UserDbStore) {
    /** The last photos, so that scrolling back or returning to a screen shows them at once. */
    private val bitmaps = object : LruCache<Pair<String, Int>, ImageBitmap>(24 * 1024) {
        override fun sizeOf(key: Pair<String, Int>, value: ImageBitmap) = value.width * value.height * 4 / 1024
    }

    internal fun ready(id: String, width: Int): ImageBitmap? = bitmaps[id to width]

    /** The photo, just large enough to fill a frame of this width; null if there is none that can be shown. */
    internal suspend fun load(id: String, width: Int): ImageBitmap? = ready(id, width) ?: runCatching {
        val picture = userDb.read { it.getPhoto(id) } ?: return null
        withContext(Dispatchers.Default) {
            ImageDecoder.decodeBitmap(ImageDecoder.createSource(ByteBuffer.wrap(picture.jpeg))) { decoder, info, _ ->
                val scale = maxOf(width.toDouble() / info.size.width, width / FRAME.toDouble() / info.size.height)
                if (scale < 1) decoder.setTargetSize((info.size.width * scale).toInt().coerceAtLeast(1), (info.size.height * scale).toInt().coerceAtLeast(1))
            }.asImageBitmap()
        }.also { bitmaps.put(id to width, it) }
    }.getOrNull()
}

val LocalOwnPhotos = staticCompositionLocalOf<OwnPhotos> { error("no photos") }

private const val FRAME = 3f / 4f

/** The photo of someone's own plant in an arched frame, in the place of a drawing. Decoration next to its name. */
@Composable
fun Framed(photoId: String, modifier: Modifier = Modifier) {
    val photos = LocalOwnPhotos.current
    var width by remember { mutableIntStateOf(0) }
    var bitmap by remember(photoId) { mutableStateOf(if (width > 0) photos.ready(photoId, width) else null) }
    LaunchedEffect(photoId, width) { if (width > 0) bitmap = photos.load(photoId, width) }
    val shape = RoundedCornerShape(topStartPercent = 50, topEndPercent = 50, bottomEndPercent = 4, bottomStartPercent = 4)
    Box(modifier.aspectRatio(FRAME), contentAlignment = Alignment.BottomCenter) {
        Box(
            Modifier.fillMaxWidth(0.84f).aspectRatio(FRAME).onSizeChanged { width = it.width }
                .clip(shape).background(Rjp.colours.floor),
        ) {
            bitmap?.let { Image(it, contentDescription = null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop) }
            // On top of the photo.
            Box(Modifier.fillMaxSize().border(6.dp, Rjp.colours.accent, shape))
        }
    }
}

/** A plant of someone's own, the way they chose: its photo in a frame, or its drawing. */
@Composable
fun MyPlant(id: String, species: String, look: PlantLook, photoId: String?, modifier: Modifier = Modifier, droop: Float = 0f) {
    if (look.shownAs == PlantLook.FRAMED && photoId != null) Framed(photoId, modifier) else
        Plant(species, modifier, seed = id, look = look, droop = droop)
}
