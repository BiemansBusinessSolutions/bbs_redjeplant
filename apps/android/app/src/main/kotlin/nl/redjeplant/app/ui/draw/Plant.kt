package nl.redjeplant.app.ui.draw

import android.graphics.Bitmap
import android.util.LruCache
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.core.graphics.createBitmap
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import nl.redjeplant.app.ui.theme.Rjp
import nl.redjeplant.core.draw.Pot
import nl.redjeplant.core.draw.Recipe
import nl.redjeplant.core.draw.Recipes
import nl.redjeplant.core.draw.drawPlant
import nl.redjeplant.core.userdb.PlantLook
import kotlin.math.roundToInt

// The size of a drawing in its own units, and the room around it: wide leaves reach over the edge.
private const val WIDE = 300f
private const val HIGH = 400f
private const val AROUND = 60f

/** The recipes of the drawings, read once in the background. */
class PlantDrawings(private val load: () -> String) {
    private val recipes by lazy { Recipes.parse(load()) }

    suspend fun recipes(): Recipes = withContext(Dispatchers.Default) { recipes }

    private data class Key(val species: String, val seed: String, val look: PlantLook, val droop: Int, val width: Int, val ink: Int)

    /** The last drawings, so that scrolling back or returning to a screen shows them at once. */
    private val bitmaps = object : LruCache<Key, ImageBitmap>(48 * 1024) {
        override fun sizeOf(key: Key, value: ImageBitmap) = value.width * value.height * 4 / 1024
    }

    private fun key(species: String, seed: String, look: PlantLook, droop: Float, width: Int, ink: Int) = Key(species, seed, look, (droop * 100).roundToInt(), width, ink)

    internal fun ready(species: String, seed: String, look: PlantLook, droop: Float, width: Int, ink: Int): ImageBitmap? =
        bitmaps[key(species, seed, look, droop, width, ink)]

    internal suspend fun draw(species: String, seed: String, look: PlantLook, droop: Float, width: Int, ink: Int): ImageBitmap {
        val key = key(species, seed, look, droop, width, ink)
        return bitmaps[key] ?: withContext(Dispatchers.Default) {
            val scale = width / WIDE
            val bitmap = createBitmap(((WIDE + 2 * AROUND) * scale).roundToInt(), ((HIGH + 2 * AROUND) * scale).roundToInt(), Bitmap.Config.ARGB_8888)
            val canvas = android.graphics.Canvas(bitmap)
            canvas.scale(scale, scale)
            canvas.translate(AROUND, AROUND)
            SvgDrawing.parse(drawPlant(recipes.of(look.drawing ?: species), key.droop / 100.0, recipes.pot(seed, look))).draw(canvas, ink)
            bitmap.asImageBitmap().also { bitmaps.put(key, it) }
        }
    }
}

private val NO_LOOK = PlantLook()

val LocalPlantDrawings = staticCompositionLocalOf<PlantDrawings> { error("no plant drawings") }

/**
 * A drawn plant, 3 wide by 4 high. Decoration next to its name, so it has no description for TalkBack.
 *
 * @param species the scientific name; decides what is drawn. Empty draws a plain leafy plant.
 * @param seed decides the pot: the species in the guide, the plant's own id in My plants.
 * @param look what the owner chose for this plant: its pot, its size, another drawing.
 * @param droop 0 is well watered, 1 is very thirsty. A change is animated: a watered plant perks up.
 * @param grow let it grow out of the ground when it appears.
 */
@Composable
fun Plant(
    species: String,
    modifier: Modifier = Modifier,
    seed: String = species,
    look: PlantLook = NO_LOOK,
    droop: Float = 0f,
    grow: Boolean = false,
) {
    val drawings = LocalPlantDrawings.current
    val ink = Rjp.colours.text.toArgb()
    var width by remember { mutableIntStateOf(0) }
    val hang = remember(species, seed) { Animatable(droop) }
    var bitmap by remember(species, seed, ink) { mutableStateOf(if (width > 0) drawings.ready(species, seed, look, droop, width, ink) else null) }
    val grown = remember(species) { Animatable(if (grow) 0f else 1f) }

    // Animations take no time when the user turned them off in Android's settings.
    LaunchedEffect(hang, droop) { if (hang.value != droop) hang.animateTo(droop, tween(900, easing = FastOutSlowInEasing)) }
    LaunchedEffect(species, seed, look, ink, width) {
        if (width == 0) return@LaunchedEffect
        // Frames that come faster than they can be drawn are left out.
        snapshotFlow { hang.value }.conflate().collect { value ->
            bitmap = drawings.draw(species, seed, look, value, width, ink)
            if (grown.value == 0f) launch { grown.animateTo(1f, tween(520, easing = CubicBezierEasing(0.2f, 1.1f, 0.4f, 1f))) }
        }
    }
    Canvas(
        modifier.aspectRatio(3f / 4f).onSizeChanged { width = it.width }.graphicsLayer {
            transformOrigin = TransformOrigin(0.5f, 1f)
            scaleX = 0.72f + 0.28f * grown.value
            scaleY = 0.3f + 0.7f * grown.value
        },
    ) {
        bitmap?.let {
            val scale = size.width / WIDE
            val around = -(AROUND * scale).roundToInt()
            drawImage(
                it, dstOffset = IntOffset(around, around),
                dstSize = IntSize(((WIDE + 2 * AROUND) * scale).roundToInt(), ((HIGH + 2 * AROUND) * scale).roundToInt()),
            )
        }
    }
}

/** A pot without a plant, 4 wide by 3 high. Decoration, like [Plant]. */
@Composable
fun EmptyPot(pot: Pot, modifier: Modifier = Modifier) {
    val drawing = remember(pot) { SvgDrawing.parse(drawPlant(Recipe.NOTHING, pot = pot)) }
    Canvas(modifier.aspectRatio(4f / 3f)) {
        drawIntoCanvas { canvas ->
            // The part of the drawing where the pot stands.
            val scale = size.width / 140
            canvas.save()
            canvas.scale(scale, scale)
            canvas.translate(-80f, -298f)
            drawing.draw(canvas.nativeCanvas, 0)
            canvas.restore()
        }
    }
}
