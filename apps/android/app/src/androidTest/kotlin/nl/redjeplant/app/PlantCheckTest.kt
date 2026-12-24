package nl.redjeplant.app

import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.accessibility.enableAccessibilityChecks
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.test.ext.junit.runners.AndroidJUnit4
import java.time.LocalDate
import kotlinx.coroutines.runBlocking
import nl.redjeplant.app.ui.Labels
import nl.redjeplant.core.check.Advised
import nl.redjeplant.core.check.Answer
import nl.redjeplant.core.check.Outcome
import nl.redjeplant.core.check.checkPlant
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** Two weeks after a plant check: the app asks how it went, and the next check leaves out what did not help. Removes its own plant. */
@RunWith(AndroidJUnit4::class)
class PlantCheckTest {
    private companion object {
        val QUESTIONS = listOf("touch", "roots", "which", "where", "spot_look", "light", "change", "pest", "pest_kind", "fed")
    }

    @get:Rule
    val compose = createAndroidComposeRule<MainActivity>()

    private fun string(id: Int) = compose.activity.getString(id)
    private fun shown(text: String) = compose.onAllNodes(hasText(text)).fetchSemanticsNodes().isNotEmpty()
    private fun waitFor(text: String) = compose.waitUntil(10_000) { shown(text) }

    /** For a button that is an icon. */
    private fun waitForButton(label: String) =
        compose.waitUntil(10_000) { compose.onAllNodes(hasContentDescription(label)).fetchSemanticsNodes().isNotEmpty() }

    @Test
    fun asksAgainAndCompares() {
        val app = compose.activity.application as RedJePlantApp
        val lang = Labels.lang()
        val texts = runBlocking { app.checkTexts.texts(lang) }
        val (species, check) = runBlocking {
            app.plantDb.use { db -> db.search("monstera deliciosa", lang).first().id.let { it to db.checkPlant(it, lang)!! } }
        }
        fun text(key: String) = texts.of(key, check)!!
        val wet = Advised("one", listOf("too_wet"))
        val plant = runBlocking {
            app.userDb.write { repo ->
                repo.addPlant(species, "Checkplant").also {
                    repo.saveCheck(it, "yellow_leaves", listOf(Answer("soil", "wet")), wet, "${LocalDate.now().minusDays(15)}T19:00:00+01:00")
                }
            }
        }
        try {
            // Every press also runs Google's accessibility checks on the screen (Android 14+): labels, contrast, touch targets.
            compose.enableAccessibilityChecks()
            waitFor(string(R.string.check_follow_up))
            compose.onNodeWithText(string(R.string.check_follow_up)).performClick()
            waitFor(text("again.yellow_leaves"))
            compose.onNodeWithText(text("again.yes")).performScrollTo().performClick()

            // The symptom is chosen already.
            waitFor(text("question.soil"))
            compose.onNodeWithText(text("answer.soil.moist")).performScrollTo().performClick()
            // Then "I don't know" to whatever is asked, one screen at a time.
            var last = text("question.soil")
            fun question() = QUESTIONS.map { text("question.$it") }.find { it != last && shown(it) }
            repeat(4) {
                compose.waitUntil(10_000) { !shown(last) && (question() != null || shown(string(R.string.check_answers))) }
                question()?.let { next ->
                    last = next
                    compose.onNodeWithText(text("answer.unknown")).performScrollTo().performClick()
                }
            }
            waitFor(string(R.string.check_earlier))
            compose.onNodeWithContentDescription(string(R.string.check_done)).performScrollTo().performClick()
            waitForButton(string(R.string.plants_log_other))

            val checks = runBlocking { app.userDb.read { it.listChecks(plant) } }
            assertEquals(2, checks.size)
            assertEquals(Outcome.same, checks.last().outcome)
            assertFalse("too_wet" in checks.first().advised.causes)
            assertTrue(shown(string(R.string.plants_history)))
        } finally {
            runBlocking { app.userDb.write { it.deletePlant(plant) } }
        }
    }
}
