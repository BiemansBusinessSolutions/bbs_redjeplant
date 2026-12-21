package nl.redjeplant.app

import android.app.Application
import nl.redjeplant.app.data.PlantDbStore
import nl.redjeplant.app.data.UserDbStore

class RedJePlantApp : Application() {
    /** Opened lazily on a background dispatcher by whoever needs them first. */
    val plantDb: PlantDbStore by lazy { PlantDbStore(this) }
    val userDb: UserDbStore by lazy { UserDbStore(this) }
}
