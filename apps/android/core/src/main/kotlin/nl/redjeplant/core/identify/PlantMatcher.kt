package nl.redjeplant.core.identify

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.float
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.exp

data class Match(val scientificName: String, val similarity: Float, val probability: Float)

/** The most similar plants, best first. [sure]: the first may be presented as the probable one. */
data class Matches(val best: List<Match>, val sure: Boolean)

/** Compares a photo's embedding with every plant (shared/identification/README.md). */
class PlantMatcher(
    val species: List<String>,
    private val vectors: FloatArray,
    private val logitScale: Float,
    private val sureProbability: Float,
    private val sureSimilarity: Float,
) {
    private val dim = vectors.size / species.size

    init {
        require(species.isNotEmpty() && dim * species.size == vectors.size) { "${vectors.size} numbers for ${species.size} plants" }
    }

    fun match(embedding: FloatArray, count: Int = 5): Matches {
        require(embedding.size == dim) { "embedding of ${embedding.size}, expected $dim" }
        val similarity = FloatArray(species.size) { row ->
            var sum = 0f
            for (i in 0 until dim) sum += vectors[row * dim + i] * embedding[i]
            sum
        }
        check(similarity.all { it.isFinite() }) { "the model gave no usable answer" }
        val top = similarity.max()
        val weight = DoubleArray(species.size) { exp(((similarity[it] - top) * logitScale).toDouble()) }
        val total = weight.sum()
        val best = similarity.indices.sortedByDescending { similarity[it] }.take(count)
            .map { Match(species[it], similarity[it], (weight[it] / total).toFloat()) }
        return Matches(best, best[0].probability >= sureProbability && best[0].similarity >= sureSimilarity)
    }

    companion object {
        /** [config] is shared/identification/model.json; [species] and [vectors] are files of the model's release. */
        fun parse(config: String, species: String, vectors: ByteArray, logitScale: Float): PlantMatcher {
            val sure = Json.parseToJsonElement(config).jsonObject.getValue("sure").jsonObject
            return PlantMatcher(
                Json.parseToJsonElement(species).jsonArray.map { it.jsonPrimitive.content }, halfFloats(vectors), logitScale,
                sure.getValue("probability").jsonPrimitive.float, sure.getValue("similarity").jsonPrimitive.float,
            )
        }

        /** The numbers of a NumPy .npy file of little-endian half floats, row by row. */
        internal fun halfFloats(npy: ByteArray): FloatArray {
            val buffer = ByteBuffer.wrap(npy).order(ByteOrder.LITTLE_ENDIAN)
            require(npy.size > 10 && npy.copyOfRange(1, 6).decodeToString() == "NUMPY" && npy[6].toInt() == 1) { "not a .npy file (version 1)" }
            val data = 10 + buffer.getShort(8).toInt()
            val header = npy.copyOfRange(10, data).decodeToString()
            require("'<f2'" in header && "'fortran_order': False" in header) { "unexpected .npy layout: $header" }
            buffer.position(data)
            return FloatArray(buffer.remaining() / 2) { halfToFloat(buffer.getShort().toInt()) }
        }

        private fun halfToFloat(half: Int): Float {
            val sign = if (half and 0x8000 != 0) -1f else 1f
            val exponent = (half shr 10) and 0x1f
            val fraction = half and 0x3ff
            return sign * when (exponent) {
                0 -> fraction * Math.scalb(1f, -24)
                31 -> if (fraction == 0) Float.POSITIVE_INFINITY else Float.NaN
                else -> (1024 + fraction) * Math.scalb(1f, exponent - 25)
            }
        }
    }
}
