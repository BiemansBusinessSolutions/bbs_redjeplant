package nl.redjeplant.app

import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * My plants end to end: add a species, log watering, undo it, log it again, rename the plant and remove it.
 * Leaves the user DB as it found it, so tests can run in any order.
 */
@RunWith(AndroidJUnit4::class)
class PlantFlowTest {
    @get:Rule
    val compose = createAndroidComposeRule<MainActivity>()

    private fun string(id: Int, vararg args: Any) = compose.activity.getString(id, *args)

    private fun waitFor(text: String) =
        compose.waitUntil(10_000) { compose.onAllNodes(hasText(text)).fetchSemanticsNodes().isNotEmpty() }

    private fun waitGone(text: String) =
        compose.waitUntil(10_000) { compose.onAllNodes(hasText(text)).fetchSemanticsNodes().isEmpty() }

    @Test
    fun addLogUndoRenameAndRemove() {
        val watered = string(R.string.care_event_watered)

        compose.onNodeWithText(string(R.string.nav_search)).performClick()
        compose.onNode(hasSetTextAction()).performTextInput("monstera")
        waitFor("Monstera deliciosa")
        compose.onAllNodes(hasText("Monstera deliciosa"))[0].performClick()
        waitFor(string(R.string.plants_add))
        compose.onNodeWithText(string(R.string.plants_add)).performClick()

        // The plant page, with an empty history.
        waitFor(string(R.string.plants_log_title))
        compose.onNodeWithText(string(R.string.plants_history_empty)).assertExists()
        compose.onNodeWithText(string(R.string.plants_never_watered)).assertExists()

        // Log watering, then undo it from the snackbar.
        compose.onNodeWithText(watered).performClick()
        waitFor(string(R.string.plants_logged, watered))
        waitFor(string(R.string.plants_watered_today))
        compose.onNodeWithText(string(R.string.plants_undo)).performClick()
        waitFor(string(R.string.plants_never_watered))
        compose.onNodeWithText(string(R.string.plants_history_empty)).assertExists()

        // Log it again; it stays.
        compose.onNodeWithText(watered).performClick()
        waitFor(string(R.string.plants_watered_today))
        waitGone(string(R.string.plants_history_empty))

        // Rename.
        compose.onNode(hasSetTextAction() and hasText(string(R.string.plants_nickname))).performScrollTo().performTextInput("Testplant")
        compose.onNodeWithText(string(R.string.plants_save)).performScrollTo().performClick()
        waitFor("Testplant")

        // Remove, confirm, and land on My plants without it.
        compose.onNodeWithText(string(R.string.plants_remove)).performScrollTo().performClick()
        compose.onNodeWithText(string(R.string.plants_remove_yes)).performClick()
        // Back on My plants (its title and tab label share one text, so don't look it up by text).
        waitGone(string(R.string.plants_log_title))
        waitGone("Testplant")
    }
}
