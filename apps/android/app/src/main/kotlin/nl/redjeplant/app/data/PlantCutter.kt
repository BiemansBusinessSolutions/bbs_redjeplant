package nl.redjeplant.app.data

import ai.onnxruntime.OnnxTensor
import ai.onnxruntime.OrtEnvironment
import ai.onnxruntime.OrtSession
import android.content.Context
import android.graphics.Bitmap
import android.graphics.ColorSpace
import android.graphics.ImageDecoder
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.double
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import nl.redjeplant.core.cutout.Cutout
import nl.redjeplant.core.cutout.Mask
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.FloatBuffer
import kotlin.math.roundToInt

/** Finds the plant in a photo, on the phone itself (shared/cutout/README.md). The models are only in memory while they work. */
class PlantCutter(private val context: Context) {
    /** What the model remembers of a photo, so that every tap on it is quick. */
    class Seen internal constructor(internal val embedding: FloatArray, internal val shape: LongArray, internal val width: Int, internal val height: Int)

    private class Point(val x: Double, val y: Double, val label: Int)

    private fun bytes(name: String) = context.assets.open("cutout/$name").use { it.readBytes() }
    private val config by lazy { Json.parseToJsonElement(bytes("model.json").decodeToString()).jsonObject }
    private val side by lazy { config.getValue("side").jsonPrimitive.int }
    private val prompts by lazy {
        config.getValue("prompts").jsonArray.map { prompt ->
            prompt.jsonArray.map { point -> point.jsonArray.let { (x, y, label) -> Point(x.jsonPrimitive.double, y.jsonPrimitive.double, label.jsonPrimitive.int) } }
        }
    }

    suspend fun look(jpeg: ByteArray): Seen = withContext(Dispatchers.Default) {
        val photo = ImageDecoder.decodeBitmap(ImageDecoder.createSource(ByteBuffer.wrap(jpeg))) { decoder, info, _ ->
            decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
            decoder.setTargetColorSpace(ColorSpace.get(ColorSpace.Named.SRGB))
            val scale = side.toDouble() / maxOf(info.size.width, info.size.height)
            decoder.setTargetSize((info.size.width * scale).roundToInt().coerceAtLeast(1), (info.size.height * scale).roundToInt().coerceAtLeast(1))
        }
        val (width, height) = photo.width to photo.height
        val input = pixels(photo)
        run("encoder.onnx") { session, environment ->
            OnnxTensor.createTensor(environment, input, longArrayOf(height.toLong(), width.toLong(), 3)).use { tensor ->
                session.run(mapOf("input_image" to tensor)).use { result ->
                    val out = result[0] as OnnxTensor
                    Seen(out.floats(), out.info.shape, width, height)
                }
            }
        }
    }

    /** Red, green and blue of every pixel, from 0 to 255. */
    private fun pixels(photo: Bitmap): FloatBuffer {
        val row = IntArray(photo.width)
        val out = ByteBuffer.allocateDirect(photo.width * photo.height * 3 * Float.SIZE_BYTES).order(ByteOrder.nativeOrder()).asFloatBuffer()
        for (y in 0 until photo.height) {
            photo.getPixels(row, 0, photo.width, 0, y, photo.width, 1)
            for (pixel in row) for (shift in intArrayOf(16, 8, 0)) out.put((pixel shr shift and 0xff).toFloat())
        }
        out.rewind()
        return out
    }

    /** The plant, or null when the model does not find one. */
    suspend fun cut(seen: Seen): ByteArray? = withContext(Dispatchers.Default) { Cutout.best(masks(seen, prompts)) }

    /** The cut-out after a tap on the photo, at fractions of its width and height; null when there is nothing to add or take away. */
    suspend fun tap(seen: Seen, cutout: ByteArray, x: Double, y: Double): ByteArray? = withContext(Dispatchers.Default) {
        Cutout.part(masks(seen, listOf(listOf(Point(x, y, 1)))), x, y)?.let { Cutout.tapped(cutout, it, x, y) }
    }

    private fun masks(seen: Seen, prompts: List<List<Point>>): List<Mask> = run("decoder.onnx") { session, environment ->
        fun tensor(values: FloatArray, vararg shape: Long) = OnnxTensor.createTensor(environment, FloatBuffer.wrap(values), shape)
        val width = (seen.width * 256.0 / side).roundToInt().coerceAtLeast(1)
        val height = (seen.height * 256.0 / side).roundToInt().coerceAtLeast(1)
        prompts.flatMap { prompt ->
            // The model wants an empty point when there is no box.
            val points = if (prompt.any { it.label == 2 }) prompt else prompt + Point(0.0, 0.0, -1)
            val inputs = mapOf(
                "image_embeddings" to tensor(seen.embedding, *seen.shape),
                "point_coords" to tensor(points.flatMap { listOf((it.x * seen.width).toFloat(), (it.y * seen.height).toFloat()) }.toFloatArray(), 1, points.size.toLong(), 2),
                "point_labels" to tensor(FloatArray(points.size) { points[it].label.toFloat() }, 1, points.size.toLong()),
                "mask_input" to tensor(FloatArray(256 * 256), 1, 1, 256, 256),
                "has_mask_input" to tensor(FloatArray(1), 1),
            )
            try {
                session.run(inputs).use { result ->
                    val iou = (result["iou_predictions"].get() as OnnxTensor).floats()
                    val all = (result["low_res_masks"].get() as OnnxTensor).floats()
                    iou.indices.map { i -> Mask(width, height, FloatArray(width * height) { all[(i * 256 + it / width) * 256 + it % width] }, iou[i]) }
                }
            } finally {
                inputs.values.forEach { it.close() }
            }
        }
    }

    private fun OnnxTensor.floats(): FloatArray = floatBuffer.let { buffer -> FloatArray(buffer.remaining()).also { buffer.get(it) } }

    private fun <T> run(model: String, block: (OrtSession, OrtEnvironment) -> T): T {
        val environment = OrtEnvironment.getEnvironment()
        return OrtSession.SessionOptions().use { options -> environment.createSession(bytes(model), options).use { block(it, environment) } }
    }
}
