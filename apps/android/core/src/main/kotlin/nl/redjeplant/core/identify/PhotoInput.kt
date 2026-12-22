package nl.redjeplant.core.identify

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.float
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlin.math.abs
import kotlin.math.floor

/** What the model expects of a photo: preprocess.json of its release (shared/identification/README.md). */
class PhotoInput(val name: String, val size: Int, val mean: FloatArray, val std: FloatArray, val logitScale: Float) {

    /**
     * The model's input, channel by channel, for a photo of [width] by [height] pixels (0xAARRGGBB, row by row): the centre
     * square, resized like Pillow's antialiased BICUBIC.
     */
    fun tensor(pixels: IntArray, width: Int, height: Int): FloatArray {
        val side = minOf(width, height)
        val left = (width - side) / 2
        val top = (height - side) / 2
        val weights = weights(side, size)
        val out = FloatArray(3 * size * size)
        for (channel in 0..2) {
            val shift = 16 - 8 * channel
            // First every row to its new width, then every column to its new height.
            val rows = FloatArray(side * size)
            for (y in 0 until side) {
                val from = (top + y) * width + left
                for (x in 0 until size) {
                    val w = weights[x]
                    var sum = 0f
                    for (i in w.factors.indices) sum += w.factors[i] * ((pixels[from + w.first + i] shr shift) and 0xff)
                    rows[y * size + x] = byte(sum)
                }
            }
            for (y in 0 until size) {
                val w = weights[y]
                for (x in 0 until size) {
                    var sum = 0f
                    for (i in w.factors.indices) sum += w.factors[i] * rows[(w.first + i) * size + x]
                    out[(channel * size + y) * size + x] = (byte(sum) / 255f - mean[channel]) / std[channel]
                }
            }
        }
        return out
    }

    private class Weights(val first: Int, val factors: FloatArray)

    companion object {
        fun parse(json: String): PhotoInput {
            val o = Json.parseToJsonElement(json).jsonObject
            fun floats(key: String) = o.getValue(key).jsonArray.map { it.jsonPrimitive.float }.toFloatArray().also { require(it.size == 3) { "bad $key" } }
            return PhotoInput(
                o.getValue("input").jsonPrimitive.content, o.getValue("size").jsonPrimitive.int, floats("mean"), floats("std"),
                o.getValue("logit_scale").jsonPrimitive.float,
            )
        }

        /** Pillow rounds to whole colour values after each direction. */
        private fun byte(v: Float): Float = floor(v + 0.5f).coerceIn(0f, 255f)

        /** Which source pixels each target pixel is made of; the filter widens when the photo shrinks. */
        private fun weights(from: Int, to: Int): List<Weights> {
            val scale = from.toDouble() / to
            val stretch = maxOf(scale, 1.0)
            val support = 2.0 * stretch
            return List(to) { target ->
                val centre = (target + 0.5) * scale
                val first = maxOf((centre - support + 0.5).toInt(), 0)
                val last = minOf((centre + support + 0.5).toInt(), from)
                val raw = DoubleArray(last - first) { bicubic((first + it + 0.5 - centre) / stretch) }
                val total = raw.sum()
                Weights(first, FloatArray(raw.size) { (raw[it] / total).toFloat() })
            }
        }

        private fun bicubic(at: Double): Double {
            val x = abs(at)
            return when {
                x < 1 -> (1.5 * x - 2.5) * x * x + 1
                x < 2 -> ((-0.5 * x + 2.5) * x - 4) * x + 2
                else -> 0.0
            }
        }
    }
}
