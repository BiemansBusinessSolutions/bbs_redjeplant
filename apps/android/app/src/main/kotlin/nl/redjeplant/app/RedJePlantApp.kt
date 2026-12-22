package nl.redjeplant.app

import android.app.Application
import nl.redjeplant.app.data.CareRules
import nl.redjeplant.app.data.PlantDbStore
import nl.redjeplant.app.data.UserDbStore
import nl.redjeplant.app.reminders.ReminderNotifications

class RedJePlantApp : Application() {
    /** Opened lazily on a background dispatcher by whoever needs them first. */
    val plantDb: PlantDbStore by lazy { PlantDbStore(this) }
    val userDb: UserDbStore by lazy { UserDbStore(this) }
    val careRules: CareRules by lazy { CareRules(this) }

    override fun onCreate() {
        super.onCreate()
        ReminderNotifications.createChannel(this)
    }
}
