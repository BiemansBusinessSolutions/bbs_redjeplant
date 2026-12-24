package nl.redjeplant.app

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color
import android.net.Uri
import androidx.lifecycle.viewModelScope
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import nl.redjeplant.app.data.LegalStore
import nl.redjeplant.app.ui.settings.BackupOutcome
import nl.redjeplant.app.ui.settings.SettingsState
import nl.redjeplant.app.ui.settings.SettingsViewModel
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

/** Saves a backup to a file and restores it, through the same code as the settings screen. */
@RunWith(AndroidJUnit4::class)
class BackupTest {
    private val app = InstrumentationRegistry.getInstrumentation().targetContext.applicationContext as RedJePlantApp
    private val file = File(app.cacheDir, "backup-test.json")
    private val model = SettingsViewModel(app.userDb, app.contentResolver, LegalStore(app, "https://example.invalid/"), app.plantDb, app.sync, onReminders = {})

    private fun waitFor(done: (SettingsState) -> Boolean): SettingsState = runBlocking {
        withTimeout(10_000) { model.state.first { !it.busy && done(it) } }
    }

    @After
    fun cleanUp() {
        model.viewModelScope.cancel()
        file.delete()
    }

    @Test
    fun savesAndRestoresAFile() {
        val plant = runBlocking { app.userDb.write { it.addPlant(null, "Back-upplant") } }
        val shot = File(app.cacheDir, "backup-photo.png")
        val large = Bitmap.createBitmap(1500, 2000, Bitmap.Config.ARGB_8888)
        shot.outputStream().use { large.compress(Bitmap.CompressFormat.PNG, 100, it) }
        try {
            // Made smaller, and on a white ground because a JPEG has no transparency.
            val picture = runBlocking {
                assertTrue(app.ownPhoto.copy(Uri.fromFile(shot)))
                app.ownPhoto.picture()
            }
            assertEquals(768 to 1024, picture.width to picture.height)
            val stored = BitmapFactory.decodeByteArray(picture.jpeg, 0, picture.jpeg.size)
            assertEquals(768 to 1024, stored.width to stored.height)
            assertEquals(Color.WHITE, stored.getPixel(300, 300))
            runBlocking { app.userDb.write { it.setPhoto(plant, picture) } }
            model.save(Uri.fromFile(file))
            assertEquals(BackupOutcome.Saved, waitFor { it.outcome != null }.outcome)
            assertTrue("Back-upplant" in file.readText())
            assertTrue("\"jpeg\":\"/9j/" in file.readText())

            // Picking changes nothing yet; the user has to say yes first.
            model.pick(Uri.fromFile(file))
            assertEquals("backup-test.json", waitFor { it.pending != null }.pending!!.name)
            model.restore()
            val restored = waitFor { it.outcome != null }.outcome as BackupOutcome.Restored
            assertEquals(0, restored.result.inserted + restored.result.updated)
            assertTrue(restored.result.skipped > 0)
        } finally {
            shot.delete()
            app.ownPhoto.delete()
            runBlocking { app.userDb.write { it.deletePlant(plant) } }
        }
    }

    @Test
    fun refusesAnotherFile() {
        file.writeText("{\"format\":\"something-else\"}")
        model.pick(Uri.fromFile(file))
        waitFor { it.pending != null }
        model.restore()
        assertEquals(BackupOutcome.NotABackup, waitFor { it.outcome != null }.outcome)
        assertFalse(model.state.value.busy)
    }
}
