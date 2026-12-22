package nl.redjeplant.app

import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.hasScrollToIndexAction
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isSelectable
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToIndex
import androidx.compose.ui.test.performTextInput
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** The menu: another tab keeps its place, and the tab that is open goes back to its main page, to the top, and to a clean start. */
@RunWith(AndroidJUnit4::class)
class TabsTest {
    @get:Rule
    val compose = createAndroidComposeRule<MainActivity>()

    private fun string(id: Int) = compose.activity.getString(id)

    private fun tab(id: Int) = compose.onNode(hasText(string(id)) and isSelectable())

    private fun shown(text: String) = compose.onAllNodes(hasText(text)).fetchSemanticsNodes().isNotEmpty()

    private fun waitFor(text: String) = compose.waitUntil(10_000) { shown(text) }

    private val guide get() = compose.onNode(hasScrollToIndexAction())

    private fun scrolled() = guide.fetchSemanticsNode().config[SemanticsProperties.VerticalScrollAxisRange].value() > 0f

    @Test
    fun theOpenTabGoesBackToItsStart() {
        tab(R.string.nav_search).performClick()
        guide.performScrollToIndex(1) // The line that says the plants are loaded can be below the edge of a small screen.
        waitFor(string(R.string.finder_browse))
        guide.performScrollToIndex(60)
        assertTrue(scrolled())

        // Another tab and back: the guide is where it was.
        tab(R.string.nav_settings).performClick()
        tab(R.string.nav_search).performClick()
        compose.waitUntil(10_000) { compose.onAllNodes(hasScrollToIndexAction()).fetchSemanticsNodes().isNotEmpty() }
        assertTrue(scrolled())

        // Pressed again: to the top.
        tab(R.string.nav_search).performClick()
        compose.waitUntil(10_000) { !scrolled() }
    }

    @Test
    fun thePlantPageClosesAndTheSearchStaysUntilTheNextPress() {
        tab(R.string.nav_search).performClick()
        compose.onNode(hasSetTextAction()).performTextInput("monstera deliciosa")
        waitFor("Monstera deliciosa")
        compose.onAllNodes(hasText("Monstera deliciosa"))[0].performClick()
        waitFor(string(R.string.species_care))
        tab(R.string.nav_search).assertIsSelected()

        // Another tab and back: the plant page is still open.
        tab(R.string.nav_plants).performClick()
        compose.waitUntil(10_000) { !shown(string(R.string.species_care)) }
        tab(R.string.nav_plants).assertIsSelected()
        tab(R.string.nav_search).performClick()
        waitFor(string(R.string.species_care))

        // Back to the guide, with the search.
        tab(R.string.nav_search).performClick()
        compose.waitUntil(10_000) { !shown(string(R.string.species_care)) }
        compose.onNode(hasSetTextAction()).assertTextContains("monstera deliciosa")

        // To the top if needed, and then the search is gone.
        if (scrolled()) {
            tab(R.string.nav_search).performClick()
            compose.waitUntil(10_000) { !scrolled() }
        }
        tab(R.string.nav_search).performClick()
        compose.waitUntil(10_000) {
            compose.onNode(hasSetTextAction()).fetchSemanticsNode().config[SemanticsProperties.EditableText].text.isEmpty()
        }
    }
}
