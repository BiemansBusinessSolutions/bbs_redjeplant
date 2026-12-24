package nl.redjeplant.app

import android.os.Build
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.accessibility.enableAccessibilityChecks
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTextInput
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * My plants end to end: add a species, log watering, undo it, log it again, set a reminder, choose its pot, rename it and remove it.
 * Leaves the user DB as it found it, so tests can run in any order.
 */
@RunWith(AndroidJUnit4::class)
class PlantFlowTest {
    @get:Rule
    val compose = createAndroidComposeRule<MainActivity>()

    private fun string(id: Int, vararg args: Any) = compose.activity.getString(id, *args)

    private fun waitFor(text: String) =
        compose.waitUntil(10_000) { compose.onAllNodes(hasText(text)).fetchSemanticsNodes().isNotEmpty() }

    /** For a button that is an icon. */
    private fun waitForButton(label: String) =
        compose.waitUntil(10_000) { compose.onAllNodes(hasContentDescription(label)).fetchSemanticsNodes().isNotEmpty() }

    private fun waitGone(text: String) =
        compose.waitUntil(10_000) { compose.onAllNodes(hasText(text)).fetchSemanticsNodes().isEmpty() }

    @Before
    fun allowNotifications() {
        // Otherwise Android's permission dialog covers the app when the reminder goes on.
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            InstrumentationRegistry.getInstrumentation().uiAutomation
                .grantRuntimePermission(compose.activity.packageName, android.Manifest.permission.POST_NOTIFICATIONS)
        }
    }

    @Test
    fun addLogUndoRenameAndRemove() {
        val watered = string(R.string.care_event_watered)
        // Every press also runs Google's accessibility checks on the screen (Android 14+): labels, contrast, touch targets.
        compose.enableAccessibilityChecks()

        compose.onNodeWithContentDescription(string(R.string.nav_search)).performClick()
        compose.findMonstera()
        waitFor(string(R.string.plants_add))
        compose.onNodeWithText(string(R.string.plants_add)).performScrollTo().performClick()

        // The plant page, with an empty history.
        waitForButton(string(R.string.plants_log_other))
        compose.onNodeWithText(string(R.string.plants_history_empty)).assertExists()
        compose.onNodeWithText(string(R.string.plants_never_watered)).assertExists()

        // Log watering, then undo it from the snackbar.
        compose.onNodeWithContentDescription(string(R.string.plants_water_now)).performScrollTo().performClick()
        waitFor(string(R.string.plants_logged, watered))
        waitFor(string(R.string.plants_watered_today))
        compose.onNodeWithText(string(R.string.plants_undo)).performClick()
        waitFor(string(R.string.plants_never_watered))
        compose.onNodeWithText(string(R.string.plants_history_empty)).assertExists()

        // Log it again; it stays.
        compose.onNodeWithContentDescription(string(R.string.plants_water_now)).performScrollTo().performClick()
        waitFor(string(R.string.plants_watered_today))
        waitGone(string(R.string.plants_history_empty))

        // Turn on the watering reminder and see its interval, then turn it off.
        val reminder = string(R.string.reminders_kind_water)
        compose.onNodeWithText(reminder).performScrollTo().performClick()
        waitFor(string(R.string.reminders_every))
        compose.onNodeWithText(reminder).performScrollTo().performClick()
        waitGone(string(R.string.reminders_every))

        // Choose another pot and a size; both are still there after going back and opening the screen again.
        val open = string(R.string.look_open)
        compose.onNodeWithContentDescription(open).performScrollTo().performClick()
        waitFor(string(R.string.look_colour))
        for (choice in listOf(R.string.look_colour_green, R.string.look_shape_belly, R.string.look_decoration_face)) {
            compose.onNode(hasContentDescription(string(choice))).performScrollTo().performClick().assertIsSelected()
        }
        compose.onNodeWithContentDescription(string(R.string.look_tab_size)).performScrollTo().performClick()
        compose.onNodeWithText(string(R.string.look_cm, "12")).performScrollTo().performClick().assertIsSelected()
        compose.onNodeWithText(string(R.string.look_light_shade)).performScrollTo().performClick().assertIsSelected()
        compose.onNodeWithContentDescription(string(R.string.look_tab_drawing)).performScrollTo().performClick()
        waitFor(string(R.string.look_drawing))

        // Rename.
        compose.onNodeWithContentDescription(string(R.string.look_tab_name)).performScrollTo().performClick()
        compose.onNode(hasSetTextAction() and hasContentDescription(string(R.string.plants_nickname))).performScrollTo().performTextInput("Testplant")
        // Not a touch: the page still moves when the keyboard opens, and a touch then misses.
        compose.onNodeWithContentDescription(string(R.string.plants_save)).performScrollTo().performSemanticsAction(SemanticsActions.OnClick)
        waitFor(string(R.string.plants_saved))
        compose.onNodeWithContentDescription(string(R.string.look_back)).performSemanticsAction(SemanticsActions.OnClick)
        waitFor("Testplant")
        waitForButton(string(R.string.plants_log_other))
        compose.onNodeWithContentDescription(open).performScrollTo().performClick()
        waitFor(string(R.string.look_colour))
        compose.onNode(hasContentDescription(string(R.string.look_colour_green))).assertIsSelected()
        compose.onNodeWithContentDescription(string(R.string.look_tab_size)).performScrollTo().performClick()
        compose.onNodeWithText(string(R.string.look_cm, "12")).performScrollTo().assertIsSelected()
        compose.onNodeWithContentDescription(string(R.string.look_back)).performClick()
        waitForButton(string(R.string.plants_log_other))
        // The size of the pot and the place count: how much, how often and why.
        waitFor(string(R.string.water_amount, "150"))
        waitFor(string(R.string.rhythm_why, "11"))
        compose.onNodeWithText(string(R.string.advice_too_dark)).performScrollTo()

        // Remove, confirm, and land on My plants without it.
        compose.onNodeWithText(string(R.string.plants_remove)).performScrollTo().performClick()
        compose.onNodeWithText(string(R.string.plants_remove_yes)).performClick()
        // Without plants, My plants asks what yours is called.
        waitFor(string(R.string.finder_title))
        waitGone("Testplant")
    }
}
