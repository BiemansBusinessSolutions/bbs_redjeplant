package nl.redjeplant.app

import android.Manifest
import android.app.Activity
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasScrollAction
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isSelectable
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToIndex
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeDown
import androidx.compose.ui.test.swipeUp
import androidx.core.content.FileProvider
import androidx.sqlite.driver.bundled.BundledSQLiteDriver
import androidx.sqlite.driver.bundled.SQLITE_OPEN_READONLY
import androidx.test.core.app.ApplicationProvider
import com.github.takahirom.roborazzi.ExperimentalRoborazziApi
import com.github.takahirom.roborazzi.captureScreenRoboImage
import java.io.File
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import kotlinx.coroutines.runBlocking
import nl.redjeplant.app.data.PlantDbStore
import nl.redjeplant.app.ui.Labels
import nl.redjeplant.core.check.Advised
import nl.redjeplant.core.check.Answer
import nl.redjeplant.core.check.checkPlant
import nl.redjeplant.core.plantdb.Lang
import nl.redjeplant.core.plantdb.PlantDb
import nl.redjeplant.core.userdb.LocalTime
import nl.redjeplant.core.userdb.PlantLook
import nl.redjeplant.core.userdb.ReminderKind
import org.junit.Rule
import org.junit.Test
import org.junit.rules.RuleChain
import org.junit.rules.TestRule
import org.junit.runner.RunWith
import org.robolectric.ParameterizedRobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/**
 * Pictures of the whole app with a few plants in it, per language and theme and with large text, in build/screenshots/.
 * RJP_PLANT_DB=<path of a plant.db> shows the app with plant data that is not released yet.
 */
@OptIn(ExperimentalRoborazziApi::class)
@RunWith(ParameterizedRobolectricTestRunner::class)
@Config(sdk = [36])
class ScreenshotTest(private val qualifiers: String) {
    companion object {
        @JvmStatic
        @ParameterizedRobolectricTestRunner.Parameters(name = "{0}")
        fun variants() = listOf("nl-notnight", "nl-night", "en-notnight", "fr-notnight", "de-notnight", "nl-notnight-large", "nl-notnight-store", "en-notnight-store", "fr-notnight-store", "de-notnight-store").map { arrayOf(it) }
    }

    private val compose = createAndroidComposeRule<MainActivity>()

    // The language and the plants must be there before the app starts.
    @get:Rule
    val rules: RuleChain = RuleChain.outerRule(
        TestRule { base, _ ->
            object : org.junit.runners.model.Statement() {
                override fun evaluate() {
                    val (lang, night) = qualifiers.split("-")
                    if (qualifiers.endsWith("-large")) RuntimeEnvironment.setFontScale(2f)
                    // Google Play wants 9:16; 432 by 768 dp at 400 dpi is 1080 by 1920.
                    val size = if (qualifiers.endsWith("-store")) "w432dp-h768dp-$night-400dpi" else "w411dp-h891dp-$night-420dpi"
                    RuntimeEnvironment.setQualifiers("$lang-$size")
                    // It remembers the cache folder of the previous run of the app, which is gone.
                    FileProvider::class.java.getDeclaredField("sCache").apply { isAccessible = true }.let { (it.get(null) as MutableMap<*, *>).clear() }
                    base.evaluate()
                }
            }
        },
    ).around(compose)

    private fun string(id: Int, vararg args: Any) = compose.activity.getString(id, *args)

    private fun shot(name: String, wait: Int = 6) {
        // Drawings are made in the background; give them the time.
        repeat(wait) { Thread.sleep(150); compose.waitForIdle() }
        captureScreenRoboImage("build/screenshots/$qualifiers/$name.png")
    }

    private fun waitFor(text: String) =
        compose.waitUntil(20_000) { compose.onAllNodes(hasText(text)).fetchSemanticsNodes().isNotEmpty() }

    /** For a button that is an icon. */
    private fun waitForButton(label: String) =
        compose.waitUntil(20_000) { compose.onAllNodes(hasContentDescription(label)).fetchSemanticsNodes().isNotEmpty() }

    /** Presses "take a photo" and answers like the camera app. */
    private fun photograph(
        name: String, folder: String = "photo", from: File = File(System.getProperty("rjp.shared"), "conformance/identification"),
    ) {
        shadowOf(compose.activity.application).grantPermissions(Manifest.permission.CAMERA)
        compose.onNodeWithContentDescription(string(R.string.identify_take)).performScrollTo().performClick()
        compose.waitForIdle()
        val activity = shadowOf(compose.activity)
        val request = activity.nextStartedActivityForResult
        File(compose.activity.cacheDir, "$folder/new.jpg").writeBytes(File(from, "$name.jpg").readBytes())
        compose.runOnUiThread { activity.receiveResult(request.intent, Activity.RESULT_OK, null) }
    }

    private fun openUnreleasedPlantDb() = runBlocking {
        val path = System.getenv("RJP_PLANT_DB") ?: return@runBlocking
        val store = ApplicationProvider.getApplicationContext<RedJePlantApp>().plantDb
        val manifest = store.manifest()
        PlantDbStore::class.java.getDeclaredField("opened").apply { isAccessible = true }
            .set(store, manifest to PlantDb(BundledSQLiteDriver().open(path, SQLITE_OPEN_READONLY)))
    }

    /** The photos of the plant. RJP_PHOTOS=<folder> has the files, named as on the site, so that nothing is downloaded. */
    private fun photos() {
        val files = File(System.getenv("RJP_PHOTOS") ?: return)
        files.copyRecursively(File(compose.activity.cacheDir, "gallery"), overwrite = true)
        compose.onNodeWithContentDescription(string(R.string.gallery_open)).performScrollTo().performClick()
        waitForButton(string(R.string.gallery_like))
        shot("5-species-photos", wait = 14)
        compose.onAllNodes(hasContentDescription(string(R.string.photo_alt, "Gatenplant"))).onFirst().performClick()
        shot("5-species-photos-large", wait = 14)
        compose.onNodeWithContentDescription(string(R.string.photo_close)).performClick()
        compose.onNodeWithContentDescription("Gatenplant").performClick()
        waitFor(string(R.string.plants_add))
    }

    /** The plant check, for as far as the plant data has it. */
    private fun check() {
        if (compose.onAllNodes(hasContentDescription(string(R.string.check_open))).fetchSemanticsNodes().isEmpty()) return
        val app = ApplicationProvider.getApplicationContext<RedJePlantApp>()
        val texts = runBlocking { app.checkTexts.texts(Labels.lang()) }
        val monstera = runBlocking { app.plantDb.use { db -> db.checkPlant(db.search("Monstera deliciosa", Labels.lang()).first().id, Labels.lang())!! } }
        fun press(key: String) = compose.onNodeWithText(texts.of(key, monstera)!!).performScrollTo().performClick()
        compose.onNodeWithContentDescription(string(R.string.check_open)).performScrollTo().performClick()
        waitFor(string(R.string.check_what))
        shot("c-check-1", wait = 14)
        compose.onAllNodes(hasScrollAction()).onFirst().performTouchInput { swipeUp() }
        shot("c-check-2")
        press("symptom.yellow_leaves")
        waitFor(texts.of("question.soil", monstera)!!)
        shot("c-check-3-question")
        press("answer.soil.wet")
        while (compose.onAllNodes(hasText(string(R.string.check_answers))).fetchSemanticsNodes().isEmpty()) {
            press("answer.unknown")
            compose.waitForIdle()
            Thread.sleep(200)
        }
        shot("c-check-4-advice")
        compose.onNodeWithText(string(R.string.check_answers)).performScrollTo().performClick()
        compose.onNodeWithContentDescription(string(R.string.check_again)).performScrollTo()
        shot("c-check-5-answers")
        compose.onNodeWithContentDescription(string(R.string.check_again)).performClick()
        waitFor(string(R.string.check_what))
        compose.runOnUiThread { compose.activity.onBackPressedDispatcher.onBackPressed() }
        waitFor(string(R.string.plants_add))
    }

    /** Two weeks after a check: the question on the plant's page, and the next check that takes it into account. */
    private fun checkAgain() {
        if (compose.onAllNodes(hasText(string(R.string.check_follow_up))).fetchSemanticsNodes().isEmpty()) return
        val app = ApplicationProvider.getApplicationContext<RedJePlantApp>()
        val texts = runBlocking { app.checkTexts.texts(Labels.lang()) }
        val plant = runBlocking { app.plantDb.use { db -> db.checkPlant(db.search("Spathiphyllum wallisii", Labels.lang()).first().id, Labels.lang())!! } }
        fun press(key: String) = compose.onNodeWithText(texts.of(key, plant)!!).performScrollTo().performClick()
        compose.onNodeWithText(string(R.string.check_follow_up)).performClick()
        waitFor(texts.of("again.yellow_leaves", plant)!!)
        shot("d-again-1-question")
        press("again.yes")
        waitFor(texts.of("question.soil", plant)!!)
        press("answer.soil.moist")
        while (compose.onAllNodes(hasText(string(R.string.check_answers))).fetchSemanticsNodes().isEmpty()) {
            press("answer.unknown")
            compose.waitForIdle()
            Thread.sleep(200)
        }
        shot("d-again-2-advice")
        compose.onNodeWithText(string(R.string.check_answers)).performScrollTo()
        shot("d-again-3-earlier")
        compose.onNodeWithContentDescription(string(R.string.check_done)).performScrollTo().performClick()
        waitFor(string(R.string.plants_history))
        compose.onNodeWithText(string(R.string.plants_history)).performScrollTo()
        compose.onAllNodes(hasScrollAction()).onFirst().performTouchInput { swipeUp() }
        shot("d-again-4-log")
        compose.onNode(hasContentDescription(string(R.string.nav_plants)) and isSelectable()).performClick()
        waitFor("Greet")
    }

    private fun addPlants() = runBlocking {
        val app = ApplicationProvider.getApplicationContext<RedJePlantApp>()
        val lang = Labels.lang()
        val ids = app.plantDb.use { db -> db.browse(lang, emptySet()).associate { it.scientificName to it.id } }
        val today = LocalDate.now()
        app.userDb.write { repo ->
            fun plant(species: String, nickname: String?, place: String?, wateredDaysAgo: Long): String {
                val id = repo.addPlant(ids.getValue(species), nickname, place)
                repo.logCare(id, "watered", "${today.minusDays(wateredDaysAgo)}T09:00:00+01:00")
                return id
            }
            plant("Monstera deliciosa", null, mapOf(Lang.nl to "Woonkamer", Lang.en to "Living room", Lang.fr to "Salon", Lang.de to "Wohnzimmer").getValue(lang), 9)
            val frits = plant("Dracaena trifasciata", "Frits", null, 16)
            // The soil was still wet when it wanted water, and it is today.
            repo.logCare(frits, "soil_wet", "${today.minusDays(2)}T09:00:00+01:00")
            repo.logCare(frits, "soil_wet", "${today}T00:00:01+01:00")
            val fern = plant("Spathiphyllum wallisii", "Greet", null, 14)
            repo.setReminder(fern, ReminderKind.water, 7)
            val pilea = plant("Pilea peperomioides", null, null, 2)
            repo.logCare(pilea, "fertilised", "${today.minusDays(40)}T09:00:00+01:00")
            repo.setReminder(pilea, ReminderKind.fertilise, 30)
            // A check of two weeks ago, about which the app asks now.
            repo.saveCheck(fern, "yellow_leaves", listOf(Answer("soil", "wet")), Advised("one", listOf("too_wet")), "${today.minusDays(15)}T19:00:00+01:00")
            val ficus = plant("Ficus lyrata", null, null, 0)
            // Someone who chose a pot, a size and something on the pot; the others keep what the app picks.
            repo.setLook(fern, PlantLook("lilac", "belly", "heart", "yellow", 12, 40, light = "bright_indirect"))
            repo.setLook(pilea, PlantLook("terracotta", "classic", "zigzag", null, 12, 25))
            repo.setLook(ficus, PlantLook(heightCm = 150, potDiameterCm = 25, potDecoration = "stripes"))
        }
    }

    @Test
    fun screens() {
        waitFor(string(R.string.finder_browse))
        openUnreleasedPlantDb()
        shot("1-start")
        compose.onNode(hasSetTextAction()).performTextInput("monst")
        waitFor("monst")
        shot("2-search", wait = 14)
        compose.onNodeWithContentDescription(string(R.string.nav_search)).performClick()
        waitFor(string(R.string.finder_browse))
        compose.onAllNodes(hasScrollAction()).onFirst().performScrollToIndex(1)
        shot("3-guide")
        compose.onAllNodes(hasScrollAction()).onFirst().performScrollToIndex(0)
        compose.onNode(hasSetTextAction()).performTextInput("monstera")
        waitFor("Monstera deliciosa")
        compose.onAllNodes(hasText("Monstera deliciosa")).onFirst().performClick()
        waitFor(string(R.string.plants_add))
        shot("4-species")
        check()
        compose.onAllNodes(hasScrollAction()).onFirst().performTouchInput { swipeUp() }
        shot("5-species-care")
        photos()
        // Once to close the plant's page, and once to clear the search.
        repeat(2) {
            compose.onNode(hasContentDescription(string(R.string.nav_search)) and isSelectable()).performClick()
            compose.waitForIdle()
        }
        waitForButton(string(R.string.identify_take))
        for ((name, title) in listOf("monstera" to R.string.identify_sure, "spathiphyllum" to R.string.identify_unsure)) {
            photograph(name)
            waitFor(string(title))
            shot("b-photo-$name")
            compose.onAllNodes(hasScrollAction()).onFirst().performTouchInput { swipeUp(startY = height * 0.9f, endY = height * 0.1f, durationMillis = 2000) }
            shot("b-photo-$name-more")
        }
        if (qualifiers.endsWith("-store")) {
            photograph("papaver", from = File("../store"))
            compose.waitUntil(20_000) { compose.onAllNodes(hasText("Papaver orientale")).fetchSemanticsNodes().isNotEmpty() }
            compose.onAllNodes(hasScrollAction()).onFirst().performTouchInput { swipeDown() }
            shot("b-photo-papaver")
        }

        addPlants()
        compose.onNodeWithContentDescription(string(R.string.nav_plants)).performClick()
        waitFor("Greet")
        shot("6-plants")
        checkAgain()
        compose.onAllNodes(hasScrollAction()).onFirst().performScrollToIndex(3)
        shot("7-plants-more")
        compose.onAllNodes(hasScrollAction()).onFirst().performScrollToIndex(0)
        compose.onNodeWithText("Greet").performClick()
        waitForButton(string(R.string.plants_log_other))
        shot("8-plant")
        compose.onNodeWithContentDescription(string(R.string.plants_log_other)).performClick()
        shot("8-plant-other-care")
        compose.onNodeWithContentDescription(string(R.string.plants_log_other)).performClick()
        compose.onNodeWithContentDescription(string(R.string.look_open)).performScrollTo().performClick()
        waitFor(string(R.string.look_colour))
        shot("8-look-1-pot")
        compose.onNodeWithContentDescription(string(R.string.look_tab_size)).performClick()
        shot("8-look-2-size")
        compose.onNodeWithText(string(R.string.look_light_shade)).performScrollTo()
        shot("8-look-2-size-more")
        compose.onNodeWithContentDescription(string(R.string.look_tab_photo)).performScrollTo().performClick()
        shot("8-look-3-photo")
        photograph("spathiphyllum", folder = "photo/own")
        waitFor(string(R.string.look_cutout_fix))
        compose.onNodeWithText(string(R.string.look_shown)).performScrollTo()
        shot("8-look-3-photo-framed", wait = 14)
        compose.onNodeWithContentDescription(string(R.string.look_cutout_photo)).performScrollTo()
        shot("8-look-3-photo-fix")
        compose.onNodeWithContentDescription(string(R.string.look_photo_remove)).performScrollTo()
        shot("8-look-3-photo-more")
        compose.onNodeWithContentDescription(string(R.string.look_tab_drawing)).performScrollTo().performClick()
        shot("8-look-4-drawing", wait = 14)
        compose.onNodeWithContentDescription(string(R.string.look_tab_name)).performClick()
        shot("8-look-5-name")
        val species = hasSetTextAction() and hasContentDescription(string(R.string.look_species))
        compose.onNode(species).performScrollTo().performTextInput("hedera")
        shot("8-look-5-species", wait = 14)
        // Another species and back again, as someone does who pressed the wrong one.
        compose.onNodeWithText(mapOf(Lang.nl to "Klimop", Lang.en to "Common ivy", Lang.fr to "Lierre", Lang.de to "Efeu").getValue(Labels.lang())).performScrollTo().performClick()
        val undo = string(R.string.look_species_undo, "").trim()
        compose.waitUntil(10_000) { compose.onAllNodes(hasContentDescription(undo, substring = true)).fetchSemanticsNodes().isNotEmpty() }
        shot("8-look-5-species-chosen")
        compose.onNode(hasContentDescription(undo, substring = true) and hasContentDescription(string(R.string.look_back)).not()).performClick()
        compose.waitUntil(10_000) { compose.onAllNodes(hasContentDescription(undo, substring = true) and hasContentDescription(string(R.string.look_back)).not()).fetchSemanticsNodes().isEmpty() }
        compose.onNodeWithContentDescription(string(R.string.look_back)).performClick()
        waitForButton(string(R.string.plants_log_other))
        repeat(4) { i ->
            compose.onAllNodes(hasScrollAction()).onFirst().performTouchInput { swipeUp(startY = height * 0.9f, endY = height * 0.2f, durationMillis = 2000) }
            shot("9-plant-${i + 1}")
        }
        compose.onNodeWithContentDescription(string(R.string.past_title)).performScrollTo().performClick()
        waitFor(string(R.string.past_when))
        shot("9-plant-past-care")
        compose.onNodeWithText(DateTimeFormatter.ofLocalizedDate(FormatStyle.MEDIUM).format(LocalDate.now().minusDays(1))).performScrollTo().performClick()
        waitFor(string(R.string.past_choose))
        shot("9-plant-past-care-date")
        compose.onNodeWithText(string(R.string.past_choose)).performClick()
        compose.onNodeWithText(string(R.string.sync_cancel)).performClick()
        compose.onNode(hasContentDescription(string(R.string.nav_plants)) and isSelectable()).performClick()
        waitFor("Greet")
        shot("9-shelf-photo")
        compose.onAllNodes(hasScrollAction()).onFirst().performScrollToNode(hasText("Frits"))
        compose.onNodeWithText("Frits").performClick()
        waitFor(string(R.string.rhythm_title))
        shot("9-rhythm-1")
        compose.onAllNodes(hasScrollAction()).onFirst().performTouchInput { swipeUp(startY = height * 0.9f, endY = height * 0.3f, durationMillis = 2000) }
        shot("9-rhythm-2")
        compose.onNodeWithContentDescription(string(R.string.nav_settings)).performClick()
        waitFor(string(R.string.settings_about))
        shot("a-settings")
    }
}
