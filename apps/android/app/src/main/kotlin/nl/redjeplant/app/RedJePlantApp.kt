package nl.redjeplant.app

import android.app.Application
import android.os.Build
import android.provider.Settings
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import nl.redjeplant.app.billing.PurchaseClaims
import nl.redjeplant.app.data.CareRules
import nl.redjeplant.app.data.CheckTextStore
import nl.redjeplant.app.data.GalleryPhotos
import nl.redjeplant.app.data.LegalStore
import nl.redjeplant.app.data.PhotoVotes
import nl.redjeplant.app.data.PlantCutter
import nl.redjeplant.app.data.PlantDbStore
import nl.redjeplant.app.data.PlantDbUpdater
import nl.redjeplant.app.data.PlantIdentifier
import nl.redjeplant.app.data.PlantPhoto
import nl.redjeplant.app.data.Site
import nl.redjeplant.app.data.UserDbStore
import nl.redjeplant.app.reminders.ReminderNotifications
import nl.redjeplant.app.reminders.ReminderWorker
import nl.redjeplant.app.sync.KeystoreSecrets
import nl.redjeplant.app.sync.SyncManager
import nl.redjeplant.app.sync.SyncStatus
import nl.redjeplant.app.sync.SyncWorker
import nl.redjeplant.app.ui.draw.OwnPhotos
import nl.redjeplant.app.ui.draw.PlantDrawings
import nl.redjeplant.core.sync.PlantCode

class RedJePlantApp : Application() {
    private val scope = MainScope()

    /** Opened lazily on a background dispatcher by whoever needs them first. */
    val plantDb: PlantDbStore by lazy { PlantDbStore(this) }
    val userDb: UserDbStore by lazy { UserDbStore(this) }
    val drawings: PlantDrawings by lazy {
        PlantDrawings { assets.open("drawings/recipes.json").use { it.readBytes().decodeToString() } }
    }
    val legal: LegalStore by lazy { LegalStore(this) }
    /** The photo to identify, and the one that becomes the photo of a plant in My plants. */
    val photo: PlantPhoto by lazy { PlantPhoto(this, "photo") }
    val ownPhoto: PlantPhoto by lazy { PlantPhoto(this, "photo/own") }
    /** A QR code of a device that wants to sync. */
    val codePhoto: PlantPhoto by lazy { PlantPhoto(this, "photo/code") }
    val ownPhotos: OwnPhotos by lazy { OwnPhotos(userDb) }
    val galleryPhotos: GalleryPhotos by lazy { GalleryPhotos(this) }
    val photoVotes: PhotoVotes by lazy { PhotoVotes(getSharedPreferences("photo_votes", MODE_PRIVATE), Site::send) }
    val identifier: PlantIdentifier by lazy { PlantIdentifier(this) }
    val cutter: PlantCutter by lazy { PlantCutter(this) }
    val plantDbUpdater: PlantDbUpdater by lazy { PlantDbUpdater(this, plantDb, identifier) }
    val careRules: CareRules by lazy { CareRules(this) }
    val checkTexts: CheckTextStore by lazy { CheckTextStore(this, plantDb) }

    val plantCode: PlantCode by lazy { PlantCode(assets.open("sync/plants.txt").use { it.readBytes().decodeToString() }) }
    val sync: SyncManager by lazy {
        // The name that the user gave the phone, or the maker did.
        val name = Settings.Global.getString(contentResolver, Settings.Global.DEVICE_NAME)?.takeIf { it.isNotBlank() } ?: Build.MODEL
        SyncManager(userDb, Site::send, KeystoreSecrets, onReminders = { ReminderWorker.start(this) }, name)
    }
    val purchases: PurchaseClaims by lazy { PurchaseClaims(sync, getSharedPreferences("purchases", MODE_PRIVATE)) }

    /** The app comes to the front: get what other devices did. */
    fun opened() {
        scope.launch {
            if (sync.state.first { it.status != SyncStatus.LOADING }.status != SyncStatus.ON) return@launch
            purchases.retry()
            sync.refresh()
        }
    }

    /** The app goes to the back, where a round may be cut off. */
    fun left() {
        if (sync.hasNews) SyncWorker.start(this)
    }

    override fun onCreate() {
        super.onCreate()
        ReminderNotifications.createChannel(this)
    }
}
