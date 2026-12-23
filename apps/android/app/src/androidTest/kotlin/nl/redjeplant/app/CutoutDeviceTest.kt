package nl.redjeplant.app

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import nl.redjeplant.core.cutout.Cutout
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.util.Base64

/** The app cuts a plant out of its photo like the reference in Python (shared/conformance/cutout). */
@RunWith(AndroidJUnit4::class)
class CutoutDeviceTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val app get() = instrumentation.targetContext.applicationContext as RedJePlantApp
    private val assets = instrumentation.context.assets

    @Test
    fun agreesWithTheReference() = runBlocking {
        val photos = Json.parseToJsonElement(assets.open("cutout.json").use { it.readBytes().decodeToString() }).jsonObject.getValue("photos").jsonObject
        assertTrue(photos.isNotEmpty())
        for ((name, value) in photos) {
            val expected = Base64.getDecoder().decode(value.jsonPrimitive.content)
            val seen = app.cutter.look(assets.open(name).use { it.readBytes() })
            val found = app.cutter.cut(seen)!!
            // Reading a JPEG differs a little between systems, so a few pixels along the edge may too.
            assertTrue("$name: ${overlap(expected, found)}", overlap(expected, found) > 0.95)
            // The middle of these photos is in the plant, so a tap there takes something away.
            assertTrue(name, pixels(app.cutter.tap(seen, found, 0.5, 0.5)!!) < pixels(found))
        }
    }

    private fun pixels(cutout: ByteArray) = cutout.sumOf { (it.toInt() and 0xff).countOneBits() }

    private fun overlap(a: ByteArray, b: ByteArray): Double {
        val both = ByteArray(Cutout.BYTES) { (a[it].toInt() and b[it].toInt()).toByte() }
        val either = ByteArray(Cutout.BYTES) { (a[it].toInt() or b[it].toInt()).toByte() }
        return pixels(both).toDouble() / pixels(either)
    }
}
