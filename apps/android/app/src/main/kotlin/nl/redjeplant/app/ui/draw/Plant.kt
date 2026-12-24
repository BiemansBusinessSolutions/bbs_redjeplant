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
import nl.redjeplant.core.draw.Act
import nl.redjeplant.core.draw.Drawing
import nl.redjeplant.core.draw.DrawnSymptom
import nl.redjeplant.core.draw.Moment
import nl.redjeplant.core.draw.Pot
import nl.redjeplant.core.draw.Recipe
import nl.redjeplant.core.draw.Recipes
import nl.redjeplant.core.draw.Seat
import nl.redjeplant.core.draw.drawPlant
import nl.redjeplant.core.draw.legs
import nl.redjeplant.core.draw.with
import nl.redjeplant.core.userdb.PlantLook
import kotlin.math.roundToInt

// The size of a drawing in its own units, and the room around it: wide leaves reach over the edge.
internal const val WIDE = 300f
internal const val HIGH = 400f
private const val AROUND = 60f

/** The recipes of the drawings, read once in the background. */
class PlantDrawings(private val load: () -> String) {
    private val recipes by lazy { Recipes.parse(load()) }

    suspend fun recipes(): Recipes = withContext(Dispatchers.Default) { recipes }

    private data class Key(val species: String, val seed: String, val look: PlantLook, val symptom: DrawnSymptom?, val droop: Int, val width: Int, val ink: Int, val newPot: Boolean)

    /** The last drawings, so that scrolling back or returning to a screen shows them at once. */
    private val bitmaps = object : LruCache<Key, Still>(48 * 1024) {
        override fun sizeOf(key: Key, value: Still) = value.bitmap.width * value.bitmap.height * 4 / 1024
    }

    private fun key(species: String, seed: String, look: PlantLook, symptom: DrawnSymptom?, droop: Float, width: Int, ink: Int, newPot: Boolean) =
        Key(species, seed, look, symptom, (droop * 100).roundToInt(), width, ink, newPot)

    internal fun ready(species: String, seed: String, look: PlantLook, symptom: DrawnSymptom?, droop: Float, width: Int, ink: Int, newPot: Boolean): Still? =
        bitmaps[key(species, seed, look, symptom, droop, width, ink, newPot)]

    internal suspend fun draw(species: String, seed: String, look: PlantLook, symptom: DrawnSymptom?, droop: Float, width: Int, ink: Int, newPot: Boolean): Still {
        val key = key(species, seed, look, symptom, droop, width, ink, newPot)
        return bitmaps[key] ?: withContext(Dispatchers.Default) {
            val scale = width / WIDE
            val bitmap = createBitmap(((WIDE + 2 * AROUND) * scale).roundToInt(), ((HIGH + 2 * AROUND) * scale).roundToInt(), Bitmap.Config.ARGB_8888)
            val canvas = android.graphics.Canvas(bitmap)
            canvas.scale(scale, scale)
            canvas.translate(AROUND, AROUND)
            val drawing = plant(species, seed, look, symptom, key.droop / 100.0, newPot, null)
            SvgDrawing.parse(drawing, withLegs = false).draw(canvas, ink)
            Still(bitmap.asImageBitmap(), drawing.seat).also { bitmaps.put(key, it) }
        }
    }

    /** The plant while something happens to it. A frame is seen once, so it is not kept. */
    internal suspend fun frame(species: String, seed: String, look: PlantLook, droop: Float, newPot: Boolean, moment: Moment): SvgDrawing =
        withContext(Dispatchers.Default) { SvgDrawing.parse(plant(species, seed, look, null, droop.toDouble(), newPot, moment)) }

    private fun plant(species: String, seed: String, look: PlantLook, symptom: DrawnSymptom?, droop: Double, newPot: Boolean, moment: Moment?): Drawing {
        val healthy = recipes.of(look.drawing ?: species)
        val chosen = recipes.pot(seed, look).let { if (newPot) it.copy(scale = it.scale * Act.NEW_POT) else it }
        // With a symptom the pot has its usual size, as on the site: what is wrong must be easy to see.
        return if (symptom == null) drawPlant(healthy, droop, chosen, moment = moment) else
            drawPlant(healthy.with(symptom), droop, Pot(chosen.colour, chosen.shape, growth = symptom.growth), sad = true)
    }
}

/** A drawing without its legs, and where they belong. */
internal class Still(val bitmap: ImageBitmap, val seat: Seat?)

private val NO_LOOK = PlantLook()

val LocalPlantDrawings = staticCompositionLocalOf<PlantDrawings> { error("no plant drawings") }

/**
 * A drawn plant, 3 wide by 4 high. Decoration next to its name, so it has no description for TalkBack.
 *
 * @param species the scientific name; decides what is drawn. Empty draws a plain leafy plant.
 * @param seed decides the pot: the species in the guide, the plant's own id in My plants.
 * @param look what the owner chose for this plant: its pot, its size, another drawing.
 * @param symptom show this wrong with it, for the plant check.
 * @param droop 0 is well watered, 1 is very thirsty. A change is animated: a watered plant perks up.
 * @param grow let it grow out of the ground when it appears.
 * @param done what was just done for it: shown once. Taking it away stops it.
 */
@Composable
fun Plant(
    species: String,
    modifier: Modifier = Modifier,
    seed: String = species,
    look: PlantLook = NO_LOOK,
    symptom: DrawnSymptom? = null,
    droop: Float = symptom?.droop?.toFloat() ?: 0f,
    grow: Boolean = false,
    done: Done? = null,
) {
    val drawings = LocalPlantDrawings.current
    val ink = Rjp.colours.text.toArgb()
    var width by remember { mutableIntStateOf(0) }
    val hang = remember(species, seed, symptom) { Animatable(droop) }
    // After repotting it stays in its new pot for as long as people look at it.
    var newPot by remember(species, seed) { mutableStateOf(done?.shown == true && done.act == Act.repotted) }
    var still by remember(species, seed, symptom, ink) { mutableStateOf(if (width > 0) drawings.ready(species, seed, look, symptom, droop, width, ink, newPot) else null) }
    var frame by remember(species, seed) { mutableStateOf<SvgDrawing?>(null) }
    val swings = LocalSwings.current
    val pair = remember(swings) { swings.next() }
    val grown = remember(species) { Animatable(if (grow) 0f else 1f) }

    // Animations take no time when the user turned them off in Android's settings.
    LaunchedEffect(hang, droop) { if (hang.value != droop) hang.animateTo(droop, tween(900, easing = FastOutSlowInEasing)) }
    LaunchedEffect(species, seed, done) {
        if (done == null) newPot = false
        if (done == null || done.shown) return@LaunchedEffect
        // How thirsty it was when the watering can came.
        val thirsty = hang.value
        try {
            done.play { moment -> frame = drawings.frame(species, seed, look, if (moment.act == Act.watered) thirsty else hang.value, newPot, moment) }
            if (done.act == Act.repotted) {
                if (width > 0) still = drawings.draw(species, seed, look, symptom, hang.value, width, ink, newPot = true)
                newPot = true
            }
        } finally {
            frame = null
        }
    }
    LaunchedEffect(species, seed, look, symptom, ink, width, newPot) {
        if (width == 0) return@LaunchedEffect
        // Frames that come faster than they can be drawn are left out.
        snapshotFlow { hang.value }.conflate().collect { value ->
            still = drawings.draw(species, seed, look, symptom, value, width, ink, newPot)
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
        frame?.let {
            drawSvg(it, ink)
            return@Canvas
        }
        still?.let {
            val scale = size.width / WIDE
            val around = -(AROUND * scale).roundToInt()
            drawImage(
                it.bitmap, dstOffset = IntOffset(around, around),
                dstSize = IntSize(((WIDE + 2 * AROUND) * scale).roundToInt(), ((HIGH + 2 * AROUND) * scale).roundToInt()),
            )
            it.seat?.let { seat -> drawSvg(SvgDrawing.parse(seat.legs(swings.legs(pair))), ink) }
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
