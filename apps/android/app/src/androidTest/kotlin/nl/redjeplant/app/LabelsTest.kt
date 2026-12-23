package nl.redjeplant.app

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.runBlocking
import nl.redjeplant.app.ui.FactIcons
import nl.redjeplant.app.ui.Labels
import nl.redjeplant.core.care.PlantAdvice
import nl.redjeplant.core.plantdb.CareProfile
import nl.redjeplant.core.userdb.ReminderKind
import nl.redjeplant.core.userdb.UserRepo
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.time.LocalDate

/** Every key the care advice can produce has a text. */
@RunWith(AndroidJUnit4::class)
class LabelsTest {
    private val app = InstrumentationRegistry.getInstrumentation().targetContext.applicationContext as RedJePlantApp

    @Test
    fun adviceKeysHaveTexts() {
        val keys = buildSet {
            for (rule in app.careRules.all) {
                add(rule.cause)
                addAll(rule.actions)
            }
            for (kind in ReminderKind.entries) {
                add("reminders.kind.${kind.name}")
                add("reminders.task.${kind.name}")
            }
            addAll(UserRepo.EVENT_TYPES.map { "care_event.$it" })
            addAll(listOf("full_sun", "partial_shade", "shade").map { "rhythm.light.$it" })
            addAll(listOf("unknown", "full_sun", "bright_indirect", "partial_shade", "shade").map { "look.light.$it" })
            for (soil in listOf("dry_between", "slightly_moist", "moist")) {
                for (light in listOf("full_sun", "bright_indirect", "partial_shade", "shade")) {
                    for (months in listOf(12, 18, 24)) {
                        for (day in listOf("2026-01-15", "2026-07-15")) {
                            addAll(PlantAdvice.of(profile(soil, light, months), emptyList(), LocalDate.parse(day), emptyList()).tips.map { it.key })
                        }
                    }
                }
            }
        }
        for (key in keys) assertTrue(key, app.getString(Labels.of(key)).isNotEmpty())
    }

    @Test
    fun choicesForAPotHaveNames() = runBlocking {
        val recipes = app.drawings.recipes()
        val keys = recipes.potColours.keys.map { "look.colour.$it" } + recipes.potShapes.map { "look.shape.$it" } +
            recipes.potDecorations.map { "look.decoration.$it" }
        for (key in keys) assertTrue(key, app.getString(Labels.of(key)).isNotEmpty())
    }

    @Test
    fun factsHaveIcons() {
        val facts = mapOf(
            "pets" to listOf("none", "mild", "toxic", "unknown"),
            "people" to listOf("none", "mild", "toxic", "unknown"),
            "light" to listOf("full_sun", "bright_indirect", "partial_shade", "shade"),
            "water" to listOf("low", "medium", "high"),
        )
        for ((fact, values) in facts) for (value in values) assertNotNull("$fact.$value", app.getDrawable(FactIcons.of(fact, value)))
    }

    private fun profile(soil: String, light: String, months: Int) = CareProfile(
        waterNeed = "medium", soilMoisture = soil, light = light, tempMinC = null, tempMaxC = null, humidity = "medium",
        repotIntervalMonths = months, fertilizeWeeks = 4, toxicityPets = "none", toxicityChildren = "none",
        category = "indoor", hardiness = "tender", difficulty = "easy", confidence = "high",
    )
}
