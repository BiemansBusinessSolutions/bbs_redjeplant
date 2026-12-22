package nl.redjeplant.app

import android.app.Notification
import android.app.NotificationManager
import android.os.Build
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.work.ListenableWorker
import androidx.work.testing.TestListenableWorkerBuilder
import kotlinx.coroutines.runBlocking
import nl.redjeplant.app.reminders.ReminderNotifications
import nl.redjeplant.app.reminders.ReminderWorker
import nl.redjeplant.core.userdb.LocalTime
import nl.redjeplant.core.userdb.ReminderKind
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import java.time.Instant
import java.time.ZoneId

/** The daily check: one notification with what is due, and none when nothing is. Removes its own plants. */
@RunWith(AndroidJUnit4::class)
class ReminderNotificationTest {
    private val app = InstrumentationRegistry.getInstrumentation().targetContext.applicationContext as RedJePlantApp
    private val manager = app.getSystemService(NotificationManager::class.java)
    private val plants = mutableListOf<String>()

    @Before
    fun setUp() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            InstrumentationRegistry.getInstrumentation().uiAutomation
                .grantRuntimePermission(app.packageName, android.Manifest.permission.POST_NOTIFICATIONS)
        }
        manager.cancelAll()
    }

    @After
    fun tearDown() = runBlocking {
        for (id in plants) app.userDb.write { it.deletePlant(id) }
        manager.cancelAll()
    }

    /** A plant whose reminder is due today, because nothing was logged yet; or in a week, when [watered]. */
    private fun plant(name: String, watered: Boolean = false) = runBlocking {
        val id = app.userDb.write { it.addPlant(null, name) }
        plants += id
        if (watered) app.userDb.write { it.logCare(id, "watered", LocalTime.local(Instant.now(), ZoneId.systemDefault())) }
        app.userDb.write { it.setReminder(id, ReminderKind.water, 7) }
    }

    private fun check() = runBlocking {
        assertEquals(ListenableWorker.Result.success(), TestListenableWorkerBuilder<ReminderWorker>(app).build().doWork())
    }

    private fun shown(): Notification? {
        // Posting is asynchronous.
        repeat(20) {
            manager.activeNotifications.firstOrNull { it.id == ReminderNotifications.ID }?.let { return it.notification }
            Thread.sleep(100)
        }
        return null
    }

    @Test
    fun namesThePlantThatIsDue() {
        plant("Varen")
        check()
        val extras = shown()!!.extras
        assertEquals("Varen", extras.getString(Notification.EXTRA_TITLE))
        assertEquals(app.getString(R.string.reminders_task_water), extras.getString(Notification.EXTRA_TEXT))
    }

    @Test
    fun putsSeveralInOneNotification() {
        plant("Varen")
        plant("Klimop")
        check()
        assertEquals(app.getString(R.string.notify_body, "2"), shown()!!.extras.getString(Notification.EXTRA_TITLE))
    }

    @Test
    fun staysQuietWhenNothingIsDue() {
        plant("Varen", watered = true)
        check()
        assertNull(shown())
    }
}
