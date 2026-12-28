package nl.redjeplant.app

import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.accessibility.enableAccessibilityChecks
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.performClick
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * End to end on a device: the bundled plant DB verifies and opens with the bundled SQLite (FTS5 trigram),
 * a search finds a plant, its page shows the care profile, and its photos open. Works in any UI language.
 */
@RunWith(AndroidJUnit4::class)
class SearchSmokeTest {
    @get:Rule
    val compose = createAndroidComposeRule<MainActivity>()

    private fun string(id: Int) = compose.activity.getString(id)

    private fun opens(label: String) = SemanticsMatcher("presses as \"$label\"") { it.config.getOrNull(SemanticsActions.OnClick)?.label == label }

    @Test
    fun searchAndOpenASpecies() {
        // Every press also runs Google's accessibility checks on the screen (Android 14+): labels, contrast, touch targets.
        compose.enableAccessibilityChecks()
        compose.onNodeWithContentDescription(string(R.string.nav_search)).performClick()
        compose.findMonstera()
        compose.waitUntil(10_000) { compose.onAllNodes(hasText(string(R.string.species_care))).fetchSemanticsNodes().isNotEmpty() }
        compose.onNode(hasContentDescription(string(R.string.species_toxic_to_pets_toxic), substring = true)).assertExists()

        compose.pressIcon(string(R.string.gallery_open))
        val like = hasContentDescription(string(R.string.gallery_like))
        compose.waitUntil(10_000) { compose.onAllNodes(like).fetchSemanticsNodes().isNotEmpty() }
        // Not a like: that would go to the real server.
        compose.onAllNodes(opens(string(R.string.photo_enlarge))).onFirst().performClick()
        compose.onNodeWithContentDescription(string(R.string.photo_close)).performClick()
    }
}
