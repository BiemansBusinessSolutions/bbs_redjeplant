package nl.redjeplant.app.data

import ai.onnxruntime.OnnxTensor
import ai.onnxruntime.OrtEnvironment
import ai.onnxruntime.OrtSession
import android.content.Context
import android.graphics.Bitmap
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import nl.redjeplant.core.identify.Matches
import nl.redjeplant.core.identify.PhotoInput
import nl.redjeplant.core.identify.PlantMatcher
import java.nio.FloatBuffer

/**
 * Finds the plants that look most like a photo, on the phone itself (ADR 0017). The model and the plants' vectors come with
 * the app (assets/identify/, from scripts/fetch-id-model.sh). The model is only in memory while it works.
 */
class PlantIdentifier(private val context: Context) {
    private fun bytes(name: String) = context.assets.open("$ASSETS/$name").use { it.readBytes() }
    private fun text(name: String) = bytes(name).decodeToString()

    private val config by lazy { text("model.json") }
    private val input by lazy { PhotoInput.parse(text("preprocess.json")) }

    /** The scientific names of the plants that the model knows. */
    val species: List<String> by lazy { Json.parseToJsonElement(text("species.json")).jsonArray.map { it.jsonPrimitive.content } }
    private val matcher by lazy { PlantMatcher.parse(config, text("species.json"), bytes("text_vectors.npy"), input.logitScale) }

    suspend fun identify(photo: Bitmap): Matches = withContext(Dispatchers.Default) {
        val pixels = IntArray(photo.width * photo.height)
        photo.getPixels(pixels, 0, photo.width, 0, 0, photo.width, photo.height)
        matcher.match(embedding(input.tensor(pixels, photo.width, photo.height)))
    }

    private fun embedding(tensor: FloatArray): FloatArray {
        val model = Json.parseToJsonElement(config).jsonObject.getValue("model").jsonPrimitive.content
        val environment = OrtEnvironment.getEnvironment()
        val size = input.size.toLong()
        return OrtSession.SessionOptions().use { options ->
            environment.createSession(bytes(model), options).use { session ->
                OnnxTensor.createTensor(environment, FloatBuffer.wrap(tensor), longArrayOf(1, 3, size, size)).use { pixels ->
                    session.run(mapOf(input.name to pixels)).use { result ->
                        val out = (result[0] as OnnxTensor).floatBuffer
                        FloatArray(out.remaining()).also { out.get(it) }
                    }
                }
            }
        }
    }

    companion object {
        private const val ASSETS = "identify"

        /** Large enough to resize well to what the model sees, and to show on the screen. */
        const val PHOTO_SIDE = 640
    }
}
