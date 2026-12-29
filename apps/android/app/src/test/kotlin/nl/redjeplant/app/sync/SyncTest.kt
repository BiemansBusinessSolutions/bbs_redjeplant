package nl.redjeplant.app.sync

import android.Manifest
import android.app.Application
import android.content.Context
import android.content.ContextWrapper
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.RectF
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onLast
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performImeAction
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import androidx.test.core.app.ApplicationProvider
import com.github.takahirom.roborazzi.captureRoboImage
import java.io.File
import java.nio.ByteBuffer
import java.nio.file.Files
import java.util.Base64
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.runBlocking
import nl.redjeplant.app.R
import nl.redjeplant.app.billing.SubscribeContent
import nl.redjeplant.app.billing.SubscribeState
import nl.redjeplant.app.billing.SubscribeStep
import nl.redjeplant.app.data.UserDbStore
import nl.redjeplant.app.ui.draw.LocalPlantDrawings
import nl.redjeplant.app.ui.draw.PlantDrawings
import nl.redjeplant.app.ui.sync.SyncScreen
import nl.redjeplant.app.ui.sync.SyncViewModel
import nl.redjeplant.app.ui.sync.qrBitmap
import nl.redjeplant.app.ui.sync.readQr
import nl.redjeplant.app.ui.theme.RedJePlantTheme
import nl.redjeplant.core.FakeSyncServer
import nl.redjeplant.core.sync.Pairing
import nl.redjeplant.core.sync.PlantCode
import nl.redjeplant.core.sync.SyncException
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.shadows.ShadowLooper

/** Sync on two phones, with a played server. The rounds themselves are tested in core. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], application = android.app.Application::class, qualifiers = "nl-w411dp-h2200dp-notnight-280dpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class SyncTest {
    @get:Rule
    val compose = createComposeRule()

    private companion object {
        /** A build machine can be slow, above all with the first screen. */
        const val PATIENCE = 60_000L
        const val STRIDE = 1344
    }

    private val context = ApplicationProvider.getApplicationContext<Context>()
    private val server = FakeSyncServer()
    private val code = PlantCode(context.assets.open("sync/plants.txt").use { it.readBytes().decodeToString() })

    /** Stands in for the Android Keystore, which does not exist here. */
    private class PlayedSecrets : Secrets {
        var lost = false
        override fun lock(secret: ByteArray): String = Base64.getEncoder().encodeToString(secret.reversedArray())
        override fun unlock(locked: String) = if (lost) null else Base64.getDecoder().decode(locked).reversedArray()
    }

    private inner class Phone(val folder: File = Files.createTempDirectory("phone").toFile()) {
        val secrets = PlayedSecrets()
        val userDb = UserDbStore(object : ContextWrapper(context) {
            override fun getNoBackupFilesDir() = folder
        })
        var reminders = 0
        val sync by lazy { SyncManager(userDb, server, secrets, onReminders = { reminders++ }, name = "Phone") }
        val state get() = sync.state.value
        fun add(name: String) = runBlocking { userDb.write { it.addPlant(null, name) } }
        fun plants() = runBlocking { userDb.read { repo -> repo.listPlants().map { it.nickname }.toSet() } }
        fun loaded() = apply { waitFor { state.status != SyncStatus.LOADING } }
        fun round() = runBlocking { sync.sync() }
    }

    private fun waitFor(what: () -> Boolean) = compose.waitUntil(PATIENCE, what)
    private fun pay(phone: Phone) = server.gardens.values.last().let {
        it.state = "active"; it.renews = true; it.provider = "google"; it.until = "2027-01-24T10:00:00Z"
        phone.round()
    }

    private fun paidPhone() = Phone().loaded().also {
        runBlocking { it.sync.start(); it.sync.keep() }
        pay(it)
    }

    @Test
    fun `the plants of two phones come together, and go on doing so`() {
        val one = Phone().loaded()
        one.add("Piet")
        assertEquals(SyncStatus.OFF, one.state.status)
        assertTrue(server.log.isEmpty())
        runBlocking { one.sync.start(); one.sync.keep() }
        one.round()
        assertTrue(server.gardens.values.single().records.isEmpty())
        pay(one)
        assertFalse(one.sync.hasNews)

        val two = Phone().loaded()
        two.add("Truus")
        runBlocking { two.sync.join(one.state.entropy!!) }
        one.round()
        assertEquals(setOf("Piet", "Truus"), one.plants())
        assertEquals(setOf("Piet", "Truus"), two.plants())

        // By itself, a few seconds after a change.
        one.add("Kees")
        assertTrue(one.sync.hasNews)
        waitFor { !one.sync.hasNews }
        two.round()
        assertEquals(setOf("Piet", "Truus", "Kees"), two.plants())
        assertEquals(0, two.reminders)
    }

    @Test
    fun `the code is there after a restart, and asked for again when the phone lost its key`() {
        val phone = paidPhone()
        val entropy = phone.state.entropy!!
        val stored = runBlocking { phone.userDb.read { it.sync.settings().values.toList() } }
        assertFalse(stored.contains(Base64.getEncoder().encodeToString(entropy)))
        val again = Phone(phone.folder).loaded()
        assertArrayEquals(entropy, again.state.entropy)
        assertTrue(again.state.kept)
        val lost = Phone(phone.folder).apply { secrets.lost = true }.loaded()
        assertEquals(SyncStatus.OFF, lost.state.status)
    }

    @Test
    fun `a new code takes the plants and the subscription along, and the old one stops`() {
        val phone = paidPhone()
        phone.add("Piet")
        val before = phone.state.entropy!!
        val ref = phone.state.garden!!.billingRef
        runBlocking { phone.sync.replace() }
        assertFalse(phone.state.kept)
        assertEquals(ref, phone.state.garden!!.billingRef)
        assertEquals(1, server.gardens.size)
        val gone = assertThrows(SyncException::class.java) { runBlocking { phone.sync.find(before) } }
        assertEquals(SyncException.UNKNOWN_GARDEN, gone.code)
        val two = Phone().loaded()
        runBlocking { two.sync.join(phone.state.entropy!!) }
        assertEquals(setOf("Piet"), two.plants())
    }

    @Test
    fun `stopping and deleting leave the plants on the phone`() {
        val one = paidPhone()
        one.add("Piet")
        val two = Phone().loaded()
        runBlocking { two.sync.join(one.state.entropy!!); one.sync.sync(); two.sync.sync(); two.sync.stop() }
        assertEquals(SyncStatus.OFF, two.state.status)
        assertEquals(setOf("Piet"), two.plants())
        val renews = assertThrows(SyncException::class.java) { runBlocking { one.sync.delete() } }
        assertEquals(SyncException.SUBSCRIPTION_RENEWS, renews.code)
        assertEquals(SyncStatus.ON, one.state.status)
        server.gardens.values.single().renews = false
        runBlocking { one.sync.delete() }
        assertEquals(SyncStatus.OFF, one.state.status)
        assertTrue(server.gardens.isEmpty())
        assertEquals(setOf("Piet"), one.plants())
    }

    @Test
    fun `a device that another one removes forgets the code, and the rest goes on`() {
        val one = paidPhone()
        one.add("Piet")
        one.round()
        val two = Phone().loaded()
        val three = Phone().loaded()
        runBlocking { two.sync.join(one.state.entropy!!); three.sync.join(one.state.entropy!!) }
        one.round()
        assertEquals(listOf("Phone", "Phone", "Phone"), one.state.devices.map { it.name })
        val id = two.state.devices[0].id
        assertTrue(one.state.devices.drop(1).any { it.id == id })
        assertThrows(java.io.IOException::class.java) { runBlocking { Phone().loaded().sync.remove(id) } }

        runBlocking { one.sync.remove(id) }
        assertFalse(one.state.devices.any { it.id == id })
        two.round()
        assertEquals(SyncStatus.OFF, two.state.status)
        assertEquals(SyncAttention.REMOVED, two.state.attention)
        assertEquals(setOf("Piet"), two.plants())
        val stored = runBlocking { two.userDb.read { it.sync.settings() } }
        assertEquals(setOf("sync_removed"), stored.keys.filter { it.startsWith("sync_") }.toSet())
        assertEquals(SyncAttention.REMOVED, Phone(two.folder).loaded().state.attention)
        two.sync.seen()
        waitFor { two.state.attention == null }

        one.add("Truus")
        one.round()
        three.round()
        assertEquals(setOf("Piet", "Truus"), three.plants())
        // A new code is a new garden, with the same id for this phone; stopping takes it off the list.
        val own = one.state.devices[0].id
        runBlocking { one.sync.replace() }
        assertEquals(listOf(own), one.state.devices.map { it.id })
        runBlocking { one.sync.stop() }
        assertTrue(server.gardens.values.single().devices.isEmpty())
        assertNull(one.state.attention)
    }

    @Test
    fun `sync from before there was a list of devices gets an id`() {
        val phone = paidPhone()
        runBlocking { phone.userDb.read { it.sync.set("sync_device" to null) } }
        val again = Phone(phone.folder).loaded()
        again.round()
        assertEquals(2, again.state.devices.size)
        assertEquals(again.state.devices[0].id, Phone(phone.folder).loaded().apply { round() }.state.devices[0].id)
    }

    @Test
    fun `a new phone gets the code from its QR code`() {
        val one = paidPhone()
        val pairing = Pairing()
        val two = Phone().loaded()
        assertNull(runBlocking { two.sync.received(pairing) })
        server.offline = true
        assertNull(runBlocking { two.sync.received(pairing) })
        server.offline = false
        runBlocking { one.sync.answer(Pairing.read(pairing.link)!!) }
        assertArrayEquals(one.state.entropy, runBlocking { two.sync.received(pairing) })
        val again = assertThrows(SyncException::class.java) { runBlocking { one.sync.answer(pairing.publicKey) } }
        assertEquals(SyncException.ANSWERED, again.code)
    }

    @Test
    fun `what the user has to know`() {
        val phone = paidPhone()
        server.offline = true
        phone.round()
        assertEquals(SyncException.OFFLINE, phone.state.problem)
        assertNull(phone.state.attention)
        server.offline = false
        server.gardens.values.single().state = "lapsed"
        phone.round()
        assertEquals(SyncAttention.LAPSED, phone.state.attention)
        server.gardens.clear()
        phone.round()
        assertEquals(SyncAttention.GONE, phone.state.attention)
    }

    @Test
    fun `sync is offered when the server has it`() = runBlocking {
        val sync = Phone().sync
        assertEquals(SyncOffer.ALL, sync.offer())
        server.selling = false
        assertEquals(SyncOffer.JOIN, sync.offer())
        server.selling = null
        assertEquals(SyncOffer.NONE, sync.offer())
        server.offline = true
        assertEquals(SyncOffer.NONE, sync.offer())
        server.log.clear()
        assertThrows(java.io.IOException::class.java) { runBlocking { sync.billingRef() } }
        assertTrue(server.log.isEmpty())
    }

    @Test
    fun `a camera can read the QR code`() {
        val link = code.link(PlantCode.newEntropy())
        for (text in listOf(link, Pairing().link)) {
            val small = qrBitmap(text)
            // As the camera sees it: somewhere in the picture, and turned.
            val picture = Bitmap.createBitmap(1280, 720, Bitmap.Config.ARGB_8888)
            Canvas(picture).apply {
                drawColor(0xFF806050.toInt())
                translate(520f, 160f)
                rotate(12f)
                drawBitmap(small, null, RectF(0f, 0f, 360f, 360f), null)
            }
            assertEquals(text, readQr(light(picture), STRIDE, 1280, 720))
        }
        assertNull(readQr(light(Bitmap.createBitmap(1280, 720, Bitmap.Config.ARGB_8888)), STRIDE, 1280, 720))
    }

    /** How light every pixel is, in rows as a camera gives them: longer than the picture is wide, except the last. */
    private fun light(picture: Bitmap): ByteBuffer {
        val bytes = ByteArray(STRIDE * (picture.height - 1) + picture.width)
        for (y in 0 until picture.height) for (x in 0 until picture.width) bytes[y * STRIDE + x] = Color.green(picture.getPixel(x, y)).toByte()
        return ByteBuffer.wrap(bytes)
    }

    // --- The screen ---

    private fun text(id: Int, vararg args: Any) = context.getString(id, *args)
    private fun press(id: Int) = compose.onNode(hasText(text(id)) and hasClickAction()).performScrollTo().performClick()
    private fun waitForText(id: Int, vararg args: Any) =
        compose.waitUntil("the text '${text(id, *args)}'", PATIENCE) { compose.onAllNodes(hasText(text(id, *args))).fetchSemanticsNodes().isNotEmpty() }

    private fun shot(name: String) {
        repeat(8) { Thread.sleep(120); compose.waitForIdle() }
        compose.onRoot().captureRoboImage("build/screenshots/sync/$name.png")
    }

    @Test
    fun screens() {
        val drawings = PlantDrawings { context.assets.open("drawings/recipes.json").use { it.readBytes().decodeToString() } }
        val one = Phone().loaded()
        val two = Phone().loaded()
        one.add("Piet")
        val first = SyncViewModel(one.sync, code, one.userDb)
        val second = SyncViewModel(two.sync, code, two.userDb)
        var model by mutableStateOf(first)
        compose.setContent {
            RedJePlantTheme {
                CompositionLocalProvider(LocalPlantDrawings provides drawings) {
                    SyncScreen(model, onBack = {}) { SubscribeContent(SubscribeState(SubscribeStep.OFFER, "€ 2,00"), {}, {}, {}) }
                }
            }
        }
        waitForText(R.string.sync_start)
        shot("1-off")
        press(R.string.sync_start)
        waitForText(R.string.sync_kept)
        shot("2-code")
        press(R.string.sync_kept)
        waitForText(R.string.sync_subscription)
        shot("3-pay")
        pay(one)
        waitForText(R.string.pay_google)
        press(R.string.sync_show)
        shot("4-on")

        // A third phone, which shows its QR code to the first.
        val three = Phone().loaded()
        val third = SyncViewModel(three.sync, code, three.userDb)
        model = third
        press(R.string.sync_have_code)
        waitForText(R.string.sync_pair_same)
        shot("a-pair")
        model = first
        // There is no camera here: ScannerTest has one.
        shadowOf(context as Application).grantPermissions(Manifest.permission.CAMERA)
        press(R.string.sync_scan)
        waitForText(R.string.sync_scan_failed)
        shot("e-scan")
        compose.onNode(hasText(text(R.string.sync_cancel))).performClick()
        assertFalse(first.scannedNew("https://example.org/"))
        assertTrue(first.scannedNew(third.state.value.join!!.pair!!.link))
        waitForText(R.string.sync_share_body)
        assertEquals(third.state.value.join!!.pair!!.names, first.state.value.newDevice!!.names)
        shot("b-share")
        press(R.string.sync_share_yes)
        waitForText(R.string.sync_share_done)
        press(R.string.sync_share_close)
        // Without plants it has nothing to ask.
        model = third
        waitFor {
            // The clock of the main thread stands still here, and it asks again after two seconds.
            ShadowLooper.idleMainLooper(1, TimeUnit.SECONDS)
            three.plants() == setOf("Piet") && three.state.devices.size == 2
        }
        waitForText(R.string.sync_devices_this)
        val remove = text(R.string.sync_devices_remove_name, "Phone")
        compose.onNodeWithContentDescription(remove).performScrollTo().performClick()
        waitForText(R.string.sync_devices_confirm)
        shot("c-devices")
        press(R.string.sync_cancel)
        one.round()
        model = first
        compose.onNodeWithContentDescription(remove).performScrollTo().performClick()
        press(R.string.sync_devices_remove)
        waitFor { one.state.devices.size == 1 }
        three.round()
        model = third
        waitForText(R.string.sync_removed)
        shot("d-removed")

        model = second
        press(R.string.sync_have_code)
        val names = first.state.value.names
        val field = compose.onNode(hasSetTextAction())
        field.performTextInput(names[0].take(4).lowercase())
        shot("5-join")
        field.performTextInput(names[0].drop(4) + " ")
        assertEquals(listOf(names[0]), second.state.value.join!!.names)
        field.performTextInput("Tafelpoot")
        field.performImeAction()
        waitForText(R.string.sync_join_unknown, "Tafelpoot")
        second.type("")
        field.performTextInput(names.drop(1).joinToString(" "))
        waitForText(R.string.sync_join_confirm)
        shot("6-joining")
        press(R.string.sync_join_yes)
        waitForText(R.string.sync_device_heading)
        waitFor { two.plants() == setOf("Piet") }

        press(R.string.sync_delete)
        // The devices have a button with the same word, higher up.
        compose.onAllNodes(hasText(text(R.string.sync_delete_yes)) and hasClickAction()).onLast().performScrollTo().performClick()
        waitForText(R.string.sync_delete_renews)
        shot("7-delete")
        press(R.string.sync_cancel)

        press(R.string.sync_replace)
        press(R.string.sync_replace)
        waitForText(R.string.sync_code_new_heading)
        model = first
        compose.onNodeWithContentDescription(text(R.string.sync_now)).performScrollTo().performClick()
        waitForText(R.string.sync_gone_enter)
        shot("8-gone")
        // A link with one name wrong.
        first.openLink(code.link(PlantCode.newEntropy()).replaceAfterLast("-", names[3].lowercase()))
        waitFor { first.state.value.problem != null }
        press(R.string.sync_join_clear)
        first.openLink(second.state.value.link!!)
        waitForText(R.string.sync_join_confirm)
        press(R.string.sync_join_yes)
        waitFor { compose.onAllNodes(hasContentDescription(text(R.string.sync_now))).fetchSemanticsNodes().isNotEmpty() }
        assertNull(one.state.attention)
        first.openLink(second.state.value.link!!)
        waitForText(R.string.sync_join_same)
    }
}
