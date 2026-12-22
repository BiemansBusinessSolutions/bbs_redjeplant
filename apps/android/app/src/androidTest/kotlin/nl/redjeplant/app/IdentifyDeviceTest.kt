package nl.redjeplant.app

import android.content.pm.PackageManager
import android.net.Uri
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.boolean
import kotlinx.serialization.json.float
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import nl.redjeplant.app.data.PlantIdentifier
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

/** The app's own identification gives the same answers as the model in Python (shared/conformance/identification). */
@RunWith(AndroidJUnit4::class)
class IdentifyDeviceTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val app get() = instrumentation.targetContext.applicationContext as RedJePlantApp
    private val assets = instrumentation.context.assets

    @Test
    fun agreesWithTheReference() = runBlocking {
        val photos = Json.parseToJsonElement(assets.open("expected.json").use { it.readBytes().decodeToString() }).jsonObject.getValue("photos").jsonObject
        assertTrue(photos.isNotEmpty())
        for ((name, value) in photos) {
            val expected = value.jsonObject
            val file = File(app.cacheDir, name)
            assets.open(name).use { input -> file.outputStream().use { input.copyTo(it) } }
            assertTrue(app.photo.copy(Uri.fromFile(file)))
            val matches = app.identifier.identify(app.photo.read(PlantIdentifier.PHOTO_SIDE))
            assertEquals(name, expected.getValue("sure").jsonPrimitive.boolean, matches.sure)
            val candidates = expected.getValue("candidates").jsonArray.map { it.jsonObject }
            assertEquals(name, candidates.first().getValue("species").jsonPrimitive.content, matches.best.first().scientificName)
            val found = matches.best.associate { it.scientificName to it.similarity }
            for (candidate in candidates.take(3)) {
                val species = candidate.getValue("species").jsonPrimitive.content
                assertEquals("$name: $species", candidate.getValue("similarity").jsonPrimitive.float, found[species] ?: 0f, 0.02f)
            }
            file.delete()
        }
        app.photo.delete()
    }

    /** Newer versions of ONNX Runtime report usage to Microsoft through a content provider of their own (ADR 0018). */
    @Test
    fun onnxRuntimeDoesNotReportUsage() {
        val providers = app.packageManager.getPackageInfo(app.packageName, PackageManager.GET_PROVIDERS).providers.orEmpty()
        assertTrue(providers.isNotEmpty())
        assertEquals(emptyList<String>(), providers.map { it.name }.filter { it.startsWith("ai.onnxruntime") })
    }
}
