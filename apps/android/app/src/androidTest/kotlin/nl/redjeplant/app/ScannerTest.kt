package nl.redjeplant.app

import android.Manifest
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import nl.redjeplant.app.ui.sync.ScanCode
import nl.redjeplant.app.ui.theme.RedJePlantTheme
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** The scanner shows what the camera sees. The emulator draws a picture that moves. Reading a code from such a picture is in SyncTest. */
@RunWith(AndroidJUnit4::class)
class ScannerTest {
    @get:Rule
    val compose = createComposeRule()
    private val instrumentation = InstrumentationRegistry.getInstrumentation()

    @Test
    fun showsTheCamera() {
        val app = instrumentation.targetContext
        instrumentation.uiAutomation.grantRuntimePermission(app.packageName, Manifest.permission.CAMERA)
        compose.setContent { RedJePlantTheme { ScanCode { false } } }
        compose.onNodeWithText(app.getString(R.string.sync_scan)).performClick()
        // The box is black until there is a picture.
        compose.waitUntil(30_000) {
            val pixels = compose.onNodeWithTag("camera").captureToImage().toPixelMap()
            (1..9).flatMap { x -> (1..9).map { y -> pixels[pixels.width * x / 10, pixels.height * y / 10] } }.any { it.red + it.green + it.blue > 0.3f }
        }
        compose.onAllNodesWithText(app.getString(R.string.sync_scan_failed)).assertCountEquals(0)
    }
}
