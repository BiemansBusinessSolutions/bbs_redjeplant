package nl.redjeplant.app.ui.draw

import android.content.Context
import android.graphics.Bitmap
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeUp
import androidx.compose.ui.unit.dp
import androidx.test.core.app.ApplicationProvider
import nl.redjeplant.app.ui.theme.RedJePlantTheme
import nl.redjeplant.core.draw.Act
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File

/** What a plant shows when it is looked after, with pictures of it in build/screenshots/done/. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], qualifiers = "w411dp-h891dp-420dpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class DoneTest {
    @get:Rule
    val compose = createComposeRule()

    private val context = ApplicationProvider.getApplicationContext<Context>()
    private val drawings = PlantDrawings { context.assets.open("drawings/recipes.json").use { it.readBytes().decodeToString() } }
    private var done by mutableStateOf<Done?>(null)
    private var droop by mutableFloatStateOf(0f)

    /** Lets [milliseconds] go by, with time for the drawings that are made in the background. */
    private fun pass(milliseconds: Long) {
        compose.mainClock.advanceTimeBy(milliseconds)
        repeat(4) {
            Thread.sleep(60)
            compose.waitForIdle()
            compose.mainClock.advanceTimeByFrame()
        }
    }

    private fun picture(name: String): Bitmap {
        val bitmap = compose.onNodeWithTag("stage").captureToImage().asAndroidBitmap()
        File("build/screenshots/done").mkdirs()
        File("build/screenshots/done/$name.png").outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 90, it) }
        return bitmap
    }

    private fun stage(content: @androidx.compose.runtime.Composable () -> Unit) {
        compose.mainClock.autoAdvance = false
        compose.setContent {
            RedJePlantTheme {
                CompositionLocalProvider(LocalPlantDrawings provides drawings) {
                    Box(Modifier.testTag("stage").background(Color(0xFFD8CCF5)).padding(60.dp)) { content() }
                }
            }
        }
        repeat(4) { pass(100) }
    }

    @Test
    fun `every kind of care is shown once`() {
        stage { Plant("Monstera deliciosa", Modifier.width(180.dp), droop = droop, done = done) }
        val rest = picture("rest")
        for (act in Act.entries) {
            if (act == Act.watered) {
                droop = 1f
                repeat(2) { pass(1000) }
            }
            done = Done(act)
            if (act == Act.watered) droop = 0f
            var before = picture("${act.name}-0")
            for (part in 1..5) {
                pass(act.milliseconds / 6L)
                val now = picture("${act.name}-$part")
                assertFalse("$act stands still at $part", now.sameAs(before))
                before = now
            }
            repeat(3) { pass(1500) }
            // After repotting it stays in its larger pot, until something else happens.
            assertTrue("$act ends at rest", picture("${act.name}-end").sameAs(rest) == (act != Act.repotted))
            done = null
            repeat(2) { pass(300) }
            assertTrue("$act leaves nothing behind", picture("${act.name}-after").sameAs(rest))
        }
    }

    @Test
    fun `undo stops it at once`() {
        stage { Plant("Monstera deliciosa", Modifier.width(180.dp), done = done) }
        val rest = picture("undo-rest")
        done = Done(Act.repotted)
        repeat(5) { pass(500) }
        assertFalse(picture("undo-busy").sameAs(rest))
        done = null
        pass(100)
        assertTrue(picture("undo-after").sameAs(rest))
    }

    @Test
    fun `a photo gets it in front`() {
        stage { PhotoDone(done, Modifier.width(180.dp).height(240.dp)) { Box(Modifier.fillMaxSize().background(Color(0xFF1F8451))) } }
        val rest = picture("photo-rest")
        for (act in Act.entries) {
            done = Done(act)
            repeat(4) { pass(act.milliseconds / 10L) }
            assertFalse("$act", picture("photo-${act.name}").sameAs(rest))
            repeat(3) { pass(2500) }
            assertTrue("$act ends", picture("photo-${act.name}-end").sameAs(rest))
        }
    }

    @Test
    fun `legs swing along with scrolling`() {
        stage {
            SwingingLegs {
                Column(Modifier.testTag("page").height(300.dp).verticalScroll(rememberScrollState())) {
                    repeat(5) { Plant("Monstera deliciosa", Modifier.width(180.dp).padding(bottom = 20.dp)) }
                }
            }
        }
        compose.onNodeWithTag("page").performTouchInput { swipeUp(startY = height * 0.9f, endY = height * 0.2f, durationMillis = 120) }
        pass(60)
        val flying = picture("scroll-1")
        pass(150)
        assertFalse(picture("scroll-2").sameAs(flying))
        repeat(6) { pass(1500) }
        val still = picture("scroll-3")
        pass(500)
        assertTrue(picture("scroll-4").sameAs(still))
    }
}
