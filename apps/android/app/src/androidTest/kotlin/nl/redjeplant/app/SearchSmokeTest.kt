package nl.redjeplant.app

import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.accessibility.enableAccessibilityChecks
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * End to end on a device: the bundled plant DB verifies and opens with the bundled SQLite (FTS5 trigram),
 * a search finds a plant, and its page shows the care profile. Works in any UI language.
 */
@RunWith(AndroidJUnit4::class)
class SearchSmokeTest {
    @get:Rule
    val compose = createAndroidComposeRule<MainActivity>()

    private fun string(id: Int) = compose.activity.getString(id)

    @Test
    fun searchAndOpenASpecies() {
        // Every press also runs Google's accessibility checks on the screen (Android 14+): labels, contrast, touch targets.
        compose.enableAccessibilityChecks()
        compose.onNodeWithText(string(R.string.nav_search)).performClick()
        compose.onNode(hasSetTextAction()).performTextInput("monstera deliciosa")
        compose.waitUntil(10_000) { compose.onAllNodes(hasText("Monstera deliciosa")).fetchSemanticsNodes().isNotEmpty() }
        compose.onAllNodes(hasText("Monstera deliciosa"))[0].performClick()
        compose.waitUntil(10_000) { compose.onAllNodes(hasText(string(R.string.species_care))).fetchSemanticsNodes().isNotEmpty() }
        compose.onNode(hasContentDescription(string(R.string.species_toxic_to_pets_toxic), substring = true)).assertExists()
    }
}
