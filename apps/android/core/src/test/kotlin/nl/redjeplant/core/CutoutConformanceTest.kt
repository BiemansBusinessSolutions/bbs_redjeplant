package nl.redjeplant.core

import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.double
import kotlinx.serialization.json.float
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import nl.redjeplant.core.cutout.Box
import nl.redjeplant.core.cutout.Cutout
import nl.redjeplant.core.cutout.Mask
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.util.Base64

/** shared/conformance/cutout: the site must cut out exactly the same. */
class CutoutConformanceTest {
    private val vectors = Shared.json("conformance/cutout/cutout.json").jsonObject
    private val width = vectors.getValue("width").jsonPrimitive.int
    private val height = vectors.getValue("height").jsonPrimitive.int
    private val masks = vectors.getValue("masks").jsonArray.map(JsonElement::jsonObject).map { mask ->
        val tenths = mask.getValue("tenths").jsonArray
        Mask(width, height, FloatArray(tenths.size) { tenths[it].jsonPrimitive.int / 10f }, mask.getValue("iou").jsonPrimitive.float)
    }

    private fun JsonObject.bits(name: String) = Base64.getDecoder().decode(getValue(name).jsonPrimitive.content)

    @Test
    fun choosesAndCleansTheSameArea() = assertArrayEquals(vectors.bits("cutout"), Cutout.best(masks))

    @Test
    fun aTapAddsOrTakesAwayThePartAtThatPoint() {
        for (tap in vectors.getValue("taps").jsonArray.map(JsonElement::jsonObject)) {
            val (x, y) = listOf("x", "y").map { tap.getValue(it).jsonPrimitive.double }
            val part = Cutout.part(masks, x, y) ?: ByteArray(Cutout.BYTES)
            assertArrayEquals("part at $x, $y", tap.bits("part"), part)
            assertArrayEquals("after $x, $y", tap.bits("cutout"), Cutout.tapped(vectors.bits("cutout"), part, x, y))
        }
    }

    @Test
    fun findsNothingInAMaskWithoutAPlant() {
        val none = listOf(Mask(width, height, FloatArray(width * height) { -5f }, 0.9f))
        assertNull(Cutout.best(none))
        assertNull(Cutout.part(none, 0.5, 0.5))
    }

    @Test
    fun showsWhatIsInTheCutoutAndWhereThatIs() {
        val half = ByteArray(Cutout.BYTES) { if (it < Cutout.BYTES / 2) 0 else -1 }
        assertEquals(Box(0f, 0.5f, 1f, 1f), Cutout.box(half))
        val alpha = Cutout.alpha(half)
        assertEquals(0 to 255, alpha.first() to alpha.last())
    }
}
