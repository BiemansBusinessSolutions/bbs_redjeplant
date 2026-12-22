package nl.redjeplant.app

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
    private val model = SettingsViewModel(app.userDb, app.contentResolver, LegalStore(app, "https://example.invalid/"), onReminders = {})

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
        try {
            model.save(Uri.fromFile(file))
            assertEquals(BackupOutcome.Saved, waitFor { it.outcome != null }.outcome)
            assertTrue("Back-upplant" in file.readText())

            // Picking changes nothing yet; the user has to say yes first.
            model.pick(Uri.fromFile(file))
            assertEquals("backup-test.json", waitFor { it.pending != null }.pending!!.name)
            model.restore()
            val restored = waitFor { it.outcome != null }.outcome as BackupOutcome.Restored
            assertEquals(0, restored.result.inserted + restored.result.updated)
            assertTrue(restored.result.skipped > 0)
        } finally {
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
