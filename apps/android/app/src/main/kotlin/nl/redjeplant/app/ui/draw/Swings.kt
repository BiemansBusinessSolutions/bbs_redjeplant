package nl.redjeplant.app.ui.draw

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.MotionDurationScale
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalDensity
import kotlinx.coroutines.channels.Channel
import nl.redjeplant.core.draw.Legs
import nl.redjeplant.core.draw.Swing
import kotlin.coroutines.coroutineContext
import kotlin.math.abs

/** The legs of the plants on the screen, which swing along with its scrolling. */
internal class Swings : NestedScrollConnection {
    private val pairs = Swing.pairs()
    private var count = 0
    private val scrolled = Channel<Unit>(Channel.CONFLATED)

    /** How far the page went up since the last frame, in pixels. */
    private var moved = 0f

    /** Goes up with every step, so that only what draws legs is drawn again. */
    private var step by mutableIntStateOf(0)

    /** The pair of legs for one more drawing. */
    fun next(): Int = count++ % pairs.size

    fun legs(pair: Int): Legs = if (step == 0) Legs.REST else pairs[pair].legs

    override fun onPostScroll(consumed: Offset, available: Offset, source: NestedScrollSource): Offset {
        if (consumed.y != 0f) {
            moved -= consumed.y
            scrolled.trySend(Unit)
        }
        return Offset.Zero
    }

    suspend fun run(density: Float) {
        // Someone who turned animations off sees still legs.
        if (coroutineContext[MotionDurationScale]?.scaleFactor == 0f) return
        for (start in scrolled) {
            var last = withFrameNanos { it }
            var speed = 0.0
            do {
                val now = withFrameNanos { it }
                val seconds = ((now - last) / 1e9).coerceIn(0.001, 0.05)
                last = now
                speed += (moved / density / seconds - speed) * minOf(1.0, seconds * 24)
                moved = 0f
                for (pair in pairs) pair.step(speed, seconds)
                step++
            } while (abs(speed) >= 2 || pairs.any { !it.still })
            step = 0
        }
    }
}

internal val LocalSwings = staticCompositionLocalOf { Swings() }

/** Lets the legs of every plant in [content] swing along when something in it scrolls. */
@Composable
fun SwingingLegs(content: @Composable () -> Unit) {
    val swings = remember { Swings() }
    val density = LocalDensity.current.density
    LaunchedEffect(swings, density) { swings.run(density) }
    CompositionLocalProvider(LocalSwings provides swings) {
        Box(Modifier.fillMaxSize().nestedScroll(swings)) { content() }
    }
}
