package nl.redjeplant.app

import android.app.Application
import nl.redjeplant.app.data.CareRules
import nl.redjeplant.app.data.CheckTextStore
import nl.redjeplant.app.data.LegalStore
import nl.redjeplant.app.data.PlantDbStore
import nl.redjeplant.app.data.PlantIdentifier
import nl.redjeplant.app.data.PlantPhoto
import nl.redjeplant.app.data.UserDbStore
import nl.redjeplant.app.reminders.ReminderNotifications
import nl.redjeplant.app.ui.draw.PlantDrawings

class RedJePlantApp : Application() {
    /** Opened lazily on a background dispatcher by whoever needs them first. */
    val plantDb: PlantDbStore by lazy { PlantDbStore(this) }
    val userDb: UserDbStore by lazy { UserDbStore(this) }
    val drawings: PlantDrawings by lazy {
        PlantDrawings { assets.open("drawings/recipes.json").use { it.readBytes().decodeToString() } }
    }
    val legal: LegalStore by lazy { LegalStore(this) }
    val photo: PlantPhoto by lazy { PlantPhoto(this) }
    val identifier: PlantIdentifier by lazy { PlantIdentifier(this) }
    val careRules: CareRules by lazy { CareRules(this) }
    val checkTexts: CheckTextStore by lazy { CheckTextStore(this) }

    override fun onCreate() {
        super.onCreate()
        ReminderNotifications.createChannel(this)
    }
}
