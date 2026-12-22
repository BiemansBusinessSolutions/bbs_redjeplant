package nl.redjeplant.core

import androidx.sqlite.driver.bundled.BundledSQLiteDriver
import androidx.sqlite.driver.bundled.SQLITE_OPEN_READONLY
import nl.redjeplant.core.identify.PhotoInput
import nl.redjeplant.core.identify.PlantMatcher
import nl.redjeplant.core.plantdb.Lang
import nl.redjeplant.core.plantdb.PlantDb
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import java.io.File
import kotlin.math.sqrt

class IdentifyTest {
    /** The pattern that Pillow 12 resized for the expected values below. */
    private fun pattern(width: Int, height: Int) = IntArray(width * height) { i ->
        val (y, x) = i / width to i % width
        val r = (x * 53 + y * 17) % 256
        val g = (x * x * 7 + y * 31) % 256
        val b = ((x / 4 + y / 4) % 2) * 255
        (0xff shl 24) or (r shl 16) or (g shl 8) or b
    }

    @Test
    fun resizesTheCentreSquareLikePillow() {
        val spots = listOf(Triple(0, 0, 0), Triple(0, 0, 1), Triple(3, 5, 0), Triple(3, 5, 1), Triple(3, 5, 2), Triple(7, 7, 0), Triple(7, 7, 2), Triple(4, 2, 1))
        val expected = mapOf(8 to listOf(110, 143, 133, 135, 126, 107, 180, 126), 40 to listOf(222, 106, 176, 212, 131, 55, 255, 48))
        for ((size, values) in expected) {
            // Without a mean and with 1/255 as deviation, the model's input is the colour value itself.
            val input = PhotoInput("pixels", size, FloatArray(3), FloatArray(3) { 1 / 255f }, 100f)
            val tensor = input.tensor(pattern(37, 29), 37, 29)
            assertEquals(3 * size * size, tensor.size)
            for ((spot, value) in spots.zip(values)) {
                val (y, x, channel) = spot
                assertEquals("$size: $spot", value.toFloat(), tensor[(channel * size + y) * size + x], 1.01f)
            }
        }
    }

    @Test
    fun isOnlySureOfAClearAndCloseMatch() {
        val matcher = PlantMatcher(listOf("a", "b", "c"), floatArrayOf(1f, 0f, 0f, 1f, -1f, 0f), 100f, 0.9f, 0.76f)
        val clear = matcher.match(floatArrayOf(0.8f, 0.6f), 2)
        assertEquals(listOf("a", "b"), clear.best.map { it.scientificName })
        assertTrue(clear.sure)
        assertFalse("too close together", matcher.match(floatArrayOf(sqrt(0.501f), sqrt(0.499f))).sure)
        assertFalse("clear, but not similar", matcher.match(floatArrayOf(0.7f, 0.1f)).sure)
        assertThrows(IllegalStateException::class.java) { matcher.match(floatArrayOf(Float.NaN, 0f)) }
        assertThrows(IllegalArgumentException::class.java) { matcher.match(floatArrayOf(1f)) }
    }

    @Test
    fun readsTheShippedModelsPlants() {
        val dir = File(System.getProperty("rjp.idModel"))
        if (Shared.requirePlantDb) check(dir.isDirectory) { "the identification model is missing; run scripts/fetch-id-model.sh" }
        assumeTrue(dir.isDirectory && Shared.plantDbDir != null)
        val input = PhotoInput.parse(dir.resolve("preprocess.json").readText())
        val vectors = dir.resolve("text_vectors.npy").readBytes()
        val matcher = PlantMatcher.parse(Shared.file("identification/model.json").readText(), dir.resolve("species.json").readText(), vectors, input.logitScale)
        // Every plant's vector has length 1, so it is most similar to itself.
        val numbers = PlantMatcher.halfFloats(vectors)
        val dim = numbers.size / matcher.species.size
        for (row in listOf(0, 100, matcher.species.lastIndex)) {
            val best = matcher.match(numbers.copyOfRange(row * dim, (row + 1) * dim)).best.first()
            assertEquals(matcher.species[row], best.scientificName)
            assertEquals(1f, best.similarity, 0.002f)
        }
        // A plant that the model names must have a page in the app.
        BundledSQLiteDriver().open(Shared.plantDbDir!!.resolve("plant.db").path, SQLITE_OPEN_READONLY).use { connection ->
            val found = PlantDb(connection).named(matcher.species, Lang.nl)
            assertEquals(matcher.species, found.map { it.first.scientificName })
        }
    }
}
