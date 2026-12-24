package nl.redjeplant.app.ui.draw

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.MotionDurationScale
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.nativeCanvas
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import nl.redjeplant.core.draw.Act
import nl.redjeplant.core.draw.Moment
import nl.redjeplant.core.draw.PhotoMoment
import nl.redjeplant.core.draw.onPhoto
import kotlin.coroutines.coroutineContext

/** What was just done for a plant. Its drawing shows it once: for the next time there is a new object. */
class Done(val act: Act) {
    internal var shown = false
        private set

    /** Gives every frame its moment, and returns when it is over. */
    internal suspend fun play(frame: suspend (Moment) -> Unit) {
        if (shown) return
        shown = true
        // Android's setting for animations: 0 is off.
        val pace = coroutineContext[MotionDurationScale]?.scaleFactor ?: 1f
        if (pace == 0f) return
        val start = withFrameNanos { it }
        while (true) {
            val ms = (withFrameNanos { it } - start) / 1e6 / pace
            if (ms >= act.milliseconds) return
            frame(Moment(act, ms))
        }
    }

    companion object {
        /** Null for a care event without anything to see. */
        fun of(careEvent: String): Done? = Act.of(careEvent)?.let(::Done)
    }
}

/** Draws in the units of a plant drawing, on the whole width. */
internal fun DrawScope.drawSvg(drawing: SvgDrawing, ink: Int) = drawIntoCanvas { canvas ->
    val scale = size.width / WIDE
    canvas.save()
    canvas.scale(scale, scale)
    drawing.draw(canvas.nativeCanvas, ink)
    canvas.restore()
}

/** A photo of a plant, with what was just [done] for it in front of it. */
@Composable
internal fun PhotoDone(done: Done?, modifier: Modifier, photo: @Composable BoxScope.() -> Unit) {
    var now by remember { mutableStateOf<Pair<PhotoMoment, SvgDrawing>?>(null) }
    LaunchedEffect(done) {
        try {
            done?.play { moment -> now = withContext(Dispatchers.Default) { moment.onPhoto().let { it to SvgDrawing.parse(it.scene) } } }
        } finally {
            now = null
        }
    }
    Box(modifier) {
        Box(
            Modifier.matchParentSize().graphicsLayer {
                val photoNow = now?.first ?: return@graphicsLayer
                transformOrigin = TransformOrigin(0.5f, 1f)
                translationY = -(photoNow.up / HIGH * size.height).toFloat()
                rotationZ = photoNow.turn.toFloat()
                scaleY = photoNow.stretch.toFloat()
            },
            content = photo,
        )
        Canvas(Modifier.matchParentSize()) { now?.let { drawSvg(it.second, 0) } }
    }
}
