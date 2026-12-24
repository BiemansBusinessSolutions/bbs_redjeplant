package nl.redjeplant.app.ui.draw

import android.graphics.Bitmap
import android.graphics.BlendMode
import android.graphics.Canvas
import android.graphics.ImageDecoder
import android.graphics.Paint
import android.graphics.RectF
import android.util.LruCache
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.unit.dp
import androidx.core.graphics.applyCanvas
import androidx.core.graphics.createBitmap
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import nl.redjeplant.app.data.UserDbStore
import nl.redjeplant.app.ui.theme.Rjp
import nl.redjeplant.core.cutout.Cutout
import nl.redjeplant.core.userdb.Picture
import nl.redjeplant.core.userdb.PlantLook
import java.nio.ByteBuffer
import kotlin.math.roundToInt

/** The photos of someone's own plants, read from the user DB. */
class OwnPhotos(private val userDb: UserDbStore) {
    /** Goes up when a photo is cut out in another way. */
    internal var version by mutableIntStateOf(0)
        private set

    /** The last photos, so that scrolling back or returning to a screen shows them at once. */
    private val bitmaps = object : LruCache<Triple<String, Int, Boolean>, ImageBitmap>(24 * 1024) {
        override fun sizeOf(key: Triple<String, Int, Boolean>, value: ImageBitmap) = value.width * value.height * 4 / 1024
    }

    fun changed(id: String) {
        bitmaps.snapshot().keys.filter { it.first == id && it.third }.forEach(bitmaps::remove)
        version++
    }

    internal fun ready(id: String, width: Int, cutout: Boolean): ImageBitmap? = bitmaps[Triple(id, width, cutout)]

    /** The plant without its background, just large enough for a drawing of this width; null if it has not been cut out. */
    internal suspend fun cutout(id: String, width: Int): ImageBitmap? = ready(id, width, true) ?: runCatching {
        val picture = userDb.read { it.getPhoto(id) } ?: return null
        val cutout = picture.cutout ?: return null
        withContext(Dispatchers.Default) {
            val box = Cutout.box(cutout)
            val scale = minOf(1f, width / ((box.right - box.left) * picture.width), width / FRAME / ((box.bottom - box.top) * picture.height))
            val photo = decode(picture, scale)
            createBitmap(
                ((box.right - box.left) * photo.width).roundToInt().coerceAtLeast(1), ((box.bottom - box.top) * photo.height).roundToInt().coerceAtLeast(1),
            ).applyCanvas {
                translate(-box.left * photo.width, -box.top * photo.height)
                drawCutout(photo, cutout)
            }.asImageBitmap()
        }.also { bitmaps.put(Triple(id, width, true), it) }
    }.getOrElse { if (it is CancellationException) throw it else null }

    /** The photo, just large enough to fill a frame of this width; null if there is none that can be shown. */
    internal suspend fun load(id: String, width: Int): ImageBitmap? = ready(id, width, false) ?: runCatching {
        val picture = userDb.read { it.getPhoto(id) } ?: return null
        withContext(Dispatchers.Default) {
            ImageDecoder.decodeBitmap(ImageDecoder.createSource(ByteBuffer.wrap(picture.jpeg))) { decoder, info, _ ->
                val scale = maxOf(width.toDouble() / info.size.width, width / FRAME.toDouble() / info.size.height)
                if (scale < 1) decoder.setTargetSize((info.size.width * scale).toInt().coerceAtLeast(1), (info.size.height * scale).toInt().coerceAtLeast(1))
            }.asImageBitmap()
        }.also { bitmaps.put(Triple(id, width, false), it) }
    }.getOrElse { if (it is CancellationException) throw it else null }
}

private fun decode(picture: Picture, scale: Float): Bitmap =
    ImageDecoder.decodeBitmap(ImageDecoder.createSource(ByteBuffer.wrap(picture.jpeg))) { decoder, info, _ ->
        decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
        if (scale < 1) decoder.setTargetSize((info.size.width * scale).roundToInt().coerceAtLeast(1), (info.size.height * scale).roundToInt().coerceAtLeast(1))
    }

/** Draws only the plant in the photo, with a soft edge. */
private fun Canvas.drawCutout(photo: Bitmap, cutout: ByteArray) {
    val alpha = Cutout.alpha(cutout)
    val mask = createBitmap(Cutout.SIDE, Cutout.SIDE)
    mask.setPixels(IntArray(alpha.size) { alpha[it] shl 24 }, 0, Cutout.SIDE, 0, 0, Cutout.SIDE, Cutout.SIDE)
    val area = RectF(0f, 0f, photo.width.toFloat(), photo.height.toFloat())
    saveLayer(area, null)
    drawBitmap(mask, null, area, Paint(Paint.FILTER_BITMAP_FLAG))
    drawBitmap(photo, 0f, 0f, Paint().apply { blendMode = BlendMode.SRC_IN })
    restore()
}

/** The whole photo, with what is not in the cut-out faded. [onTap] gets the place as fractions of its width and height. */
@Composable
fun CutoutPhoto(picture: Picture, description: String, onTap: (Double, Double) -> Unit, modifier: Modifier = Modifier) {
    val cutout = picture.cutout ?: return
    val tap by rememberUpdatedState(onTap)
    val photo by produceState<Bitmap?>(null, picture.jpeg) { value = withContext(Dispatchers.Default) { runCatching { decode(picture, 1f) }.getOrNull() } }
    val plant by produceState<ImageBitmap?>(null, photo, cutout) {
        val whole = photo ?: return@produceState
        value = withContext(Dispatchers.Default) { createBitmap(whole.width, whole.height).applyCanvas { drawCutout(whole, cutout) }.asImageBitmap() }
    }
    Box(
        modifier.aspectRatio(picture.width.toFloat() / picture.height).clip(MaterialTheme.shapes.medium).background(Rjp.colours.floor)
            .pointerInput(Unit) { detectTapGestures { tap(it.x.toDouble() / size.width, it.y.toDouble() / size.height) } },
    ) {
        photo?.let { whole -> Image(remember(whole) { whole.asImageBitmap() }, description, Modifier.fillMaxSize(), alpha = 0.3f) }
        plant?.let { Image(it, contentDescription = null, Modifier.fillMaxSize()) }
    }
}

val LocalOwnPhotos = staticCompositionLocalOf<OwnPhotos> { error("no photos") }

private const val FRAME = 3f / 4f

/** The photo of someone's own plant in an arched frame, in the place of a drawing. Decoration next to its name. */
@Composable
fun Framed(photoId: String, modifier: Modifier = Modifier, done: Done? = null) {
    val photos = LocalOwnPhotos.current
    var width by remember { mutableIntStateOf(0) }
    var bitmap by remember(photoId) { mutableStateOf(if (width > 0) photos.ready(photoId, width, false) else null) }
    LaunchedEffect(photoId, width) { if (width > 0) bitmap = photos.load(photoId, width) }
    val shape = RoundedCornerShape(topStartPercent = 50, topEndPercent = 50, bottomEndPercent = 4, bottomStartPercent = 4)
    PhotoDone(done, modifier.aspectRatio(FRAME)) {
        Box(
            Modifier.align(Alignment.BottomCenter).fillMaxWidth(0.84f).aspectRatio(FRAME).onSizeChanged { width = it.width }
                .clip(shape).background(Rjp.colours.floor),
        ) {
            bitmap?.let { Image(it, contentDescription = null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop) }
            // On top of the photo.
            Box(Modifier.fillMaxSize().border(6.dp, Rjp.colours.accent, shape))
        }
    }
}

/** The plant in the photo, without its background, in the place of a drawing. Without a cut-out it is the photo in its frame. */
@Composable
fun CutoutPlant(photoId: String, modifier: Modifier = Modifier, done: Done? = null) {
    val photos = LocalOwnPhotos.current
    var width by remember { mutableIntStateOf(0) }
    var bitmap by remember(photoId) { mutableStateOf<ImageBitmap?>(null) }
    var none by remember(photoId) { mutableStateOf(false) }
    LaunchedEffect(photoId, width, photos.version) {
        if (width > 0) {
            bitmap = photos.cutout(photoId, width)
            none = bitmap == null
        }
    }
    if (none) Framed(photoId, modifier, done) else PhotoDone(done, modifier.aspectRatio(FRAME).onSizeChanged { width = it.width }) {
        bitmap?.let { Image(it, contentDescription = null, Modifier.fillMaxSize(), alignment = Alignment.BottomCenter) }
    }
}

/** A plant of someone's own, the way they chose: cut out of its photo, its photo in a frame, or its drawing. [done] is what was just done for it. */
@Composable
fun MyPlant(id: String, species: String, look: PlantLook, photoId: String?, modifier: Modifier = Modifier, droop: Float = 0f, done: Done? = null) {
    when {
        photoId != null && look.shownAs == PlantLook.CUTOUT -> CutoutPlant(photoId, modifier, done)
        photoId != null && look.shownAs == PlantLook.FRAMED -> Framed(photoId, modifier, done)
        else -> Plant(species, modifier, seed = id, look = look, droop = droop, done = done)
    }
}
